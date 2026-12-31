// Package clientprobe measures the same HTTPS transactions on existing and temporary VetroffProxy clients.
package clientprobe

import (
	"context"
	"errors"
	"net"
	"net/http"
	"net/http/httptrace"
	"slices"
	"time"
)

func Probe(ctx context.Context, dial func(context.Context, string, string) (net.Conn, error)) (int64, error) {
	transport := &http.Transport{DialContext: dial, MaxResponseHeaderBytes: 32 << 10}
	defer transport.CloseIdleConnections()
	client := &http.Client{Transport: transport, CheckRedirect: func(*http.Request, []*http.Request) error {
		return http.ErrUseLastResponse
	}}
	for _, url := range []string{"https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204"} {
		if ctx.Err() != nil {
			break
		}
		if millis, err := measure(ctx, client, url); err == nil {
			return millis, nil
		}
	}
	return 0, errors.New("HTTPS probe did not receive an expected response")
}

func measure(parent context.Context, client *http.Client, url string) (int64, error) {
	ctx, cancel := context.WithTimeout(parent, 7*time.Second)
	defer cancel()
	samples := make([]int64, 3)
	for i := range samples {
		req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
		if err != nil {
			return 0, err
		}
		req.Header.Set("Cache-Control", "no-cache")
		// GotConn runs after the tunnel and TLS are established, including on retries.
		var started time.Time
		trace := &httptrace.ClientTrace{GotConn: func(httptrace.GotConnInfo) { started = time.Now() }}
		resp, err := client.Do(req.WithContext(httptrace.WithClientTrace(ctx, trace)))
		if err != nil {
			return 0, err
		}
		elapsed := time.Since(started)
		resp.Body.Close()
		if resp.StatusCode != http.StatusNoContent || started.IsZero() {
			return 0, errors.New("invalid response")
		}
		samples[i] = max(1, elapsed.Milliseconds())
	}
	slices.Sort(samples)
	return samples[1], nil
}
