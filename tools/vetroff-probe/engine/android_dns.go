package engine

import (
	"context"
	"encoding/binary"
	"io"
	"net"
	"net/netip"
	"time"

	"golang.org/x/net/dns/dnsmessage"
)

// In TCP-only sessions Android still sends UDP queries to VpnService's DNS servers.
// Accept only those two destinations. No host resolver or direct network fallback.
func (p DNSPolicy) androidResolver(dst netip.AddrPort) bool {
	return dst.Port() == 53 && (dst.Addr() == p.v4 || dst.Addr() == p.v6)
}

func relayAndroidDNS(ctx context.Context, local net.Conn, client Backend, dst netip.AddrPort, traffic flowTraffic) {
	defer local.Close()
	stop := context.AfterFunc(ctx, func() { local.Close() })
	defer stop()
	// Keep the connected endpoint briefly for clients reusing a source port.
	buf := make([]byte, 4097)
	for ctx.Err() == nil {
		local.SetReadDeadline(time.Now().Add(time.Second))
		n, err := local.Read(buf)
		if err != nil || n == len(buf) {
			return
		}
		traffic.add(n, true)
		reply := androidDNSReply(ctx, client, dst, buf[:n])
		if len(reply) == 0 || ctx.Err() != nil {
			return
		}
		n, err = local.Write(reply)
		traffic.add(n, false)
		if err != nil {
			return
		}
	}
}

func androidDNSReply(parent context.Context, client Backend, dst netip.AddrPort, packet []byte) []byte {
	var query dnsmessage.Message
	if query.Unpack(packet) != nil || query.Response || query.OpCode != 0 || query.Truncated ||
		len(query.Questions) != 1 || query.Questions[0].Class != dnsmessage.ClassINET ||
		len(query.Answers) != 0 || len(query.Authorities) != 0 || len(query.Additionals) > 1 {
		return nil
	}
	limit := 512
	if len(query.Additionals) == 1 {
		opt := query.Additionals[0].Header
		if opt.Type != dnsmessage.TypeOPT {
			return nil
		}
		// Fit the IPv6 minimum MTU even if the resolver advertises a larger payload.
		limit = min(1232, max(512, int(opt.Class)))
	}
	short := func(code dnsmessage.RCode, tc bool) []byte {
		response := dnsmessage.Message{Header: dnsmessage.Header{ID: query.ID, Response: true,
			RecursionDesired: query.RecursionDesired, RecursionAvailable: true, Truncated: tc, RCode: code},
			Questions: query.Questions}
		out, _ := response.Pack()
		return out
	}
	failure := func() []byte { return short(dnsmessage.RCodeServerFailure, false) }
	ctx, cancel := context.WithTimeout(parent, 4*time.Second)
	defer cancel()
	remote, err := client.DialContext(ctx, "tcp", dst.String())
	if err != nil {
		return failure()
	}
	defer remote.Close()
	stop := context.AfterFunc(ctx, func() { remote.Close() })
	defer stop()
	frame := binary.BigEndian.AppendUint16(nil, uint16(len(packet)))
	frame = append(frame, packet...)
	if n, err := remote.Write(frame); err != nil || n != len(frame) {
		return failure()
	}
	var length [2]byte
	if _, err := io.ReadFull(remote, length[:]); err != nil {
		return failure()
	}
	reply := make([]byte, binary.BigEndian.Uint16(length[:]))
	if _, err := io.ReadFull(remote, reply); err != nil {
		return failure()
	}
	var parser dnsmessage.Parser
	h, err := parser.Start(reply)
	if err != nil || !h.Response || h.OpCode != 0 || h.ID != query.ID || binary.BigEndian.Uint16(reply[4:]) != 1 {
		return failure()
	}
	q, err := parser.Question()
	if err != nil || q != query.Questions[0] {
		return failure()
	}
	if len(reply) > limit {
		return short(dnsmessage.RCodeSuccess, true)
	}
	return reply
}
