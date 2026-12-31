package clientprobe

import (
	"context"
	"io"
	"net"
	"net/http"
	"net/http/httptrace"
	"strings"
	"testing"
	"testing/synctest"
	"time"
)

type testHTTP func(*http.Request) (*http.Response, error)

func (f testHTTP) RoundTrip(req *http.Request) (*http.Response, error) { return f(req) }

func TestAudit(t *testing.T) {
	t.Run("timing excludes connection setup", func(t *testing.T) {
		synctest.Test(t, func(t *testing.T) {
			tr := testHTTP(func(req *http.Request) (*http.Response, error) {
				trace := httptrace.ContextClientTrace(req.Context())
				if !req.Close || trace == nil || trace.GotConn == nil {
					t.Fatal("expected a fresh connection with a timing hook")
				}
				time.Sleep(2 * time.Second) // DNS, proxy and TLS
				trace.GotConn(httptrace.GotConnInfo{})
				time.Sleep(37 * time.Millisecond)
				return &http.Response{StatusCode: 200, Body: http.NoBody}, nil
			})
			if got, err := audit(t.Context(), tr, "site:www.google.com"); err != nil || got != "200,37" {
				t.Fatal(got, err)
			}
		})
	})
	for _, kind := range []string{"site:localhost", "site:192.168.1.1", "site:https://example.org", "site:user@domain.org", "site:example.org:443", "site:example.org/path", "site:example.org\r\n", "dns:arbitrary"} {
		if auditTarget(kind) != "" {
			t.Fatal(kind)
		}
	}
	for _, tc := range []struct {
		kind       string
		status     int
		body, want string
	}{
		{"site:www.ozon.ru", 302, "", "302,"},
		{"site:chatgpt.com", 403, "", "403,"},
		{"site:www.wildberries.ru", 498, "", "498,0"}, // missing timing trace must not produce a fake millisecond
		{"leak4", 200, `{"ip":"203.0.113.1","other":"secret"}`, `{"ip":"203.0.113.1"}`},
		{"leak6", 200, `{"ip":"2001:db8::1"}`, `{"ip":"2001:db8::1"}`},
		{"leak4", 200, `{"ip":"127.0.0.1"}`, ""},
		{"leak6", 200, `{"ip":"203.0.113.1"}`, ""},
		{"leak4", 302, `{"ip":"203.0.113.1"}`, ""},
		{"leak4", 200, strings.Repeat("x", 16385), ""},
		{"dns:" + strings.Repeat("a", 40) + "-1", 200, `{"session":"secret","ip":{"203.0.113.3":3,"::1":9,"host":0}}`, `{"ip":{"203.0.113.3":1}}`},
	} {
		calls := 0
		tr := testHTTP(func(req *http.Request) (*http.Response, error) {
			calls++
			if req.URL.Scheme != "https" || req.URL.String() != auditTarget(tc.kind) {
				t.Fatal(req.URL)
			}
			return &http.Response{StatusCode: tc.status, Header: http.Header{"Location": []string{"https://localhost/"}}, Body: io.NopCloser(strings.NewReader(tc.body))}, nil
		})
		got, err := audit(t.Context(), tr, tc.kind)
		if calls != 1 || (tc.want == "") != (err != nil) || !strings.HasPrefix(got, tc.want) {
			t.Fatal(tc.kind, got, err)
		}
	}
	called := false
	_, err := Inspect(t.Context(), func(ctx context.Context, network, addr string) (net.Conn, error) {
		called = addr == "www.ozon.ru:443" && network == "tcp"
		return nil, errInspect
	}, "site:www.ozon.ru")
	if !called || err == nil {
		t.Fatal("must only dial through supplied route")
	}
}
