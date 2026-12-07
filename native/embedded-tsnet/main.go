package main

import (
	"context"
	"crypto/subtle"
	"encoding/json"
	"errors"
	"flag"
	"fmt"
	"io"
	"log"
	"net"
	"net/http"
	"os"
	"os/signal"
	"sort"
	"strings"
	"sync"
	"sync/atomic"
	"syscall"
	"time"

	"tailscale.com/client/local"
	"tailscale.com/ipn/ipnstate"
	"tailscale.com/net/netmon"
	"tailscale.com/tsnet"
)

type peerInfo struct {
	Name   string `json:"name"`
	IP     string `json:"ip"`
	Online bool   `json:"online"`
}

type forwardInfo struct {
	Name       string `json:"name"`
	ListenPort int    `json:"listenPort"`
	LocalPort  int    `json:"localPort"`
	Active     bool   `json:"active"`
	Error      string `json:"error,omitempty"`
}

type statusPayload struct {
	State          string        `json:"state"`
	LoginURL       string        `json:"loginUrl"`
	TailnetIP      string        `json:"tailnetIp"`
	MagicDNSName   string        `json:"magicDnsName"`
	SocksPort      int           `json:"socksPort"`
	HTTPPort       int           `json:"httpPort"`
	RouteAll       bool          `json:"routeAll"`
	ExitNodeActive bool          `json:"exitNodeActive"`
	Peers          []peerInfo    `json:"peers"`
	Forwards       []forwardInfo `json:"forwards"`
	Error          string        `json:"error,omitempty"`
}

type handshakePayload struct {
	Ready       bool `json:"ready"`
	ControlPort int  `json:"controlPort"`
	SocksPort   int  `json:"socksPort"`
	HTTPPort    int  `json:"httpPort"`
}

type tsBackend interface {
	Start() error
	Close() error
	Dial(ctx context.Context, network, addr string) (net.Conn, error)
	Listen(network, addr string) (net.Listener, error)
	Status(ctx context.Context) (*ipnstate.Status, error)
	StartLoginInteractive(ctx context.Context) error
	Logout(ctx context.Context) error
}

type realTsnetBackend struct {
	server *tsnet.Server
	mu     sync.Mutex
	lc     *local.Client
}

func (b *realTsnetBackend) Start() error {
	return b.server.Start()
}

func (b *realTsnetBackend) Close() error {
	return b.server.Close()
}

func (b *realTsnetBackend) Dial(ctx context.Context, network, addr string) (net.Conn, error) {
	return b.server.Dial(ctx, network, addr)
}

func (b *realTsnetBackend) Listen(network, addr string) (net.Listener, error) {
	return b.server.Listen(network, addr)
}

func (b *realTsnetBackend) localClient() (*local.Client, error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if b.lc != nil {
		return b.lc, nil
	}
	lc, err := b.server.LocalClient()
	if err != nil {
		return nil, err
	}
	b.lc = lc
	return lc, nil
}

func (b *realTsnetBackend) Status(ctx context.Context) (*ipnstate.Status, error) {
	lc, err := b.localClient()
	if err != nil {
		return nil, err
	}
	return lc.Status(ctx)
}

func (b *realTsnetBackend) StartLoginInteractive(ctx context.Context) error {
	lc, err := b.localClient()
	if err != nil {
		return err
	}
	return lc.StartLoginInteractive(ctx)
}

func (b *realTsnetBackend) Logout(ctx context.Context) error {
	lc, err := b.localClient()
	if err != nil {
		return err
	}
	return lc.Logout(ctx)
}

type forwardEntry struct {
	name       string
	listenPort int
	localPort  int
	listener   net.Listener
	lastErr    string
}

type daemon struct {
	backend        tsBackend
	authToken      string
	routeAll       atomic.Bool
	hasExitNode    atomic.Bool
	socks          *socks5Server
	httpProxy      *httpProxyServer
	directDialer   *net.Dialer
	shutdownCancel context.CancelFunc

	mu               sync.Mutex
	forwards         map[string]*forwardEntry
	loginRequested   bool
	loginRequestedAt time.Time
	started          bool
	startErr         string
	lastLoginURL     string
	lastLogErr       string
}

