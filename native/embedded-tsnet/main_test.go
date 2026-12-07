package main

import (
	"bufio"
	"bytes"
	"context"
	"encoding/binary"
	"encoding/json"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"net/netip"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"tailscale.com/ipn/ipnstate"
	"tailscale.com/types/key"
)

type fakeBackend struct {
	mu             sync.Mutex
	status         *ipnstate.Status
	loginTriggered bool
	loggedOut      bool
	dialedAddrs    []string
	listeners      map[string]net.Listener
}

func newFakeBackend() *fakeBackend {
	return &fakeBackend{
		listeners: make(map[string]net.Listener),
		status: &ipnstate.Status{
			BackendState: "Running",
			TailscaleIPs: []netip.Addr{netip.MustParseAddr("100.64.0.42")},
			Self: &ipnstate.PeerStatus{
				DNSName: "nexo-android.tail1234.ts.net.",
			},
			Peer: map[key.NodePublic]*ipnstate.PeerStatus{
				key.NewNode().Public(): {
					HostName:     "home-pc",
					DNSName:      "home-pc.tail1234.ts.net.",
					TailscaleIPs: []netip.Addr{netip.MustParseAddr("100.64.0.10")},
					Online:       true,
				},
			},
		},
	}
}

func (f *fakeBackend) Start() error { return nil }
func (f *fakeBackend) Close() error { return nil }

func (f *fakeBackend) Dial(ctx context.Context, network, addr string) (net.Conn, error) {
	f.mu.Lock()
	f.dialedAddrs = append(f.dialedAddrs, addr)
	f.mu.Unlock()
	return (&net.Dialer{Timeout: 5 * time.Second}).DialContext(ctx, network, addr)
}

func (f *fakeBackend) Listen(network, addr string) (net.Listener, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, err
	}
	f.mu.Lock()
	f.listeners[addr] = ln
	f.mu.Unlock()
	return ln, nil
}

func (f *fakeBackend) Status(ctx context.Context) (*ipnstate.Status, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	return f.status, nil
}

func (f *fakeBackend) StartLoginInteractive(ctx context.Context) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.loginTriggered = true
	return nil
}

func (f *fakeBackend) Logout(ctx context.Context) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.loggedOut = true
	return nil
}

func TestIsTailnetHost(t *testing.T) {
	cases := []struct {
		host string
		want bool
	}{
		{"100.64.0.1", true},
		{"100.127.255.254", true},
		{"100.63.255.255", false},
		{"100.128.0.1", false},
		{"fd7a:115c:a1e0::1", true},
		{"[fd7a:115c:a1e0::ab12]", true},
		{"fd7a:115c:a1e1::1", false},
		{"home-pc.tail9a8b.ts.net", true},
		{"HOME-PC.tail9a8b.ts.net.", true},
		{"example.com", false},
		{"127.0.0.1", false},
	}
	for _, tc := range cases {
		if got := isTailnetHost(tc.host); got != tc.want {
			t.Fatalf("isTailnetHost(%q) = %v, want %v", tc.host, got, tc.want)
		}
	}
}

