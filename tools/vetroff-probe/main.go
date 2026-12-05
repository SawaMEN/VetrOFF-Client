package main

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"os"
	"strings"
	"time"

	vetroff "github.com/SawaMEN/VetroffProxy"
)

func probe(urls []string) error {
	const maxLink = 64 * 1024
	data, err := io.ReadAll(io.LimitReader(os.Stdin, maxLink+1))
	if err != nil || len(data) > maxLink {
		return fmt.Errorf("invalid input")
	}
	c, err := vetroff.NewClientFromLink(strings.TrimSpace(string(data)))
	if err != nil {
		return err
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
	for _, url := range urls {
		if millis, err := measure(client, url, 6*time.Second); err == nil {
			fmt.Println(millis)
			return nil
		}
	}
	return fmt.Errorf("HTTPS probe did not receive an expected response")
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
		return 0, fmt.Errorf("invalid response")
	}
	return max(1, time.Since(started).Milliseconds()), nil
}

func main() {
	if probe(os.Args[1:]) != nil {
		os.Exit(1)
	}
}