func newDaemon(backend tsBackend, authToken string, routeAll bool, shutdownCancel context.CancelFunc) *daemon {
	d := &daemon{
		backend:        backend,
		authToken:      authToken,
		directDialer:   &net.Dialer{Timeout: 15 * time.Second, KeepAlive: 30 * time.Second},
		shutdownCancel: shutdownCancel,
		forwards:       make(map[string]*forwardEntry),
	}
	d.routeAll.Store(routeAll)
	return d
}

func (d *daemon) dialTarget(ctx context.Context, network, addr string) (net.Conn, error) {
	host, _, err := net.SplitHostPort(addr)
	if err != nil {
		return nil, err
	}
	// Always route tailnet CGNAT/ULA/*.ts.net and single-label MagicDNS hostnames via tsnet.
	tailnetOnly := isTailnetHost(host) || (!strings.Contains(host, ".") && !strings.Contains(host, ":") && !isLoopbackHost(host))
	if tailnetOnly {
		return d.backend.Dial(ctx, network, addr)
	}
	// Only send non-tailnet traffic through tsnet when routeAll is enabled AND either a Tailscale
	// exit node is online or the target is a private LAN subnet IP; fall back to direct dial on error
	// so public cloud APIs never fail with 502 when no exit node is configured.
	if d.routeAll.Load() && !isLoopbackHost(host) && (d.hasExitNode.Load() || isPrivateLanHost(host)) {
		tsCtx, cancel := context.WithTimeout(ctx, 4*time.Second)
		conn, dialErr := d.backend.Dial(tsCtx, network, addr)
		cancel()
		if dialErr == nil {
			return conn, nil
		}
	}
	return d.directDialer.DialContext(ctx, network, addr)
}

func (d *daemon) authorized(r *http.Request) bool {
	if d.authToken == "" {
		return true
	}
	header := r.Header.Get("Authorization")
	const prefix = "Bearer "
	if !strings.HasPrefix(header, prefix) {
		return false
	}
	provided := header[len(prefix):]
	return subtle.ConstantTimeCompare([]byte(provided), []byte(d.authToken)) == 1
}

func (d *daemon) controlHandler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/status", d.handleStatus)
	mux.HandleFunc("/login", d.handleLogin)
	mux.HandleFunc("/forwards", d.handleForwards)
	mux.HandleFunc("/config", d.handleConfig)
	mux.HandleFunc("/logout", d.handleLogout)
	mux.HandleFunc("/shutdown", d.handleShutdown)
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !d.authorized(r) {
			writeJSON(w, http.StatusUnauthorized, map[string]string{"error": "unauthorized"})
			return
		}
		mux.ServeHTTP(w, r)
	})
}

func (d *daemon) handleStatus(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 5*time.Second)
	defer cancel()
	payload := d.collectStatus(ctx)
	writeJSON(w, http.StatusOK, payload)
}

