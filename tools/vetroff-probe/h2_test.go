//go:build nss

package androidsdk

import (
	"context"
	"crypto/tls"
	"encoding/pem"
	"io"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	vetroff "github.com/SawaMEN/VetroffProxy"
	"github.com/SawaMEN/VetroffProxy/internal/tlsidentity"
)

// Exercise an actual HTTP/2 CONNECT on loopback. Only the test CA is local.
// SNI, pin, credentials and Firefox settings arrive through the v2 link.
func TestPanelH2Transfer(t *testing.T) {
	creds := vetroff.Credentials{Username: "test", Password: "fixture-password"}
	server, err := vetroff.NewServer(vetroff.ServerConfig{Credentials: creds, AllowPrivateDestinations: true})
	if err != nil {
		t.Fatal(err)
	}
	endpoint := httptest.NewUnstartedServer(http.HandlerFunc(server.ServeHTTP))
	endpoint.EnableHTTP2 = true
	endpoint.TLS = &tls.Config{MinVersion: tls.VersionTLS13}
	endpoint.StartTLS()
	defer endpoint.Close()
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
				Transport: "h2-connect", TLSBackend: "auto", BrowserProfile: name, Credentials: creds,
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
				t.Fatal("missing HTTP 204 through H2 CONNECT", err)
			}
		})
	}
}
