package androidsdk

import (
	"encoding/base64"
	"fmt"
	"strings"
	"testing"

	vetroff "github.com/SawaMEN/VetroffProxy"
	"github.com/SawaMEN/VetroffProxy/internal/buildinfo"
)

func TestPanelH2Links(t *testing.T) {
	for _, browser := range []string{"none", "firefox-158", "firefox-162"} {
		t.Run(browser, func(t *testing.T) {
			mode := `"v":1`
			if browser != "none" {
				mode = fmt.Sprintf(`"v":2,"security":"tls","browser_profile":%q`, browser)
			}
			raw := `{"attempt_timeout":"5s","balance":"failover","bond":false,"connect_timeout":"15s","discover":false,"encryption":"tls13","padding":false,"password":"test-password","pin_sha256":"sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=","pipeline":"auto","servers":["https://edge.example.org:49109"],"sni":"web.example.org","tls":"auto","transport":"h2-connect","username":"fixture",` + mode + "}"
			link := "vetroff://" + base64.RawURLEncoding.EncodeToString([]byte(raw))
			cfg, err := vetroff.ClientConfigFromLink(link)
			if err != nil || cfg.ServerName != "web.example.org" || cfg.SPKIPin == "" || (browser != "none" && cfg.BrowserProfile != browser) {
				t.Fatal("profile was rejected or lost its TLS settings")
			}
			err = ValidateLink(link)
			if browser != "none" && !buildinfo.NSSAvailable {
				if err == nil || !strings.Contains(err.Error(), "NSS") {
					t.Fatal("expected a missing NSS error on the portable build", err)
				}
			} else if err != nil {
				t.Fatal(err)
			}
		})
	}
}

func TestProbeRejectsMalformedLink(t *testing.T) {
	if _, err := ProbeLatency("vetroff://invalid!"); err == nil {
		t.Fatal("invalid link accepted")
	}
}
