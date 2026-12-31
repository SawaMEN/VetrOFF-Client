package clientprobe

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"net/http/httptrace"
	"net/netip"
	"regexp"
	"strconv"
	"strings"
	"sync/atomic"
	"time"
)

// The private Android provider restricts site names to the user's selection
// from AuditSites. The native interface accepts no paths, ports or user info.
var publicHost = regexp.MustCompile(`^([a-z0-9][a-z0-9-]{0,62}\.)+[a-z]{2,24}$`)
var dnsLabel = regexp.MustCompile(`^[a-f0-9]{40}-[1-3]$`)

func auditTarget(kind string) string {
	switch {
	case kind == "leak4":
		return "https://ipv4.ipleak.net/json/"
	case kind == "leak6":
		return "https://ipv6.ipleak.net/json/"
	case strings.HasPrefix(kind, "dns:") && dnsLabel.MatchString(kind[4:]):
		return "https://" + kind[4:] + ".ipleak.net/dnsdetection/"
	case strings.HasPrefix(kind, "site:") && len(kind) <= 128 && publicHost.MatchString(kind[5:]):
		return "https://" + kind[5:] + "/"
	}
	return ""
}

func audit(ctx context.Context, tr http.RoundTripper, kind string) (string, error) {
	target := auditTarget(kind)
	if target == "" {
		return "", errInspect
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, target, nil)
	if err != nil {
		return "", errInspect
	}
	req.Header.Set("Cache-Control", "no-store")
	req.Header.Set("Accept-Encoding", "identity")
	req.Header.Set("User-Agent", "VetrOFF/1.0 (Android; network diagnostics)")
	var start atomic.Pointer[time.Time]
	if strings.HasPrefix(kind, "site:") {
		// One fresh connection per sample. Match the Android timer by excluding
		// the route dial, DNS, SOCKS negotiation and TLS handshake.
		req.Close = true
		trace := &httptrace.ClientTrace{GotConn: func(httptrace.GotConnInfo) {
			now := time.Now()
			start.Store(&now)
		}}
		req = req.WithContext(httptrace.WithClientTrace(req.Context(), trace))
	}
	resp, err := tr.RoundTrip(req)
	if err != nil {
		return "", errInspect
	}
	defer resp.Body.Close()
	if strings.HasPrefix(kind, "site:") {
		var ms int64
		if when := start.Load(); when != nil {
			ms = max(1, time.Since(*when).Milliseconds())
		}
		return strconv.Itoa(resp.StatusCode) + "," + strconv.FormatInt(ms, 10), nil
	}
	if resp.StatusCode != http.StatusOK {
		return "", errInspect
	}
	raw, err := io.ReadAll(io.LimitReader(resp.Body, 16385))
	if err != nil || len(raw) > 16384 {
		return "", errInspect
	}
	// Discard all fields other than public IPs, including geolocation and DNS counts.
	valid := func(ip string) bool {
		addr, err := netip.ParseAddr(ip)
		return err == nil && addr.IsGlobalUnicast() && !addr.Unmap().IsPrivate() && addr.Zone() == "" && !addr.Is4In6()
	}
	var value any
	if strings.HasPrefix(kind, "dns:") {
		var dns struct {
			IP map[string]json.RawMessage `json:"ip"`
		}
		if json.Unmarshal(raw, &dns) != nil || dns.IP == nil {
			return "", errInspect
		}
		ips := map[string]int{}
		for ip := range dns.IP {
			if valid(ip) && len(ips) < 24 {
				ips[ip] = 1
			}
		}
		value = ips
	} else {
		var exit struct {
			IP string `json:"ip"`
		}
		if json.Unmarshal(raw, &exit) != nil || !valid(exit.IP) || (kind == "leak6") != strings.Contains(exit.IP, ":") {
			return "", errInspect
		}
		value = exit.IP
	}
	clean, err := json.Marshal(map[string]any{"ip": value})
	return string(clean), err
}
