// Built inside the pinned Magpie source tree by scripts/build_embedded_magpie.py.
package main

import (
	"cmp"
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"time"

	"github.com/yetone/magpie/internal/androiddns"
	"github.com/yetone/magpie/internal/appdir"
	"github.com/yetone/magpie/internal/gateway"
	"github.com/yetone/magpie/internal/provider"
)

type daemonStartup struct {
	Capability string `json:"capability"`
	Proxy      string `json:"proxy,omitempty"`
}

var daemonAgents = []string{
	"codex",
	provider.ChatGPTAPIID,
	"copilot",
	"gemini",
	"antigravity",
	"claude",
}

func runDaemon() {
	if !filepath.IsAbs(os.Getenv("XDG_CONFIG_HOME")) || !filepath.IsAbs(os.Getenv("XDG_CACHE_HOME")) {
		os.Exit(2)
	}
	_ = os.Setenv("DO_NOT_TRACK", "1")
	log.SetOutput(io.Discard)
	androiddns.Install()
	appdir.UseExecutable("")
	gateway.Version = revision

	var cfg daemonStartup
	decoder := json.NewDecoder(io.LimitReader(os.Stdin, 1<<20))
	decoder.DisallowUnknownFields()
	if decoder.Decode(&cfg) != nil {
		os.Exit(2)
	}
	if len(cfg.Capability) != 64 || strings.Trim(cfg.Capability, "0123456789abcdef") != "" {
		os.Exit(2)
	}
	if cfg.Proxy != "" {
		u, err := url.Parse(cfg.Proxy)
		if err != nil || (u.Scheme != "http" && u.Scheme != "https") || u.Host == "" {
			os.Exit(2)
		}
		_ = os.Setenv("HTTP_PROXY", cfg.Proxy)
		_ = os.Setenv("HTTPS_PROXY", cfg.Proxy)
		_ = os.Setenv("ALL_PROXY", cfg.Proxy)
		_ = os.Setenv("NO_PROXY", "127.0.0.1,localhost,::1")
	}

	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		os.Exit(2)
	}
	addr := listener.Addr().String()
	gw := gateway.New().Handler()
	server := &http.Server{
		Handler:           daemonGateway(addr, cfg.Capability, gw),
		ReadHeaderTimeout: 10 * time.Second,
		IdleTimeout:       90 * time.Second,
		MaxHeaderBytes:    64 << 10,
	}
	fmt.Fprintf(os.Stdout, "NEXO_MAGPIE_DAEMON %s %s\n", revision, addr)
	go func() {
		_, _ = io.Copy(io.Discard, os.Stdin)
		_ = server.Close()
	}()
	_ = server.Serve(listener)
}

func daemonGateway(host, capability string, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Host != host || subtle.ConstantTimeCompare([]byte(r.Header.Get("Authorization")), []byte("Bearer "+capability)) != 1 || r.Header.Get("Origin") != "" {
			http.Error(w, "forbidden", http.StatusForbidden)
			return
		}
		if strings.HasPrefix(r.URL.Path, "/nexo-magpie/") {
			handleDaemonControl(w, r)
			return
		}
		switch r.URL.Path {
		case "/api/hello", "/v1/models", "/models",
			"/v1/chat/completions", "/chat/completions",
			"/v1/responses", "/responses",
			"/v1/messages", "/messages",
			"/v1/messages/count_tokens":
		default:
			if strings.HasPrefix(r.URL.Path, "/v1/models/") {
				break
			}
			http.NotFound(w, r)
			return
		}
		clean := make(http.Header)
		for _, k := range []string{"Accept", "Content-Type"} {
			if v := r.Header.Get(k); v != "" {
				clean.Set(k, v)
			}
		}
		r.Header = clean
		next.ServeHTTP(w, r)
	})
}