func (d *daemon) collectStatus(ctx context.Context) statusPayload {
	socksPort := 0
	if d.socks != nil {
		socksPort = d.socks.Port()
	}
	httpPort := 0
	if d.httpProxy != nil {
		httpPort = d.httpProxy.Port()
	}
	out := statusPayload{
		State:     "starting",
		SocksPort: socksPort,
		HTTPPort:  httpPort,
		RouteAll:  d.routeAll.Load(),
		Peers:     []peerInfo{},
		Forwards:  d.snapshotForwards(),
	}

	d.mu.Lock()
	startErr := d.startErr
	lastLogErr := d.lastLogErr
	d.mu.Unlock()
	if startErr != "" {
		out.State = "stopped"
		out.Error = startErr
		return out
	}

	st, err := d.backend.Status(ctx)
	if err != nil || st == nil {
		out.State = "starting"
		if err != nil {
			out.Error = err.Error()
		} else if lastLogErr != "" {
			out.Error = lastLogErr
		}
		return out
	}

	loginURL := strings.TrimSpace(st.AuthURL)
	if loginURL != "" {
		d.mu.Lock()
		d.lastLoginURL = loginURL
		d.mu.Unlock()
	}

	switch st.BackendState {
	case "Running":
		out.State = "connected"
		exitActive := st.ExitNodeStatus != nil && st.ExitNodeStatus.Online
		d.hasExitNode.Store(exitActive)
		out.ExitNodeActive = exitActive
		d.mu.Lock()
		d.loginRequested = false
		d.lastLoginURL = ""
		d.lastLogErr = ""
		d.mu.Unlock()
		d.reconcileForwards()
		out.Forwards = d.snapshotForwards()
	case "NeedsLogin":
		d.hasExitNode.Store(false)
		out.State = "needs_login"
		if loginURL == "" {
			d.maybeTriggerInteractiveLogin(ctx, false)
			d.mu.Lock()
			loginURL = d.lastLoginURL
			d.mu.Unlock()
		}
		out.LoginURL = loginURL
		if loginURL == "" && lastLogErr != "" {
			out.Error = lastLogErr
		}
	case "Stopped", "NoState":
		out.State = "stopped"
		if lastLogErr != "" {
			out.Error = lastLogErr
		}
	default:
		if loginURL != "" {
			out.State = "needs_login"
			out.LoginURL = loginURL
		} else {
			out.State = "starting"
			if lastLogErr != "" {
				out.Error = lastLogErr
			}
		}
	}

	for _, ip := range st.TailscaleIPs {
		if ip.Is4() {
			out.TailnetIP = ip.String()
			break
		}
	}
	if out.TailnetIP == "" && len(st.TailscaleIPs) > 0 {
		out.TailnetIP = st.TailscaleIPs[0].String()
	}
	if st.Self != nil {
		out.MagicDNSName = strings.TrimSuffix(st.Self.DNSName, ".")
	}

	peers := make([]peerInfo, 0, len(st.Peer))
	for _, p := range st.Peer {
		if p == nil {
			continue
		}
		ipStr := ""
		for _, ip := range p.TailscaleIPs {
			if ip.Is4() {
				ipStr = ip.String()
				break
			}
		}
		if ipStr == "" && len(p.TailscaleIPs) > 0 {
			ipStr = p.TailscaleIPs[0].String()
		}
		name := strings.TrimSuffix(p.DNSName, ".")
		if name == "" {
			name = p.HostName
		}
		peers = append(peers, peerInfo{
			Name:   name,
			IP:     ipStr,
			Online: p.Online,
		})
	}
	sort.Slice(peers, func(i, j int) bool {
		if peers[i].Online != peers[j].Online {
			return peers[i].Online
		}
		return peers[i].Name < peers[j].Name
	})
	out.Peers = peers
	return out
}

func (d *daemon) handleLogin(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	d.maybeTriggerInteractiveLogin(r.Context(), true)
	deadline := time.Now().Add(2500 * time.Millisecond)
	var latest statusPayload
	for {
		ctx, cancel := context.WithTimeout(r.Context(), 2*time.Second)
		latest = d.collectStatus(ctx)
		cancel()
		if latest.LoginURL != "" || latest.State == "connected" || latest.State == "stopped" || time.Now().After(deadline) {
			break
		}
		select {
		case <-r.Context().Done():
			writeJSON(w, http.StatusOK, latest)
			return
		case <-time.After(250 * time.Millisecond):
		}
	}
	writeJSON(w, http.StatusOK, latest)
}

func (d *daemon) maybeTriggerInteractiveLogin(ctx context.Context, force bool) {
	d.mu.Lock()
	if !force && d.loginRequested && time.Since(d.loginRequestedAt) < 8*time.Second {
		d.mu.Unlock()
		return
	}
	d.loginRequested = true
	d.loginRequestedAt = time.Now()
	d.mu.Unlock()

	go func() {
		loginCtx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
		defer cancel()
		if err := d.backend.StartLoginInteractive(loginCtx); err != nil {
			d.recordLogErr("login: " + err.Error())
		}
	}()
}

