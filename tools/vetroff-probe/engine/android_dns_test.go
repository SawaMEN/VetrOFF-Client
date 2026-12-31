package engine

import (
	"context"
	"encoding/binary"
	"errors"
	"io"
	"net"
	"net/netip"
	"testing"
	"time"

	"golang.org/x/net/dns/dnsmessage"
)

type testTUN struct {
	input, output chan []byte
}

func (d testTUN) ReadPacket(ctx context.Context) ([]byte, error) {
	select {
	case packet := <-d.input:
		return packet, nil
	case <-ctx.Done():
		return nil, ctx.Err()
	}
}
func (d testTUN) WritePacket(ctx context.Context, b []byte) error {
	select {
	case d.output <- append([]byte(nil), b...):
		return nil
	case <-ctx.Done():
		return ctx.Err()
	}
}

type dnsBackend struct {
	dialed chan string
	answer func([]byte) []byte
}

func (b dnsBackend) Close() error { return nil }
func (b dnsBackend) OpenDatagrams(context.Context) (DatagramStream, error) {
	b.dialed <- "udp"
	return nil, errors.New("unexpected UDP")
}
func (b dnsBackend) DialContext(_ context.Context, network, address string) (net.Conn, error) {
	b.dialed <- network + " " + address
	app, resolver := net.Pipe()
	go func() {
		defer resolver.Close()
		resolver.SetDeadline(time.Now().Add(2 * time.Second))
		var hdr [2]byte
		if _, err := io.ReadFull(resolver, hdr[:]); err != nil {
			return
		}
		request := make([]byte, binary.BigEndian.Uint16(hdr[:]))
		if _, err := io.ReadFull(resolver, request); err != nil {
			return
		}
		response := b.answer(request)
		binary.BigEndian.PutUint16(hdr[:], uint16(len(response)))
		resolver.Write(hdr[:])
		resolver.Write(response)
	}()
	return app, nil
}

func testDNSQuery(t *testing.T) []byte {
	t.Helper()
	q := dnsmessage.Message{Header: dnsmessage.Header{ID: 99, RecursionDesired: true},
		Questions: []dnsmessage.Question{{Name: dnsmessage.MustNewName("www.ozon.ru."), Type: dnsmessage.TypeA, Class: dnsmessage.ClassINET}}}
	packet, err := q.Pack()
	if err != nil {
		t.Fatal(err)
	}
	return packet
}

func dnsPacket(t *testing.T, dest string, port uint16) []byte {
	query := testDNSQuery(t)
	packet := make([]byte, 28+len(query))
	packet[0], packet[8], packet[9] = 0x45, 64, 17
	binary.BigEndian.PutUint16(packet[2:], uint16(len(packet)))
	copy(packet[12:], netip.MustParseAddr("198.18.0.1").AsSlice())
	copy(packet[16:], netip.MustParseAddr(dest).AsSlice())
	var sum uint32
	for i := 0; i < 20; i += 2 {
		sum += uint32(binary.BigEndian.Uint16(packet[i:]))
	}
	for sum > 65535 {
		sum = sum>>16 + sum&65535
	}
	binary.BigEndian.PutUint16(packet[10:], ^uint16(sum))
	binary.BigEndian.PutUint16(packet[20:], 41320)
	binary.BigEndian.PutUint16(packet[22:], port)
	binary.BigEndian.PutUint16(packet[24:], uint16(len(query)+8))
	copy(packet[28:], query)
	return packet
}

// Real gVisor IP/UDP input and output, with only the remote TCP connection replaced.
func TestAndroidTCPOnlyDNS(t *testing.T) {
	ctx, cancel := context.WithTimeout(context.Background(), 3*time.Second)
	defer cancel()
	dev := testTUN{make(chan []byte, 4), make(chan []byte, 8)}
	dns, err := ParseDNS("9.9.9.9", "2620:fe::fe")
	if err != nil {
		t.Fatal(err)
	}
	backend := dnsBackend{make(chan string, 8), func(q []byte) []byte { q[2] |= 128; return q }}
	done := make(chan error, 1)
	go func() {
		done <- ServePacketsBackend(ctx, dev, 1400, backend, false, dns, func(context.Context) (func() error, error) {
			return func() error { return nil }, nil
		})
	}()
	defer func() {
		cancel()
		if err := <-done; err != nil {
			t.Error(err)
		}
	}()
	dev.input <- dnsPacket(t, "9.9.9.9", 443)
	dev.input <- dnsPacket(t, "1.1.1.1", 53)
	dev.input <- dnsPacket(t, "9.9.9.9", 53)
	for {
		select {
		case <-ctx.Done():
			t.Fatal("no DNS reply from TCP-only TUN")
		case packet := <-dev.output:
			if len(packet) < 28 || packet[9] != 17 {
				continue
			}
			if binary.BigEndian.Uint16(packet[20:]) != 53 || binary.BigEndian.Uint16(packet[22:]) != 41320 ||
				binary.BigEndian.Uint16(packet[28:]) != 99 || packet[30]&128 == 0 || packet[31]&15 != 0 {
				t.Fatal("bad DNS reply")
			}
			if len(backend.dialed) != 1 || <-backend.dialed != "tcp 9.9.9.9:53" {
				t.Fatal("unexpected egress")
			}
			return
		}
	}
}

func TestAndroidDNSValidation(t *testing.T) {
	dns, err := ParseDNS("9.9.9.9", "2620:fe::fe")
	if err != nil {
		t.Fatal(err)
	}
	dst := netip.MustParseAddrPort("[2620:fe::fe]:53")
	if !dns.androidResolver(dst) || dns.androidResolver(netip.MustParseAddrPort("[2620:fe::fe]:443")) ||
		dns.androidResolver(netip.MustParseAddrPort("1.1.1.1:53")) {
		t.Fatal("incorrect DNS destination")
	}
	request := testDNSQuery(t)
	for _, test := range []struct {
		name            string
		modify          func([]byte) []byte
		fail, truncated bool
	}{
		{"ok", func(q []byte) []byte { return q }, false, false},
		{"bad ID", func(q []byte) []byte { q[1]++; return q }, true, false},
		{"bad name", func(q []byte) []byte { q[13] = 'x'; return q }, true, false},
		{"bad frame", func(q []byte) []byte { return q[:4] }, true, false},
		{"retry using TCP", func(q []byte) []byte { return append(q, make([]byte, 600)...) }, false, true},
	} {
		t.Run(test.name, func(t *testing.T) {
			b := dnsBackend{make(chan string, 1), func(q []byte) []byte { q[2] |= 128; return test.modify(q) }}
			response := androidDNSReply(context.Background(), b, dst, request)
			var reply dnsmessage.Message
			if reply.Unpack(response) != nil || !reply.Response || reply.ID != 99 || reply.Truncated != test.truncated ||
				(reply.RCode == dnsmessage.RCodeServerFailure) != test.fail || <-b.dialed != "tcp [2620:fe::fe]:53" {
				t.Fatal("unexpected DNS result")
			}
		})
	}
	b := dnsBackend{make(chan string, 1), nil}
	if androidDNSReply(context.Background(), b, dst, []byte{1, 2}) != nil || len(b.dialed) != 0 {
		t.Fatal("invalid query was forwarded")
	}
}
