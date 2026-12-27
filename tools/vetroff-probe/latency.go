package androidsdk

import (
	"context"
	"errors"
	"net/http"
	"time"

	vetroff "github.com/SawaMEN/VetroffProxy"
)

// ProbeLatency returns the first successful HTTPS 204 latency in milliseconds.
// Errors crossing the JNI boundary never contain link or network details.
func ProbeLatency(link string) (int64, error) {
	c, err := vetroff.NewClientFromLink(link)
	if err != nil {
		return 0, errors.New("invalid or unsupported VetroffProxy profile")
	}
	defer c.Close()
	transport := &http.Transport{DialContext: c.DialContext, DisableKeepAlives: true}
	defer transport.CloseIdleConnections()
	client := &http.Client{
		Transport: transport,
		CheckRedirect: func(*http.Request, []*http.Request) error {
			return http.ErrUseLastResponse
		},
	}
	for _, url := range []string{"https://www.gstatic.com/generate_204", "https://cp.cloudflare.com/generate_204"} {
		if millis, err := measure(client, url, 6*time.Second); err == nil {
			return millis, nil
		}
	}
	return 0, errors.New("HTTPS probe did not receive an expected response")
}

func measure(client *http.Client, url string, timeout time.Duration) (int64, error) {
	ctx, cancel := context.WithTimeout(context.Background(), timeout)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return 0, err
	}
	started := time.Now()
	resp, err := client.Do(req)
	if err != nil {
		return 0, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		return 0, errors.New("invalid response")
	}
	return max(1, time.Since(started).Milliseconds()), nil
}
