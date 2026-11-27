package gateway

import (
	"context"
	"errors"
	"net"
	"net/http"
	"net/netip"
	"net/url"
	"strings"
	"time"
)

// Used only by the Nexo host. Supply an immutable target before building the handler;
// do not inherit proxies, cross-origin redirects, or Magpie's transport replays.
var nexoUpstream *url.URL
var nexoAddresses []netip.Addr

func SetNexoEmbeddedUpstream(target *url.URL, addresses []string) {
	nexoUpstream = target
	nexoAddresses = nil
	for _, address := range addresses {
		ip, err := netip.ParseAddr(address)
		if err == nil && ip.Zone() == "" && nexoPublicAddress(ip.Unmap()) {
			nexoAddresses = append(nexoAddresses, ip.Unmap())
		}
	}
}

func nexoEmbeddedClient() *http.Client {
	target := nexoUpstream
	transport := &http.Transport{
		DialContext:           nexoPublicDial,
		ForceAttemptHTTP2:     true,
		MaxIdleConnsPerHost:   2,
		IdleConnTimeout:       20 * time.Second,
		TLSHandshakeTimeout:   10 * time.Second,
		ResponseHeaderTimeout: 120 * time.Second,
	}
	return &http.Client{
		Transport:     nexoRestrictedTransport{target, transport},
		CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse },
	}
}

type nexoRestrictedTransport struct {
	target *url.URL
	next   http.RoundTripper
}

func (t nexoRestrictedTransport) RoundTrip(req *http.Request) (*http.Response, error) {
	if req.URL.Scheme != "https" || req.URL.User != nil || req.URL.RawQuery != "" ||
		!strings.EqualFold(req.URL.Host, t.target.Host) || req.Method != "POST" ||
		req.URL.EscapedPath() != strings.TrimRight(t.target.EscapedPath(), "/")+"/chat/completions" {
		return nil, errors.New("embedded upstream destination rejected")
	}
	return t.next.RoundTrip(req)
}

func nexoPublicDial(ctx context.Context, network, addr string) (net.Conn, error) {
	ctx, cancel := context.WithTimeout(ctx, 12*time.Second)
	defer cancel()
	host, port, err := net.SplitHostPort(addr)
	if err != nil || port != "443" || !strings.EqualFold(host, nexoUpstream.Hostname()) {
		return nil, errors.New("invalid upstream address")
	}
	dial := net.Dialer{Timeout: 3 * time.Second}
	for _, ip := range nexoAddresses {
		conn, err := dial.DialContext(ctx, network, net.JoinHostPort(ip.String(), port))
		if err == nil {
			return conn, nil
		}
	}
	return nil, errors.New("embedded upstream public address unavailable")
}

func nexoPublicAddress(ip netip.Addr) bool {
	if !ip.IsGlobalUnicast() || ip.IsPrivate() || ip.IsLinkLocalUnicast() {
		return false
	}
	// Shared address space is not a public upstream. Only native global IPv6 is accepted.
	if ip.Is4() {
		return !netip.MustParsePrefix("100.64.0.0/10").Contains(ip) && !netip.MustParsePrefix("0.0.0.0/8").Contains(ip)
	}
	return netip.MustParsePrefix("2000::/3").Contains(ip) && !netip.MustParsePrefix("2002::/16").Contains(ip)
}