func (d *daemon) recordLogErr(msg string) {
	trimmed := strings.TrimSpace(msg)
	if trimmed == "" {
		return
	}
	if len(trimmed) > 220 {
		trimmed = trimmed[:220]
	}
	d.mu.Lock()
	d.lastLogErr = trimmed
	d.mu.Unlock()
}

func (d *daemon) handleForwards(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		writeJSON(w, http.StatusOK, map[string]any{"forwards": d.snapshotForwards()})
	case http.MethodPost:
		var req struct {
			Name       string `json:"name"`
			ListenPort int    `json:"listenPort"`
			LocalPort  int    `json:"localPort"`
		}
		if err := json.NewDecoder(io.LimitReader(r.Body, 16*1024)).Decode(&req); err != nil {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid json"})
			return
		}
		req.Name = strings.TrimSpace(req.Name)
		if req.Name == "" || req.ListenPort < 1 || req.ListenPort > 65535 || req.LocalPort < 1 || req.LocalPort > 65535 {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid forward parameters"})
			return
		}
		info := d.upsertForward(req.Name, req.ListenPort, req.LocalPort)
		writeJSON(w, http.StatusOK, info)
	case http.MethodDelete:
		name := strings.TrimSpace(r.URL.Query().Get("name"))
		if name == "" {
			writeJSON(w, http.StatusBadRequest, map[string]string{"error": "name required"})
			return
		}
		d.removeForward(name)
		writeJSON(w, http.StatusOK, map[string]any{"ok": true, "name": name})
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
	}
}

func (d *daemon) upsertForward(name string, listenPort, localPort int) forwardInfo {
	d.mu.Lock()
	if existing, ok := d.forwards[name]; ok {
		if existing.listenPort == listenPort && existing.localPort == localPort && existing.listener != nil {
			info := forwardInfo{
				Name:       existing.name,
				ListenPort: existing.listenPort,
				LocalPort:  existing.localPort,
				Active:     true,
			}
			d.mu.Unlock()
			return info
		}
		if existing.listener != nil {
			_ = existing.listener.Close()
		}
	}
	entry := &forwardEntry{
		name:       name,
		listenPort: listenPort,
		localPort:  localPort,
	}
	d.forwards[name] = entry
	d.mu.Unlock()

	d.tryActivateForward(entry)
	d.mu.Lock()
	defer d.mu.Unlock()
	return forwardInfo{
		Name:       entry.name,
		ListenPort: entry.listenPort,
		LocalPort:  entry.localPort,
		Active:     entry.listener != nil,
		Error:      entry.lastErr,
	}
}

func (d *daemon) tryActivateForward(entry *forwardEntry) {
	ln, err := d.backend.Listen("tcp", fmt.Sprintf(":%d", entry.listenPort))
	d.mu.Lock()
	current, exists := d.forwards[entry.name]
	if !exists || current != entry {
		d.mu.Unlock()
		if ln != nil {
			_ = ln.Close()
		}
		return
	}
	if err != nil {
		entry.lastErr = err.Error()
		d.mu.Unlock()
		return
	}
	entry.listener = ln
	entry.lastErr = ""
	localPort := entry.localPort
	d.mu.Unlock()

	go d.serveForward(ln, localPort)
}

func (d *daemon) reconcileForwards() {
	d.mu.Lock()
	pending := make([]*forwardEntry, 0)
	for _, entry := range d.forwards {
		if entry.listener == nil {
			pending = append(pending, entry)
		}
	}
	d.mu.Unlock()
	for _, entry := range pending {
		d.tryActivateForward(entry)
	}
}

func (d *daemon) serveForward(ln net.Listener, localPort int) {
	target := fmt.Sprintf("127.0.0.1:%d", localPort)
	for {
		inConn, err := ln.Accept()
		if err != nil {
			return
		}
		go func(c net.Conn) {
			defer c.Close()
			outConn, dErr := d.directDialer.Dial("tcp", target)
			if dErr != nil {
				return
			}
			defer outConn.Close()
			pipeBidirectional(c, outConn)
		}(inConn)
	}
}

