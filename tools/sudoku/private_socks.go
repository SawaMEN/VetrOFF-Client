package app

import (
	"bytes"
	"crypto/subtle"
	"io"
	"net"
	"os"
	"time"
)

func authenticateVetroffSOCKS(conn net.Conn, methods []byte) bool {
	_ = conn.SetDeadline(time.Now().Add(5 * time.Second))
	defer conn.SetDeadline(time.Time{})

	password := []byte(os.Getenv("VETROFF_SOCKS_PASSWORD"))
	if len(password) == 0 || !bytes.Contains(methods, []byte{2}) {
		_, _ = conn.Write([]byte{5, 255})
		return false
	}
	if _, err := conn.Write([]byte{5, 2}); err != nil {
		return false
	}
	header := make([]byte, 2)
	if _, err := io.ReadFull(conn, header); err != nil || header[0] != 1 {
		return false
	}
	user := make([]byte, int(header[1]))
	if _, err := io.ReadFull(conn, user); err != nil {
		return false
	}
	if _, err := io.ReadFull(conn, header[:1]); err != nil {
		return false
	}
	actual := make([]byte, int(header[0]))
	if _, err := io.ReadFull(conn, actual); err != nil {
		return false
	}
	if !bytes.Equal(user, []byte("vetroff")) || subtle.ConstantTimeCompare(actual, password) != 1 {
		_, _ = conn.Write([]byte{1, 1})
		return false
	}
	_, err := conn.Write([]byte{1, 0})
	return err == nil
}