func TestControlAPIAuthStatusForwardsAndLogout(t *testing.T) {
	fb := newFakeBackend()
	shutCalled := make(chan struct{}, 1)
	d := newDaemon(fb, "secret-token-123", false, func() {
		select {
		case shutCalled <- struct{}{}:
		default:
		}
	})
	ts := httptest.NewServer(d.controlHandler())
	defer ts.Close()

	// Unauthorized request must fail with 401.
	resp, err := http.Get(ts.URL + "/status")
	if err != nil {
		t.Fatalf("GET /status: %v", err)
	}
	resp.Body.Close()
	if resp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expected 401, got %d", resp.StatusCode)
	}

	// Authorized GET /status returns connected state, IP, MagicDNS, peers.
	req, _ := http.NewRequest(http.MethodGet, ts.URL+"/status", nil)
	req.Header.Set("Authorization", "Bearer secret-token-123")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("authorized GET /status: %v", err)
	}
	var st statusPayload
	if err := json.NewDecoder(resp.Body).Decode(&st); err != nil {
		t.Fatalf("decode status: %v", err)
	}
	resp.Body.Close()
	if st.State != "connected" || st.TailnetIP != "100.64.0.42" || st.MagicDNSName != "nexo-android.tail1234.ts.net" {
		t.Fatalf("unexpected status: %+v", st)
	}
	if len(st.Peers) != 1 || st.Peers[0].IP != "100.64.0.10" || !st.Peers[0].Online {
		t.Fatalf("unexpected peers: %+v", st.Peers)
	}

	// Start a local echo server to test inbound forwarding end-to-end.
	echoLn, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("echo listen: %v", err)
	}
	defer echoLn.Close()
	go func() {
		for {
			c, aErr := echoLn.Accept()
			if aErr != nil {
				return
			}
			go func(conn net.Conn) {
				defer conn.Close()
				_, _ = io.Copy(conn, conn)
			}(c)
		}
	}()
	echoPort := echoLn.Addr().(*net.TCPAddr).Port

	body := bytes.NewBufferString(`{"name":"a2a","listenPort":43121,"localPort":` + strconv.Itoa(echoPort) + `}`)
	req, _ = http.NewRequest(http.MethodPost, ts.URL+"/forwards", body)
	req.Header.Set("Authorization", "Bearer secret-token-123")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("POST /forwards: %v", err)
	}
	var fwd forwardInfo
	if err := json.NewDecoder(resp.Body).Decode(&fwd); err != nil {
		t.Fatalf("decode forward: %v", err)
	}
	resp.Body.Close()
	if !fwd.Active || fwd.Name != "a2a" || fwd.ListenPort != 43121 {
		t.Fatalf("unexpected forward: %+v", fwd)
	}

	// Dial the fake tsnet listener and verify bidirectional forwarding.
	fb.mu.Lock()
	tsLn := fb.listeners[":43121"]
	fb.mu.Unlock()
	if tsLn == nil {
		t.Fatalf("expected tsnet listener on :43121")
	}
	conn, err := net.DialTimeout("tcp", tsLn.Addr().String(), 3*time.Second)
	if err != nil {
		t.Fatalf("dial forward: %v", err)
	}
	_, _ = conn.Write([]byte("ping-nexo"))
	buf := make([]byte, 9)
	if _, err := io.ReadFull(conn, buf); err != nil {
		t.Fatalf("read echo: %v", err)
	}
	conn.Close()
	if string(buf) != "ping-nexo" {
		t.Fatalf("got %q, want ping-nexo", string(buf))
	}

	// DELETE /forwards removes forward.
	req, _ = http.NewRequest(http.MethodDelete, ts.URL+"/forwards?name=a2a", nil)
	req.Header.Set("Authorization", "Bearer secret-token-123")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("DELETE /forwards: %v", err)
	}
	resp.Body.Close()
	if len(d.snapshotForwards()) != 0 {
		t.Fatalf("expected forward removed")
	}

	// POST /logout calls backend.Logout.
	req, _ = http.NewRequest(http.MethodPost, ts.URL+"/logout", nil)
	req.Header.Set("Authorization", "Bearer secret-token-123")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("POST /logout: %v", err)
	}
	resp.Body.Close()
	fb.mu.Lock()
	loggedOut := fb.loggedOut
	fb.mu.Unlock()
	if !loggedOut {
		t.Fatalf("expected logout to be invoked")
	}

	// POST /shutdown triggers cancel.
	req, _ = http.NewRequest(http.MethodPost, ts.URL+"/shutdown", nil)
	req.Header.Set("Authorization", "Bearer secret-token-123")
	resp, err = http.DefaultClient.Do(req)
	if err != nil {
		t.Fatalf("POST /shutdown: %v", err)
	}
	resp.Body.Close()
	select {
	case <-shutCalled:
	case <-time.After(2 * time.Second):
		t.Fatalf("shutdown cancel was not triggered")
	}
}

func TestSocks5ProxyConnect(t *testing.T) {
	echoLn, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("echo listen: %v", err)
	}
	defer echoLn.Close()
	go func() {
		c, aErr := echoLn.Accept()
		if aErr != nil {
			return
		}
		defer c.Close()
		_, _ = io.Copy(c, c)
	}()
	echoPort := echoLn.Addr().(*net.TCPAddr).Port

	srv, err := newSocks5Server("127.0.0.1:0", func(ctx context.Context, network, addr string) (net.Conn, error) {
		return (&net.Dialer{Timeout: 3 * time.Second}).DialContext(ctx, network, addr)
	}, true)
	if err != nil {
		t.Fatalf("newSocks5Server: %v", err)
	}
	defer srv.Close()
	go srv.Serve()

	conn, err := net.DialTimeout("tcp", net.JoinHostPort("127.0.0.1", strconv.Itoa(srv.Port())), 3*time.Second)
	if err != nil {
		t.Fatalf("dial socks5: %v", err)
	}
	defer conn.Close()

	// Greeting: SOCKS5, 1 method, NO AUTH.
	_, _ = conn.Write([]byte{0x05, 0x01, 0x00})
	var authResp [2]byte
	if _, err := io.ReadFull(conn, authResp[:]); err != nil || authResp != [2]byte{0x05, 0x00} {
		t.Fatalf("bad socks5 auth resp: %v %v", authResp, err)
	}

	// CONNECT 127.0.0.1:echoPort
	req := []byte{0x05, 0x01, 0x00, 0x01, 127, 0, 0, 1, 0, 0}
	binary.BigEndian.PutUint16(req[8:10], uint16(echoPort))
	_, _ = conn.Write(req)
	var rep [10]byte
	if _, err := io.ReadFull(conn, rep[:]); err != nil || rep[1] != 0x00 {
		t.Fatalf("bad socks5 connect resp: %v %v", rep, err)
	}

	_, _ = conn.Write([]byte("hello-socks5"))
	buf := make([]byte, 12)
	if _, err := io.ReadFull(conn, buf); err != nil || string(buf) != "hello-socks5" {
		t.Fatalf("socks5 echo failed: %q err=%v", string(buf), err)
	}
}