func (d *daemon) removeForward(name string) {
	d.mu.Lock()
	entry, ok := d.forwards[name]
	if ok {
		delete(d.forwards, name)
	}
	d.mu.Unlock()
	if ok && entry.listener != nil {
		_ = entry.listener.Close()
	}
}

func (d *daemon) closeAllForwards() {
	d.mu.Lock()
	entries := make([]*forwardEntry, 0, len(d.forwards))
	for _, e := range d.forwards {
		entries = append(entries, e)
	}
	d.forwards = make(map[string]*forwardEntry)
	d.mu.Unlock()
	for _, e := range entries {
		if e.listener != nil {
			_ = e.listener.Close()
		}
	}
}

func (d *daemon) snapshotForwards() []forwardInfo {
	d.mu.Lock()
	defer d.mu.Unlock()
	out := make([]forwardInfo, 0, len(d.forwards))
	for _, e := range d.forwards {
		out = append(out, forwardInfo{
			Name:       e.name,
			ListenPort: e.listenPort,
			LocalPort:  e.localPort,
			Active:     e.listener != nil,
			Error:      e.lastErr,
		})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name < out[j].Name })
	return out
}

func (d *daemon) handleConfig(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	var req struct {
		RouteAll *bool `json:"routeAll"`
	}
	if err := json.NewDecoder(io.LimitReader(r.Body, 4*1024)).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]string{"error": "invalid json"})
		return
	}
	if req.RouteAll != nil {
		d.routeAll.Store(*req.RouteAll)
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true, "routeAll": d.routeAll.Load()})
}

func (d *daemon) handleLogout(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 10*time.Second)
	defer cancel()
	if err := d.backend.Logout(ctx); err != nil {
		writeJSON(w, http.StatusInternalServerError, map[string]string{"error": err.Error()})
		return
	}
	d.mu.Lock()
	d.loginRequested = false
	d.lastLoginURL = ""
	d.mu.Unlock()
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
}

func (d *daemon) handleShutdown(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]string{"error": "method not allowed"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"ok": true})
	if d.shutdownCancel != nil {
		go func() {
			time.Sleep(50 * time.Millisecond)
			d.shutdownCancel()
		}()
	}
}

func writeJSON(w http.ResponseWriter, status int, payload any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(payload)
}

// configureAndroidDNS installs a pure-Go fallback resolver on Android where /etc/resolv.conf
// is absent under CGO_ENABLED=0, prioritizing non-link-local IPv4 DNS servers from Android LinkProperties.
func configureAndroidDNS(dnsCSV string) {
	v4Servers := make([]string, 0, 8)
	v6Servers := make([]string, 0, 4)
	seen := make(map[string]struct{})
	addServer := func(raw string) {
		trimmed := strings.TrimSpace(raw)
		if trimmed == "" || strings.Contains(trimmed, "%") {
			return
		}
		host := trimmed
		port := "53"
		if h, p, err := net.SplitHostPort(trimmed); err == nil {
			host = h
			port = p
		} else {
			host = strings.Trim(trimmed, "[]")
		}
		lowerHost := strings.ToLower(host)
		if strings.HasPrefix(lowerHost, "fe80:") {
			return
		}
		ip := net.ParseIP(host)
		if ip != nil && (ip.IsLinkLocalUnicast() || ip.IsLinkLocalMulticast()) {
			return
		}
		formatted := net.JoinHostPort(host, port)
		if _, ok := seen[formatted]; ok {
			return
		}
		seen[formatted] = struct{}{}
		if ip != nil && ip.To4() == nil {
			v6Servers = append(v6Servers, formatted)
		} else {
			v4Servers = append(v4Servers, formatted)
		}
	}
	for _, part := range strings.Split(dnsCSV, ",") {
		addServer(part)
	}
	servers := append(v4Servers, v6Servers...)
	_, resolvErr := os.Stat("/etc/resolv.conf")
	if len(servers) == 0 && resolvErr == nil {
		return
	}
	// Fallback public resolvers when LinkProperties DNS is unavailable or unreachable.
	for _, fallback := range []string{"223.5.5.5:53", "119.29.29.29:53", "1.1.1.1:53", "8.8.8.8:53"} {
		if _, ok := seen[fallback]; !ok {
			seen[fallback] = struct{}{}
			servers = append(servers, fallback)
		}
	}
	dialer := &net.Dialer{Timeout: 3 * time.Second}
	var cursor atomic.Uint32
	net.DefaultResolver = &net.Resolver{
		PreferGo: true,
		Dial: func(ctx context.Context, network, _ string) (net.Conn, error) {
			idx := int(cursor.Add(1)-1) % len(servers)
			var lastErr error
			for i := 0; i < len(servers); i++ {
				target := servers[(idx+i)%len(servers)]
				conn, err := dialer.DialContext(ctx, network, target)
				if err == nil {
					return conn, nil
				}
				lastErr = err
			}
			if lastErr == nil {
				lastErr = errors.New("no dns servers configured")
			}
			return nil, lastErr
		},
	}
}

