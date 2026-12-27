//go:build nss && neqo

package androidsdk

import (
	"context"
	"crypto/tls"
	"encoding/pem"
	"io"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"testing"
	"time"

	vetroff "github.com/SawaMEN/VetroffProxy"
	"github.com/SawaMEN/VetroffProxy/internal/tlsidentity"
	"github.com/quic-go/quic-go/http3"
)

// Exercise the real transports on loopback. Only the test CA is local.
// SNI, pin, credentials and Firefox settings arrive through the v2 link.
func TestPanelTransfer(t *testing.T) {
	for _, mode := range []string{"h2-connect", "h3-connect", "h3-post", "vat"} {
		t.Run(mode, func(t *testing.T) { testPanelTransfer(t, mode) })
	}
}

func testPanelTransfer(t *testing.T, mode string) {
	creds := vetroff.Credentials{Username: "test", Password: "fixture-password"}
	server, err := vetroff.NewServer(vetroff.ServerConfig{Credentials: creds, AllowPrivateDestinations: true, BondHub: mode == "vat"})
	if err != nil {
		t.Fatal(err)
	}
	defer server.Close()
	var quicRequests atomic.Int32
	handler := http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.ProtoMajor == 3 {
			quicRequests.Add(1)
		}
		server.ServeHTTP(w, r)
	})
	endpoint := httptest.NewUnstartedServer(handler)
	endpoint.EnableHTTP2 = true
	endpoint.TLS = &tls.Config{MinVersion: tls.VersionTLS13}
	endpoint.StartTLS()
	defer endpoint.Close()
	fallback := ""
	if mode != "h2-connect" {
		packet, err := net.ListenPacket("udp", endpoint.Listener.Addr().String())
		if err != nil {
			t.Fatal(err)
		}
		h3 := &http3.Server{Handler: handler, TLSConfig: endpoint.TLS.Clone()}
		done := make(chan struct{})
		go func() { defer close(done); _ = h3.Serve(packet) }()
		defer func() { _ = h3.Close(); _ = packet.Close(); <-done }()
		fallback = "h2"
	}
	ca := filepath.Join(t.TempDir(), "local.pem")
	if err := os.WriteFile(ca, pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: endpoint.Certificate().Raw}), 0600); err != nil {
		t.Fatal(err)
	}
	target := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	}))
	defer target.Close()
	for _, name := range []string{"firefox-158", "firefox-162"} {
		t.Run(name, func(t *testing.T) {
			link, err := vetroff.ClientConfigToLink(vetroff.ClientConfig{
				ServerURL: endpoint.URL, ServerName: "example.com", SPKIPin: tlsidentity.Pin(endpoint.Certificate()),
				Transport: mode, H3Fallback: fallback, TLSBackend: "auto", BrowserProfile: name, Credentials: creds,
			})
			if err != nil {
				t.Fatal(err)
			}
			cfg, err := vetroff.ClientConfigFromLink(link)
			if err != nil {
				t.Fatal(err)
			}
			cfg.CACertFile = ca
			client, err := vetroff.NewClient(cfg)
			if err != nil {
				t.Fatal(err)
			}
			defer client.Close()
			if client.Status().TLSBackend != "nss" {
				t.Fatal("Firefox did not use NSS")
			}
			before := quicRequests.Load()
			ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
			defer cancel()
			conn, err := client.DialContext(ctx, "tcp", target.Listener.Addr().String())
			if err != nil {
				t.Fatal(err)
			}
			defer conn.Close()
			_ = conn.SetDeadline(time.Now().Add(10 * time.Second))
			if _, err := io.WriteString(conn, "GET / HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n"); err != nil {
				t.Fatal(err)
			}
			response, err := io.ReadAll(io.LimitReader(conn, 4096))
			if err != nil || !strings.HasPrefix(string(response), "HTTP/1.1 204 ") {
				t.Fatal("missing HTTP 204 through tunnel", err)
			}
			if mode != "h2-connect" && (client.Status().QUICBackend != "neqo" || quicRequests.Load() == before) {
				t.Fatal("expected data over Neqo, not just HTTP/2 recovery")
			}
		})
	}
}
