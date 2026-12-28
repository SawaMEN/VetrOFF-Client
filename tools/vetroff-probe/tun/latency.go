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
