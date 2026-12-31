package androidsdk

import (
	"context"
	"errors"
	"net"
	"strconv"
	"time"

	"github.com/SawaMEN/VetroffProxy/internal/clientprobe"
	"golang.org/x/net/proxy"
)

// InspectSocks uses the live exit core on loopback. SOCKS resolves the destination.
func InspectSocks(port int64, user, password, kind string) (string, error) {
	if port < 1 || port > 65535 || user == "" || password == "" {
		return "", errors.New("invalid local proxy")
	}
	d, err := proxy.SOCKS5("tcp", net.JoinHostPort("127.0.0.1", strconv.FormatInt(port, 10)),
		&proxy.Auth{User: user, Password: password}, &net.Dialer{Timeout: 2 * time.Second})
	dialer, ok := d.(proxy.ContextDialer)
	if err != nil || !ok {
		return "", errors.New("local proxy unavailable")
	}
	return clientprobe.Inspect(context.Background(), dialer.DialContext, kind)
}
