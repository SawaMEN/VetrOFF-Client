// Android launcher for the unmodified Sudoku transport from the pinned release.
package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"

	"github.com/SUDOKU-ASCII/sudoku/internal/app"
	"github.com/SUDOKU-ASCII/sudoku/internal/config"
)

func run() error {
	if len(os.Args) != 2 || os.Getenv("VETROFF_SOCKS_PASSWORD") == "" {
		return errors.New("missing private launcher settings")
	}
	data, err := os.ReadFile(os.Args[1])
	if err != nil {
		return err
	}
	var profile struct {
		Share          string `json:"share"`
		Port           int    `json:"port"`
		ServerOverride string `json:"serverOverride,omitempty"`
	}
	if err = json.Unmarshal(data, &profile); err != nil || profile.Port < 1024 || profile.Port > 65535 {
		return errors.New("invalid launcher config")
	}
	cfg, err := config.BuildConfigFromShortLink(profile.Share)
	if err != nil {
		return err
	}
	if profile.ServerOverride != "" {
		if cfg.HTTPMask.TLS && cfg.HTTPMask.Host == "" {
			if origHost, _, splitErr := net.SplitHostPort(cfg.ServerAddress); splitErr == nil && origHost != "" {
				cfg.HTTPMask.Host = origHost
			}
		}
		cfg.ServerAddress = profile.ServerOverride
	}
	cfg.LocalPort = profile.Port
	cfg.RuleURLs = nil
	cfg.ProxyMode = "global"
	app.RunClientPool([]*config.Config{cfg}, nil)
	return nil
}

func main() {
	if err := run(); err != nil {
		fmt.Fprintln(os.Stderr, "Unable to initialize the Sudoku client")
		os.Exit(1)
	}
}