func requireLoopbackAddr(raw string) (string, error) {
	host, _, err := net.SplitHostPort(raw)
	if err != nil {
		return "", fmt.Errorf("invalid listen address %q: %w", raw, err)
	}
	if !isLoopbackHost(host) {
		return "", fmt.Errorf("listen address %q must be loopback", raw)
	}
	return raw, nil
}

func parseAndroidInterfacesSpec(spec string) []netmon.Interface {
	var out []netmon.Interface
	hasLoopback := false
	nextIdx := 1
	for _, entry := range strings.Split(spec, ";") {
		entry = strings.TrimSpace(entry)
		if entry == "" {
			continue
		}
		namePart, addrsPart, hasEq := strings.Cut(entry, "=")
		name := strings.TrimSpace(namePart)
		if name == "" || !hasEq {
			continue
		}
		var altAddrs []net.Addr
		for _, rawCIDR := range strings.Split(addrsPart, ",") {
			rawCIDR = strings.TrimSpace(rawCIDR)
			if rawCIDR == "" {
				continue
			}
			if ip, ipNet, err := net.ParseCIDR(rawCIDR); err == nil && ipNet != nil {
				ipNet.IP = ip
				altAddrs = append(altAddrs, ipNet)
			} else if ip := net.ParseIP(rawCIDR); ip != nil {
				mask := net.CIDRMask(32, 32)
				if ip.To4() == nil {
					mask = net.CIDRMask(128, 128)
				}
				altAddrs = append(altAddrs, &net.IPNet{IP: ip, Mask: mask})
			}
		}
		if len(altAddrs) == 0 {
			continue
		}
		flags := net.FlagUp | net.FlagRunning | net.FlagMulticast | net.FlagBroadcast
		if name == "lo" {
			flags = net.FlagUp | net.FlagRunning | net.FlagLoopback
			hasLoopback = true
		}
		out = append(out, netmon.Interface{
			Interface: &net.Interface{
				Index: nextIdx,
				MTU:   1500,
				Name:  name,
				Flags: flags,
			},
			AltAddrs: altAddrs,
		})
		nextIdx++
	}
	if !hasLoopback {
		out = append(out, netmon.Interface{
			Interface: &net.Interface{
				Index: nextIdx,
				MTU:   65536,
				Name:  "lo",
				Flags: net.FlagUp | net.FlagRunning | net.FlagLoopback,
			},
			AltAddrs: []net.Addr{
				&net.IPNet{IP: net.IPv4(127, 0, 0, 1), Mask: net.CIDRMask(8, 32)},
			},
		})
	}
	return out
}