func TestHTTPProxyForwardAndConnect(t *testing.T) {
	upstream := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = io.WriteString(w, "ok-from-tailnet")
	}))
	defer upstream.Close()

	srv, err := newHTTPProxyServer("127.0.0.1:0", func(ctx context.Context, network, addr string) (net.Conn, error) {
		return (&net.Dialer{Timeout: 3 * time.Second}).DialContext(ctx, network, addr)
	}, true)
	if err != nil {
		t.Fatalf("newHTTPProxyServer: %v", err)
	}
	defer srv.Close()
	go srv.Serve()

	proxyURL, _ := url.Parse("http://127.0.0.1:" + strconv.Itoa(srv.Port()))
	client := &http.Client{
		Transport: &http.Transport{Proxy: http.ProxyURL(proxyURL)},
		Timeout:   5 * time.Second,
	}
	resp, err := client.Get(upstream.URL + "/api/tags")
	if err != nil {
		t.Fatalf("http forward proxy GET: %v", err)
	}
	raw, _ := io.ReadAll(resp.Body)
	resp.Body.Close()
	if string(raw) != "ok-from-tailnet" {
		t.Fatalf("unexpected forward body: %q", string(raw))
	}

	// Test HTTP CONNECT tunnel directly against upstream host:port.
	u, _ := url.Parse(upstream.URL)
	conn, err := net.DialTimeout("tcp", net.JoinHostPort("127.0.0.1", strconv.Itoa(srv.Port())), 3*time.Second)
	if err != nil {
		t.Fatalf("dial http proxy: %v", err)
	}
	defer conn.Close()
	_, _ = io.WriteString(conn, "CONNECT "+u.Host+" HTTP/1.1\r\nHost: "+u.Host+"\r\n\r\n")
	br := bufio.NewReader(conn)
	statusLine, err := br.ReadString('\n')
	if err != nil || !strings.Contains(statusLine, "200") {
		t.Fatalf("unexpected CONNECT status: %q err=%v", statusLine, err)
	}
	for {
		line, lErr := br.ReadString('\n')
		if lErr != nil || line == "\r\n" {
			break
		}
	}
	_, _ = io.WriteString(conn, "GET / HTTP/1.1\r\nHost: "+u.Host+"\r\nConnection: close\r\n\r\n")
	tunBody, _ := io.ReadAll(br)
	if !strings.Contains(string(tunBody), "ok-from-tailnet") {
		t.Fatalf("unexpected CONNECT tunnel response: %q", string(tunBody))
	}
}

func TestDialTargetBypassesTsnetForPublicHostsWithoutExitNode(t *testing.T) {
	echoLn, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatalf("listen: %v", err)
	}
	defer echoLn.Close()
	go func() {
		if c, aErr := echoLn.Accept(); aErr == nil {
			_ = c.Close()
		}
	}()
	fb := newFakeBackend()
	d := newDaemon(fb, "tok", true, nil)
	d.hasExitNode.Store(false)
	// Direct loopback never goes through tsnet backend even when routeAll is true.
	conn, err := d.dialTarget(context.Background(), "tcp", echoLn.Addr().String())
	if err != nil {
		t.Fatalf("dial loopback failed: %v", err)
	}
	_ = conn.Close()
	fb.mu.Lock()
	dialCount := len(fb.dialedAddrs)
	fb.mu.Unlock()
	if dialCount != 0 {
		t.Fatalf("expected 0 backend dials for direct host without exit node, got %d", dialCount)
	}
	if !isPrivateLanHost("192.168.1.50") || isPrivateLanHost("8.8.8.8") || isPrivateLanHost("api.deepseek.com") {
		t.Fatalf("unexpected isPrivateLanHost classification")
	}
}
