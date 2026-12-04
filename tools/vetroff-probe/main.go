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

const probeURL = "https://www.gstatic.com/generate_204"

func probe() error {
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
	ctx, cancel := context.WithTimeout(context.Background(), 6*time.Second)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, probeURL, nil)
	if err != nil {
		return err
	}
	started := time.Now()
	resp, err := client.Do(req)
	if err != nil {
		return err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusNoContent {
		return fmt.Errorf("invalid response")
	}
	fmt.Println(max(1, time.Since(started).Milliseconds()))
	return nil
}

func main() {
	if probe() != nil {
		os.Exit(1)
	}
}