func configureAndroidNetmon(ifacesSpec, defaultRouteIf string) {
	parsed := parseAndroidInterfacesSpec(ifacesSpec)
	defaultIf := strings.TrimSpace(defaultRouteIf)
	if defaultIf == "" {
		for _, iface := range parsed {
			if iface.Interface != nil && iface.Name != "lo" {
				defaultIf = iface.Name
				break
			}
		}
	}
	if defaultIf == "" {
		defaultIf = "wlan0"
	}
	updateAndroidDefaultRouteInterface(defaultIf)

	// Android SDK 30+ blocks Go's net.Interfaces() via SELinux NETLINK_ROUTE (EACCES).
	// Register an alternate getter backed by Android LinkProperties/NetworkInterface so
	// tsnet.Server.Start() never crashes with "route ip+net: netlinkrib: permission denied".
	netmon.RegisterInterfaceGetter(func() ([]netmon.Interface, error) {
		if len(parsed) > 1 || (len(parsed) == 1 && parsed[0].Name != "lo") {
			return parsed, nil
		}
		if ifs, err := net.Interfaces(); err == nil && len(ifs) > 0 {
			res := make([]netmon.Interface, len(ifs))
			for i := range ifs {
				ifCopy := ifs[i]
				res[i] = netmon.Interface{Interface: &ifCopy}
			}
			return res, nil
		}
		// Safe fallback when Android blocks netlink and no spec was supplied.
		return []netmon.Interface{
			{
				Interface: &net.Interface{
					Index: 1,
					MTU:   65536,
					Name:  "lo",
					Flags: net.FlagUp | net.FlagRunning | net.FlagLoopback,
				},
				AltAddrs: []net.Addr{
					&net.IPNet{IP: net.IPv4(127, 0, 0, 1), Mask: net.CIDRMask(8, 32)},
				},
			},
			{
				Interface: &net.Interface{
					Index: 2,
					MTU:   1500,
					Name:  defaultIf,
					Flags: net.FlagUp | net.FlagRunning | net.FlagBroadcast | net.FlagMulticast,
				},
				AltAddrs: []net.Addr{
					&net.IPNet{IP: net.IPv4(192, 0, 2, 2), Mask: net.CIDRMask(24, 32)},
				},
			},
		}, nil
	})
}

