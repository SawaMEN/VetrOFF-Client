package clientprobe

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"io"
	"net"
	"net/http"
	"net/http/httptrace"
	"net/netip"
	"strconv"
	"sync/atomic"
	"time"
)

const transferBytes = 2 << 20

var errInspect = errors.New("tunnel inspection failed")

// Inspect only runs on explicit user action. No system proxy, redirects, cookies
// or fallback to the phone's network. Never pass the raw response to Android.
func Inspect(parent context.Context, dial func(context.Context, string, string) (net.Conn, error), kind string) (string, error) {
	if dial == nil {
		return "", errInspect
	}
	limit := 20 * time.Second
	if auditTarget(kind) != "" {
		limit = 6 * time.Second
	}
	ctx, cancel := context.WithTimeout(parent, limit)
	defer cancel()
	transport := &http.Transport{
		DialContext: func(_ context.Context, network, address string) (net.Conn, error) {
			return dial(ctx, network, address)
		},
		DisableCompression: true, MaxResponseHeaderBytes: 32 << 10,
	}
	defer transport.CloseIdleConnections()
	if auditTarget(kind) != "" {
		return audit(ctx, transport, kind)
	}
	result, err := inspect(ctx, transport, "https://speed.cloudflare.com", kind)
	if err != nil {
		return "", errInspect
	}
	return result, nil
}

func inspect(ctx context.Context, transport http.RoundTripper, base, kind string) (string, error) {
	method, path := http.MethodGet, "/meta"
	var body io.Reader
	switch kind {
	case "exit":
	case "download":
		path = "/__down?bytes=" + strconv.Itoa(transferBytes)
	case "upload":
		method, path = http.MethodPost, "/__up"
		body = bytes.NewReader(make([]byte, transferBytes))
	default:
		return "", errInspect
	}
	var start time.Time
	var wrote atomic.Bool
	trace := &httptrace.ClientTrace{
		GotConn:      func(httptrace.GotConnInfo) { start = time.Now() },
		WroteRequest: func(info httptrace.WroteRequestInfo) { wrote.Store(info.Err == nil) },
	}
	req, err := http.NewRequestWithContext(httptrace.WithClientTrace(ctx, trace), method, base+path, body)
	if err != nil {
		return "", err
	}
	req.Header.Set("Cache-Control", "no-store")
	req.Header.Set("Accept-Encoding", "identity")
	if kind == "upload" {
		req.Header.Set("Content-Type", "application/octet-stream")
	}
	// A single RoundTrip cannot follow a redirect, including to a local address.
	resp, err := transport.RoundTrip(req)
	if err != nil {
		return "", err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK || resp.Header.Get("Content-Encoding") != "" && resp.Header.Get("Content-Encoding") != "identity" {
		return "", errInspect
	}
	if kind == "exit" {
		data, err := io.ReadAll(io.LimitReader(resp.Body, 16385))
		var info struct {
			IP      string      `json:"clientIp"`
			Country string      `json:"country"`
			City    string      `json:"city"`
			Network string      `json:"asOrganization"`
			ASN     json.Number `json:"asn"`
		}
		if err != nil || len(data) > 16384 || json.Unmarshal(data, &info) != nil {
			return "", errInspect
		}
		ip, err := netip.ParseAddr(info.IP)
		if err != nil || !ip.IsGlobalUnicast() || ip.IsPrivate() || ip.Zone() != "" {
			return "", errInspect
		}
		safe, err := json.Marshal(info)
		return string(safe), err
	}
	if kind == "download" {
		n, err := io.Copy(io.Discard, io.LimitReader(resp.Body, transferBytes+1))
		if err != nil || n != transferBytes {
			return "", errInspect
		}
	} else if n, err := io.Copy(io.Discard, io.LimitReader(resp.Body, 4097)); err != nil || n > 4096 {
		return "", errInspect
	}
	elapsed := time.Since(start)
	if start.IsZero() || elapsed <= 0 || (kind == "upload" && !wrote.Load()) {
		return "", errInspect
	}
	return strconv.FormatInt(int64(transferBytes/elapsed.Seconds()), 10), nil
}
