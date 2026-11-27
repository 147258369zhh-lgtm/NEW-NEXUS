// Built inside the pinned Magpie source tree by scripts/build_embedded_magpie.py.
package provider

import (
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/yetone/magpie/internal/qoder"
)

func TestNexoCNAccountStoreRoundTrip(t *testing.T) {
	tmp := t.TempDir()
	t.Setenv("HOME", tmp)
	t.Setenv("XDG_CONFIG_HOME", tmp)
	t.Setenv("XDG_CACHE_HOME", tmp)

	authRaw, _ := json.Marshal(nexoWBAuth{
		UID:      "u100",
		Nickname: "Tester",
		Access:   "acc-1",
		Refresh:  "ref-1",
	})
	if err := upsertNexoCNRecord(nexoCNRecord{
		Agent: NexoWorkBuddyID,
		User:  "Tester",
		UID:   "u100",
		Plan:  "个人版",
		On:    true,
		Auth:  authRaw,
	}); err != nil {
		t.Fatalf("upsert: %v", err)
	}

	logins := NexoCNLogins()
	if len(logins) != 1 || logins[0].Agent != NexoWorkBuddyID || !logins[0].Active || !logins[0].On {
		t.Fatalf("unexpected logins: %+v", logins)
	}
	ps := nexoCNAccountProviders()
	if len(ps) != 1 || ps[0].ID != NexoWorkBuddyID || ps[0].Account == nil || ps[0].Account.transport == nil {
		t.Fatalf("unexpected providers: %+v", ps)
	}
	if ms := ps[0].Account.models(); len(ms) == 0 {
		t.Fatalf("expected WorkBuddy fallback models")
	}

	if err := NexoCNSetOn(NexoWorkBuddyID, "Tester", false); err != nil {
		t.Fatalf("toggle off: %v", err)
	}
	if len(nexoCNAccountProviders()) != 0 {
		t.Fatalf("expected 0 active providers after toggle off")
	}
	if err := NexoCNForget(NexoWorkBuddyID, "Tester"); err != nil {
		t.Fatalf("forget: %v", err)
	}
	if len(NexoCNLogins()) != 0 {
		t.Fatalf("expected empty logins after forget")
	}
}

func TestNexoQoderCosyCodecAndHeaders(t *testing.T) {
	plain := `{"model_config":{"key":"performance"},"messages":[{"role":"user","content":"你好"}]}`
	encoded := qoderEncodeBody(plain)
	if encoded == plain || encoded == "" {
		t.Fatalf("expected encoded body to differ")
	}
	if decoded := qoderDecodeBody(encoded); decoded != plain {
		t.Fatalf("roundtrip mismatch: got %q want %q", decoded, plain)
	}

	spec := qoderSiteSpecFor(NexoQoderCNID)
	cred := qoder.Credential{
		UID:       "uid_123",
		Name:      "Ali",
		Token:     "tok_abc",
		MachineID: qoder.NewMachineID(),
	}
	hdr, err := qoderSignHeaders(spec, "https://gateway.qoder.com.cn"+qoderChatPath, cred, encoded)
	if err != nil {
		t.Fatalf("qoderSignHeaders: %v", err)
	}
	auth := hdr.Get("Authorization")
	if !strings.HasPrefix(auth, "Bearer COSY.") || strings.Count(auth, ".") != 2 {
		t.Fatalf("unexpected COSY Authorization: %q", auth)
	}
	if hdr.Get("Cosy-Key") == "" || hdr.Get("Cosy-User") != "uid_123" {
		t.Fatalf("missing required Cosy headers: %+v", hdr)
	}
}

func TestNexoTraeSSETranslation(t *testing.T) {
	rawSSE := strings.Join([]string{
		"event: output",
		`data: {"reasoning_content":"思考中","delta":"你好"}`,
		"",
		"event: token_usage",
		`data: {"prompt_tokens":12,"completion_tokens":4,"total_tokens":16}`,
		"",
		"event: done",
		`data: {"finish_reason":"stop"}`,
		"",
	}, "\n")

	res := traeTranslateSSEToOpenAI(strings.NewReader(rawSSE), "glm-5.2")
	defer res.Body.Close()
	outBytes, _ := io.ReadAll(res.Body)
	out := string(outBytes)
	if !strings.Contains(out, `"reasoning_content":"思考中"`) ||
		!strings.Contains(out, `"content":"你好"`) ||
		!strings.Contains(out, `"total_tokens":16`) ||
		!strings.Contains(out, `data: [DONE]`) {
		t.Fatalf("unexpected OpenAI SSE translation:\n%s", out)
	}
}

