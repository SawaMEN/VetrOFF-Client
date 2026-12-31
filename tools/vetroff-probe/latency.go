package androidsdk

import (
	"context"
	"errors"

	vetroff "github.com/SawaMEN/VetroffProxy"
	"github.com/SawaMEN/VetroffProxy/internal/clientprobe"
)

// ProbeLatency is for inactive profiles. Never send link details across JNI on error.
func ProbeLatency(link string) (int64, error) {
	c, err := vetroff.NewClientFromLink(link)
	if err != nil {
		return 0, errors.New("invalid or unsupported VetroffProxy profile")
	}
	defer c.Close()
	return clientprobe.Probe(context.Background(), c.DialContext)
}
