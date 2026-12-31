package androidtun

import (
	"errors"

	"github.com/SawaMEN/VetroffProxy/internal/clientprobe"
)

// ProbeLatency uses the running TUN backend and stops when the session is cancelled.
func (s *Session) ProbeLatency() (int64, error) {
	if !s.Running() || s.client == nil {
		return 0, errors.New("no active VetroffProxy client")
	}
	return clientprobe.Probe(s.ctx, s.client.DialContext)
}

// Inspect uses the same running client and cancellation token as ProbeLatency.
func (s *Session) Inspect(kind string) (string, error) {
	if !s.Running() || s.client == nil {
		return "", errors.New("no active VetroffProxy client")
	}
	return clientprobe.Inspect(s.ctx, s.client.DialContext, kind)
}