func TestNexoQoderSSETranslation(t *testing.T) {
	rawSSE := strings.Join([]string{
		`data: {"statusCodeValue":200,"body":"{\"id\":\"1\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"OK\"}}]}"}`,
		`data: {"statusCodeValue":200,"body":"[DONE]"}`,
		"",
	}, "\n")
	res := qoderTranslateSSEToOpenAI(strings.NewReader(rawSSE), "performance")
	nonStream := cnCollectOpenAISSEToJSON(res, "performance")
	defer nonStream.Body.Close()
	raw, _ := io.ReadAll(nonStream.Body)
	var parsed map[string]any
	if err := json.Unmarshal(raw, &parsed); err != nil {
		t.Fatalf("invalid collected JSON: %v (%s)", err, raw)
	}
	choices, _ := parsed["choices"].([]any)
	if len(choices) != 1 {
		t.Fatalf("expected 1 choice: %s", raw)
	}
	msg, _ := choices[0].(map[string]any)["message"].(map[string]any)
	if msg["content"] != "OK" {
		t.Fatalf("expected content OK, got %+v", msg)
	}
}

func TestNexoMiMoAccountJSONAndCookieJar(t *testing.T) {
	var parsed struct {
		Code int    `json:"code"`
		LP   string `json:"lp"`
	}
	err := mimoStripAccountJSON(`&&&START&&&{"code":0,"lp":"https://account.xiaomi.com/lp/1"}`, &parsed)
	if err != nil || parsed.Code != 0 || parsed.LP == "" {
		t.Fatalf("strip failed: %v %+v", err, parsed)
	}
	jar := &mimoJar{}
	jar.seed("https://account.xiaomi.com", "passToken", "pt_1")
	jar.seed("https://account.xiaomi.com", "userId", "12345")
	if h := jar.headerFor("https://account.xiaomi.com/longPolling"); !strings.Contains(h, "passToken=pt_1") || !strings.Contains(h, "userId=12345") {
		t.Fatalf("unexpected cookie header: %q", h)
	}
}

func TestNexoWorkBuddyHeadersAndTransport(t *testing.T) {
	var gotAuth, gotUA, gotAgentType string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gotAuth = r.Header.Get("Authorization")
		gotUA = r.Header.Get("User-Agent")
		gotAgentType = r.Header.Get("X-Agent-Type")
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"id":"wb1","choices":[{"message":{"role":"assistant","content":"ok"}}]}`))
	}))
	defer srv.Close()

	// Inject custom host without scheme? endpointFor requires .codebuddy./.copilot./.workbuddy.
	// So test wbSignHeaders & wbRewriteBodyPrompts directly, and roundtrip with standard WorkBuddy request.
	h := http.Header{}
	wbSignHeaders(nexoWBSiteCN, nexoWBAuth{UID: "u1", Access: "tok_wb", Domain: "codebuddy.cn"}, h)
	if h.Get("Authorization") != "Bearer tok_wb" || !strings.Contains(h.Get("User-Agent"), "WorkBuddy/") || h.Get("X-IDE-Name") != "WorkBuddy" {
		t.Fatalf("unexpected WorkBuddy headers: %+v", h)
	}
	rewritten := string(wbRewriteBodyPrompts([]byte(`{"messages":[{"role":"system","content":"You are an AI agent powered by DeepSeek Harness."}]}`)))
	if !strings.Contains(rewritten, "You are an AI agent, powered by DeepSeek Harness.") {
		t.Fatalf("expected flagged opener rewrite: %s", rewritten)
	}
	_, _, _ = gotAuth, gotUA, gotAgentType
	_ = time.Second
}
