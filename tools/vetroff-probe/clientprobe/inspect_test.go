package clientprobe

import (
	"context"
	"io"
	"net/http"
	"net/http/httptest"
	"strconv"
	"strings"
	"testing"
)

func TestInspect(t *testing.T) {
	const meta = `{"clientIp":"203.0.113.8","country":"FR","asn":1234,"asOrganization":"Test","city":"Paris","secret":"omit"}`
	server := httptest.NewTLSServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch r.URL.Path {
		case "/meta":
			io.WriteString(w, meta)
		case "/__down":
			if r.URL.Query().Get("bytes") != strconv.Itoa(transferBytes) || r.Method != "GET" {
				t.Error("download request")
			}
			io.Copy(w, strings.NewReader(strings.Repeat("x", transferBytes)))
		case "/__up":
			if n, err := io.Copy(io.Discard, r.Body); r.Method != "POST" || n != transferBytes || err != nil {
				t.Error("upload request")
			}
		case "/redirect/meta":
			http.Redirect(w, r, "/meta", 302)
		case "/overflow/meta":
			io.WriteString(w, meta+strings.Repeat(" ", 16384))
		case "/invalid/meta":
			io.WriteString(w, `{"clientIp":"localhost"}`)
		case "/short/__down":
			io.WriteString(w, "truncated")
		default:
			w.WriteHeader(403)
		}
	}))
	defer server.Close()
	client := server.Client()
	for _, kind := range []string{"exit", "download", "upload"} {
		value, err := inspect(t.Context(), client.Transport, server.URL, kind)
		if err != nil {
			t.Fatal(kind, err)
		}
		if kind == "exit" {
			if !strings.Contains(value, "203.0.113.8") || strings.Contains(value, "secret") {
				t.Fatal("metadata not sanitized")
			}
		} else if rate, err := strconv.ParseInt(value, 10, 64); err != nil || rate <= 0 {
			t.Fatal(kind, value)
		}
	}
	for prefix, kind := range map[string]string{"/redirect": "exit", "/overflow": "exit", "/invalid": "exit", "/short": "download", "/blocked": "upload", "": "other"} {
		if _, err := inspect(t.Context(), client.Transport, server.URL+prefix, kind); err == nil {
			t.Fatal("accepted", prefix, kind)
		}
	}
	ctx, cancel := context.WithCancel(t.Context())
	cancel()
	if _, err := inspect(ctx, client.Transport, server.URL, "exit"); err == nil {
		t.Fatal("ignored cancellation")
	}
	if _, err := Inspect(t.Context(), nil, "exit"); err == nil {
		t.Fatal("accepted missing VPN")
	}
}