func handleDaemonControl(w http.ResponseWriter, r *http.Request) {
	switch {
	case r.Method == http.MethodGet && r.URL.Path == "/nexo-magpie/health":
		writeDaemonJSON(w, http.StatusOK, map[string]any{
			"ok":       true,
			"revision": revision,
		})

	case r.Method == http.MethodGet && r.URL.Path == "/nexo-magpie/accounts":
		var all []provider.Login
		for _, agent := range daemonAgents {
			all = append(all, provider.Logins(agent)...)
		}
		all = append(all, provider.NexoCNLogins()...)
		if all == nil {
			all = []provider.Login{}
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{
			"accounts": all,
		})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/signin/start":
		var req struct {
			Agent string `json:"agent"`
			Site  string `json:"site"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&req) != nil || strings.TrimSpace(req.Agent) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid sign-in request")
			return
		}
		agent := strings.TrimSpace(req.Agent)
		site := strings.TrimSpace(req.Site)
		var st provider.SignInState
		var err error
		if provider.IsNexoCNAgent(agent) {
			st, err = provider.NexoCNStartSignIn(agent, site)
		} else if site != "" {
			st, err = provider.StartSignInAt(agent, site)
		} else {
			st, err = provider.StartSignIn(agent)
		}
		if err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, st)

	case r.Method == http.MethodGet && r.URL.Path == "/nexo-magpie/signin/status":
		id := strings.TrimSpace(r.URL.Query().Get("id"))
		if id == "" {
			writeDaemonError(w, http.StatusBadRequest, "missing sign-in id")
			return
		}
		if st, ok := provider.NexoCNSignInStatus(id); ok {
			writeDaemonJSON(w, http.StatusOK, st)
			return
		}
		st, ok := provider.SignInStatus(id)
		if !ok {
			writeDaemonError(w, http.StatusNotFound, "sign-in session not found")
			return
		}
		writeDaemonJSON(w, http.StatusOK, st)

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/signin/callback":
		var req struct {
			ID  string `json:"id"`
			Raw string `json:"raw"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&req) != nil || strings.TrimSpace(req.ID) == "" || strings.TrimSpace(req.Raw) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid callback payload")
			return
		}
		id := strings.TrimSpace(req.ID)
		raw := strings.TrimSpace(req.Raw)
		var err error
		if _, ok := provider.NexoCNSignInStatus(id); ok {
			err = provider.NexoCNSubmitCallback(id, raw)
		} else {
			err = provider.SubmitSignInCallback(id, raw)
		}
		if err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/signin/cancel":
		var req struct {
			ID string `json:"id"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 16<<10)).Decode(&req) != nil || strings.TrimSpace(req.ID) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid cancel payload")
			return
		}
		id := strings.TrimSpace(req.ID)
		if !provider.NexoCNCancelSignIn(id) {
			provider.CancelSignIn(id)
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/accounts/forget":
		var req struct {
			Agent string `json:"agent"`
			User  string `json:"user"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 32<<10)).Decode(&req) != nil || strings.TrimSpace(req.Agent) == "" || strings.TrimSpace(req.User) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid account payload")
			return
		}
		agent := strings.TrimSpace(req.Agent)
		user := strings.TrimSpace(req.User)
		var err error
		if provider.IsNexoCNAgent(agent) {
			err = provider.NexoCNForget(agent, user)
		} else {
			err = provider.ForgetLogin(agent, user)
		}
		if err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/accounts/toggle":
		var req struct {
			Agent string `json:"agent"`
			User  string `json:"user"`
			On    bool   `json:"on"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 32<<10)).Decode(&req) != nil || strings.TrimSpace(req.Agent) == "" || strings.TrimSpace(req.User) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid toggle payload")
			return
		}
		agent := strings.TrimSpace(req.Agent)
		user := strings.TrimSpace(req.User)
		var err error
		if provider.IsNexoCNAgent(agent) {
			err = provider.NexoCNSetOn(agent, user, req.On)
		} else {
			err = provider.SetLoginOn(agent, user, req.On)
		}
		if err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	case r.Method == http.MethodGet && r.URL.Path == "/nexo-magpie/presets":
		type regionDTO struct {
			ID        string `json:"id"`
			Name      string `json:"name"`
			Chat      string `json:"chat,omitempty"`
			Responses string `json:"responses,omitempty"`
			Anthropic string `json:"anthropic,omitempty"`
		}
		type presetDTO struct {
			ID          string      `json:"id"`
			Name        string      `json:"name"`
			Short       string      `json:"short,omitempty"`
			Icon        string      `json:"icon,omitempty"`
			Kind        string      `json:"kind"`
			RegionGroup string      `json:"regionGroup"`
			Note        string      `json:"note,omitempty"`
			RegionLabel string      `json:"regionLabel,omitempty"`
			NoKey       bool        `json:"noKey,omitempty"`
			Website     string      `json:"website,omitempty"`
			KeysURL     string      `json:"keysUrl,omitempty"`
			Regions     []regionDTO `json:"regions,omitempty"`
		}
		allPresets := provider.Presets()
		out := make([]presetDTO, 0, len(allPresets))
		for _, pr := range allPresets {
			if pr.Kind != provider.KindVendor && pr.Kind != provider.KindRelay {
				continue
			}
			regions := make([]regionDTO, 0, len(pr.Regions))
			for _, reg := range pr.Regions {
				regions = append(regions, regionDTO{
					ID:        reg.ID,
					Name:      reg.Name,
					Chat:      reg.Chat,
					Responses: reg.Responses,
					Anthropic: reg.Anthropic,
				})
			}
			out = append(out, presetDTO{
				ID:          pr.ID,
				Name:        pr.Name,
				Short:       pr.Short,
				Icon:        pr.Icon,
				Kind:        string(pr.Kind),
				RegionGroup: daemonPresetRegionGroup(pr.ID),
				Note:        pr.Note,
				RegionLabel: pr.RegionLabel,
				NoKey:       pr.NoKey,
				Website:     pr.Website,
				KeysURL:     pr.KeysURL,
				Regions:     regions,
			})
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"presets": out})

	case r.Method == http.MethodGet && r.URL.Path == "/nexo-magpie/providers":
		type providerDTO struct {
			ID         string `json:"id"`
			Name       string `json:"name"`
			Preset     string `json:"preset,omitempty"`
			Region     string `json:"region,omitempty"`
			Enabled    bool   `json:"enabled"`
			KeyCount   int    `json:"keyCount"`
			KeyPreview string `json:"keyPreview,omitempty"`
			Chat       string `json:"chat,omitempty"`
			Responses  string `json:"responses,omitempty"`
			Anthropic  string `json:"anthropic,omitempty"`
		}
		all := provider.All()
		out := make([]providerDTO, 0, len(all))
		for _, p := range all {
			if p.Account != nil {
				continue
			}
			keys := p.KeyList()
			preview := ""
			if len(keys) > 0 {
				preview = keys[0].Masked
			}
			out = append(out, providerDTO{
				ID:         p.ID,
				Name:       p.Name,
				Preset:     p.Preset,
				Region:     p.KeyPlan,
				Enabled:    !p.Off,
				KeyCount:   len(keys),
				KeyPreview: preview,
				Chat:       p.Chat,
				Responses:  p.Responses,
				Anthropic:  p.Anthropic,
			})
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"providers": out})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/providers/add":
		var req struct {
			Preset  string   `json:"preset"`
			Region  string   `json:"region"`
			Name    string   `json:"name"`
			APIKey  string   `json:"apiKey"`
			APIKeys []string `json:"apiKeys"`
			BaseURL string   `json:"baseUrl"`
			BaseAPI string   `json:"baseApi"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 128<<10)).Decode(&req) != nil {
			writeDaemonError(w, http.StatusBadRequest, "invalid provider payload")
			return
		}
		presetID := strings.TrimSpace(req.Preset)
		regionID := strings.TrimSpace(req.Region)
		customName := strings.TrimSpace(req.Name)
		baseURL := strings.TrimRight(strings.TrimSpace(req.BaseURL), "/")
		var p provider.Provider
		var err error
		if presetID == "" || presetID == "custom" {
			if baseURL == "" {
				writeDaemonError(w, http.StatusBadRequest, "custom provider requires baseUrl")
				return
			}
			if customName == "" {
				customName = "Custom Provider"
			}
			p = provider.Provider{Name: customName}
			switch strings.ToLower(strings.TrimSpace(req.BaseAPI)) {
			case "anthropic":
				p.Anthropic = baseURL
				p.BaseAPI = "anthropic"
			case "responses":
				p.Responses = baseURL
				p.BaseAPI = "responses"
			default:
				p.Chat = baseURL
				p.BaseAPI = "chat"
			}
		} else {
			p, err = provider.FromPreset(presetID)
			if err != nil {
				writeDaemonError(w, http.StatusBadRequest, err.Error())
				return
			}
			if pr := provider.Preset(presetID); pr != nil && regionID != "" {
				resolvedRegion := provider.RegionID(presetID, regionID)
				for _, reg := range pr.Regions {
					if reg.ID == resolvedRegion || reg.ID == regionID {
						p.Chat = reg.Chat
						p.Responses = reg.Responses
						p.Anthropic = reg.Anthropic
						p.Decide = cmp.Or(reg.Decide, p.Decide)
						p.Catalog = cmp.Or(reg.Catalog, p.Catalog)
						p.KeysURL = cmp.Or(reg.KeysURL, p.KeysURL)
						p.Website = cmp.Or(reg.Website, p.Website)
						p.KeyPlan = reg.ID
						if len(reg.Models) > 0 {
							p.Models = slices.Clone(reg.Models)
						}
						break
					}
				}
			} else if pr := provider.Preset(presetID); pr != nil && len(pr.Models) > 0 {
				p.Models = slices.Clone(pr.Models)
			}
			if customName != "" {
				p.Name = customName
			}
			if baseURL != "" {
				p.Chat = baseURL
			}
		}
		keys := splitDaemonKeys(req.APIKey, req.APIKeys)
		if len(keys) == 0 {
			pr := provider.Preset(presetID)
			if pr == nil || !pr.NoKey {
				writeDaemonError(w, http.StatusBadRequest, "at least one API key is required")
				return
			}
		} else {
			p.Key = keys[0]
			for _, extra := range keys[1:] {
				p.Keys = append(p.Keys, provider.KeyAccount{
					Key:  extra,
					Plan: p.KeyPlan,
				})
			}
		}
		savedID, err := provider.Add(p)
		if err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true, "id": savedID})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/providers/toggle":
		var req struct {
			ID string `json:"id"`
			On bool   `json:"on"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 32<<10)).Decode(&req) != nil || strings.TrimSpace(req.ID) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid provider toggle payload")
			return
		}
		p, err := provider.Find(strings.TrimSpace(req.ID))
		if err != nil {
			writeDaemonError(w, http.StatusNotFound, err.Error())
			return
		}
		p.Off = !req.On
		if err := provider.Save(*p); err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	case r.Method == http.MethodPost && r.URL.Path == "/nexo-magpie/providers/remove":
		var req struct {
			ID string `json:"id"`
		}
		if json.NewDecoder(io.LimitReader(r.Body, 32<<10)).Decode(&req) != nil || strings.TrimSpace(req.ID) == "" {
			writeDaemonError(w, http.StatusBadRequest, "invalid provider remove payload")
			return
		}
		if err := provider.Delete(strings.TrimSpace(req.ID)); err != nil {
			writeDaemonError(w, http.StatusBadRequest, err.Error())
			return
		}
		writeDaemonJSON(w, http.StatusOK, map[string]any{"ok": true})

	default:
		http.NotFound(w, r)
	}
}

func daemonPresetRegionGroup(id string) string {
	switch id {
	case "deepseek", "moonshot-cn", "kimi-code-cn", "zhipu", "minimax-cn",
		"stepfun-cn", "xiaomi", "longcat", "teleai", "baidu-qianfan", "tencent-cloud",
		"huaweicloud", "volcengine", "volcengine-decision", "qwen-cn", "qwen-token-plan",
		"bailian-token-plan", "bailian-decision", "siliconflow", "modelscope", "302ai",
		"aihubmix", "cherryin", "yylx", "pipellm":
		return "cn"
	default:
		return "global"
	}
}

func splitDaemonKeys(raw string, extra []string) []string {
	seen := make(map[string]bool)
	var out []string
	add := func(s string) {
		trimmed := strings.TrimSpace(strings.Trim(s, `"'`))
		if trimmed == "" || seen[trimmed] {
			return
		}
		seen[trimmed] = true
		out = append(out, trimmed)
	}
	for _, item := range extra {
		add(item)
	}
	replacer := strings.NewReplacer("\r\n", "\n", ",", "\n", ";", "\n")
	for _, line := range strings.Split(replacer.Replace(raw), "\n") {
		add(line)
	}
	return out
}

func writeDaemonJSON(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(value)
}

func writeDaemonError(w http.ResponseWriter, status int, msg string) {
	writeDaemonJSON(w, status, map[string]any{"error": msg})
}
