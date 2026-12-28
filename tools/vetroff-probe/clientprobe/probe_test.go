package clientprobe

import (
	"context"
	"crypto/tls"
	"encoding/pem"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sync/atomic"
	"testing"
	"time"

	vetroff "github.com/SawaMEN/VetroffProxy"
)

func TestLatency(t *testing.T) {
	var count atomic.Int32
	server := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/ok" {
			w.WriteHeader(http.StatusOK)
			return
		}
		if count.Add(1) == 2 {
			time.Sleep(500 * time.Millisecond)
		}
		w.WriteHeader(http.StatusNoContent)
	}))
	defer server.Close()
	// Bind the test HTTPS transport to a real VetroffProxy H2 client.
	credentials := vetroff.Credentials{Username: "tester", Password: "fixture-password"}
	proxy, err := vetroff.NewServer(vetroff.ServerConfig{Credentials: credentials, AllowPrivateDestinations: true})
	if err != nil {
		t.Fatal(err)
	}
	defer proxy.Close()
	var proxied atomic.Int32
	upstream := httptest.NewUnstartedServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		proxied.Add(1)
		proxy.ServeHTTP(w, r)
	}))
	upstream.EnableHTTP2 = true
	upstream.TLS = &tls.Config{MinVersion: tls.VersionTLS13}
	upstream.StartTLS()
	defer upstream.Close()
	ca := filepath.Join(t.TempDir(), "ca.pem")
	if err := os.WriteFile(ca, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: upstream.Certificate().Raw}), 0600); err != nil {
		t.Fatal(err)
	}
	backend, err := vetroff.NewClient(vetroff.ClientConfig{ServerURL: upstream.URL, Credentials: credentials, Transport: "h2-connect", TLSBackend: "go", CACertFile: ca})
	if err != nil {
		t.Fatal(err)
	}
	defer backend.Close()
	client := server.Client()
	client.Transport.(*http.Transport).DialContext = backend.DialContext
	defer client.CloseIdleConnections()
	ms, err := measure(t.Context(), client, server.URL+"/ok")
	if err != nil || ms < 1 || ms >= 450 || count.Load() != 3 || proxied.Load() == 0 {
		t.Fatalf("median = %d ms, requests = %d, err = %v", ms, count.Load(), err)
	}
	if _, err := measure(t.Context(), client, server.URL); err == nil {
		t.Fatal("accepted a non-204 response")
	}
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	if _, err := measure(ctx, client, server.URL+"/ok"); err == nil || count.Load() != 3 {
		t.Fatal("cancelled check sent a request")
	}
}