func main() {
	stateDir := flag.String("state-dir", "", "directory for tsnet persistent state")
	hostname := flag.String("hostname", "nexo-android", "Tailscale node hostname")
	controlAddr := flag.String("control-addr", "127.0.0.1:0", "loopback HTTP control listen address")
	authToken := flag.String("auth-token", "", "bearer token for HTTP control API")
	socksAddr := flag.String("socks-addr", "127.0.0.1:0", "loopback SOCKS5 proxy listen address")
	httpAddr := flag.String("http-addr", "127.0.0.1:0", "loopback HTTP proxy listen address")
	authKeyEnv := flag.String("authkey-env", "", "env var name holding optional Tailscale auth key")
	controlURL := flag.String("control-url", "", "optional custom Headscale/Tailscale control URL")
	dnsServers := flag.String("dns-servers", "", "optional comma-separated DNS servers for Android")
	androidIfaces := flag.String("android-interfaces", "", "optional semicolon-separated Android interfaces (name=cidr,...)")
	defaultRouteIf := flag.String("default-route-if", "", "optional Android active default route interface name")
	routeAll := flag.Bool("route-all", false, "route all non-loopback proxy traffic via tsnet")
	flag.Parse()

	configureAndroidDNS(*dnsServers)
	configureAndroidNetmon(*androidIfaces, *defaultRouteIf)

	token := strings.TrimSpace(*authToken)
	if token == "" {
		token = strings.TrimSpace(os.Getenv("NEXO_TSNET_AUTH_TOKEN"))
		_ = os.Unsetenv("NEXO_TSNET_AUTH_TOKEN")
	}

	authKey := ""
	if envName := strings.TrimSpace(*authKeyEnv); envName != "" {
		authKey = strings.TrimSpace(os.Getenv(envName))
		_ = os.Unsetenv(envName)
	}

	safeControlAddr, err := requireLoopbackAddr(*controlAddr)
	if err != nil {
		log.Fatalf("control-addr: %v", err)
	}
	safeSocksAddr, err := requireLoopbackAddr(*socksAddr)
	if err != nil {
		log.Fatalf("socks-addr: %v", err)
	}
	safeHTTPAddr, err := requireLoopbackAddr(*httpAddr)
	if err != nil {
		log.Fatalf("http-addr: %v", err)
	}

	dir := strings.TrimSpace(*stateDir)
	if dir == "" {
		tmp, tmpErr := os.MkdirTemp("", "nexo-tsnet-*")
		if tmpErr != nil {
			log.Fatalf("state-dir: %v", tmpErr)
		}
		dir = tmp
	} else if mkErr := os.MkdirAll(dir, 0o700); mkErr != nil {
		log.Fatalf("state-dir mkdir: %v", mkErr)
	}

	cleanHostname := strings.TrimSpace(*hostname)
	if cleanHostname == "" {
		cleanHostname = "nexo-android"
	}

	ctx, cancel := signal.NotifyContext(context.Background(), syscall.SIGINT, syscall.SIGTERM)
	defer cancel()

	tsServer := &tsnet.Server{
		Dir:        dir,
		Hostname:   cleanHostname,
		AuthKey:    authKey,
		ControlURL: strings.TrimSpace(*controlURL),
	}
	backend := &realTsnetBackend{server: tsServer}
	d := newDaemon(backend, token, *routeAll, cancel)
	tsServer.Logf = func(format string, args ...any) {
		msg := fmt.Sprintf(format, args...)
		lower := strings.ToLower(msg)
		if strings.Contains(lower, "x509:") ||
			strings.Contains(lower, "permission denied") ||
			strings.Contains(lower, "no such host") ||
			strings.Contains(lower, "connection refused") ||
			strings.Contains(lower, "i/o timeout") ||
			strings.Contains(lower, "invalid key") ||
			strings.Contains(lower, "unauthorized") ||
			strings.Contains(lower, "authkey") ||
			strings.Contains(lower, "http 401") ||
			strings.Contains(lower, "http 403") ||
			(strings.Contains(lower, "controlclient:") && (strings.Contains(lower, "err") || strings.Contains(lower, "fail"))) {
			d.recordLogErr(msg)
			_, _ = fmt.Fprintln(os.Stderr, msg)
		}
	}

	controlLn, err := net.Listen("tcp", safeControlAddr)
	if err != nil {
		log.Fatalf("control listen: %v", err)
	}
	socksSrv, err := newSocks5Server(safeSocksAddr, d.dialTarget, false)
	if err != nil {
		_ = controlLn.Close()
		log.Fatalf("socks5 listen: %v", err)
	}
	httpSrv, err := newHTTPProxyServer(safeHTTPAddr, d.dialTarget, false)
	if err != nil {
		_ = socksSrv.Close()
		_ = controlLn.Close()
		log.Fatalf("http proxy listen: %v", err)
	}
	d.socks = socksSrv
	d.httpProxy = httpSrv

	controlSrv := &http.Server{
		Handler:           d.controlHandler(),
		ReadHeaderTimeout: 10 * time.Second,
	}

	go socksSrv.Serve()
	go httpSrv.Serve()
	go func() {
		_ = controlSrv.Serve(controlLn)
	}()

	// Start tsnet asynchronously so /status immediately reports starting / needs_login.
	go func() {
		if startErr := backend.Start(); startErr != nil {
			d.mu.Lock()
			d.startErr = startErr.Error()
			d.mu.Unlock()
		}
	}()

	// Watch stdin pipe if attached to parent Android process so daemon exits if parent dies.
	if fi, statErr := os.Stdin.Stat(); statErr == nil && (fi.Mode()&os.ModeNamedPipe) != 0 {
		go func() {
			_, _ = io.Copy(io.Discard, os.Stdin)
			cancel()
		}()
	}

	controlPort := 0
	if addr, ok := controlLn.Addr().(*net.TCPAddr); ok {
		controlPort = addr.Port
	}
	line, _ := json.Marshal(handshakePayload{
		Ready:       true,
		ControlPort: controlPort,
		SocksPort:   socksSrv.Port(),
		HTTPPort:    httpSrv.Port(),
	})
	_, _ = fmt.Fprintln(os.Stdout, string(line))

	<-ctx.Done()

	d.closeAllForwards()
	_ = socksSrv.Close()
	_ = httpSrv.Close()
	shutCtx, shutCancel := context.WithTimeout(context.Background(), 2*time.Second)
	_ = controlSrv.Shutdown(shutCtx)
	shutCancel()
	_ = backend.Close()
}
