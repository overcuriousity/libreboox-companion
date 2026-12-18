package dev.overcuriousity.libreboox.companion;

import java.util.Arrays;

/** Reads UDP datagrams out of raw IPv4/IPv6 packets and builds the reply packets for them. */
final class IpPacket {
    private static final int UDP = 17;
    private static final int TTL = 64;

    /** A UDP datagram; src/dst are raw address bytes (4 or 16), payload lies at buf[payloadOffset, +payloadLength). */
    record Udp(int version, byte[] src, byte[] dst, int srcPort, int dstPort, int payloadOffset, int payloadLength) {}

    private IpPacket() {}

    /** The UDP datagram in buf[0, len), or null for anything else (other protocol, fragment, extension headers, bad lengths). Never throws. */
    static Udp parseUdp(byte[] buf, int len) {
        try {
            if (buf == null || len < 1 || len > buf.length) return null;
            int version = (buf[0] & 0xff) >> 4;
            int ipLen;
            int hdr;
            int addr;
            if (version == 4) {
                if (len < 20) return null;
                hdr = (buf[0] & 0x0f) * 4;
                if (hdr < 20 || hdr + 8 > len) return null;
                if ((buf[9] & 0xff) != UDP) return null;
                if ((u16(buf, 6) & 0x3fff) != 0) return null; // MF flag or fragment offset
                ipLen = u16(buf, 2);
                if (ipLen < hdr + 8 || ipLen > len) return null;
                addr = 4;
            } else if (version == 6) {
                if (len < 48) return null;
                hdr = 40;
                if ((buf[6] & 0xff) != UDP) return null; // extension headers are not followed
                ipLen = 40 + u16(buf, 4);
                if (ipLen < 48 || ipLen > len) return null;
                addr = 16;
            } else {
                return null;
            }
            int udpLen = u16(buf, hdr + 4);
            if (udpLen < 8 || hdr + udpLen > ipLen) return null;
            int srcOff = version == 4 ? 12 : 8;
            return new Udp(version,
                    Arrays.copyOfRange(buf, srcOff, srcOff + addr),
                    Arrays.copyOfRange(buf, srcOff + addr, srcOff + 2 * addr),
                    u16(buf, hdr), u16(buf, hdr + 2), hdr + 8, udpLen - 8);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Writes the reply to {@code request} (from its destination to its source) into out and returns its length. */
    static int reply(Udp request, byte[] payload, byte[] out) {
        boolean v4 = request.version() == 4;
        int hdr = v4 ? 20 : 40;
        int udpLen = 8 + payload.length;
        int total = hdr + udpLen;
        if (total > 65535 || (!v4 && udpLen > 65535) || total > out.length) {
            throw new IllegalArgumentException("reply of " + total + " bytes does not fit");
        }
        Arrays.fill(out, 0, hdr + 8, (byte) 0);
        byte[] from = request.dst();
        byte[] to = request.src();
        if (v4) {
            out[0] = 0x45;
            put16(out, 2, total);
            out[8] = TTL;
            out[9] = UDP;
            System.arraycopy(from, 0, out, 12, 4);
            System.arraycopy(to, 0, out, 16, 4);
            put16(out, 10, ~sum(out, 0, 20, 0) & 0xffff);
        } else {
            out[0] = 0x60;
            put16(out, 4, udpLen);
            out[6] = UDP;
            out[7] = TTL;
            System.arraycopy(from, 0, out, 8, 16);
            System.arraycopy(to, 0, out, 24, 16);
        }
        put16(out, hdr, request.dstPort());
        put16(out, hdr + 2, request.srcPort());
        put16(out, hdr + 4, udpLen);
        System.arraycopy(payload, 0, out, hdr + 8, payload.length);
        // pseudo-header: addresses + protocol + UDP length
        long acc = sum(from, 0, from.length, 0);
        acc = sum(to, 0, to.length, acc);
        acc += UDP + udpLen;
        int ck = ~sum(out, hdr, udpLen, acc) & 0xffff;
        put16(out, hdr + 6, ck == 0 ? 0xffff : ck);
        return total;
    }

    /** Folded 16-bit one's-complement sum of b[off, off+len) added to {@code acc}. */
    private static int sum(byte[] b, int off, int len, long acc) {
        for (int i = 0; i < len; i += 2) {
            int hi = b[off + i] & 0xff;
            int lo = i + 1 < len ? b[off + i + 1] & 0xff : 0;
            acc += (hi << 8) | lo;
        }
        while ((acc >> 16) != 0) acc = (acc & 0xffff) + (acc >> 16);
        return (int) acc;
    }

    private static int u16(byte[] b, int o) {
        return ((b[o] & 0xff) << 8) | (b[o + 1] & 0xff);
    }

    private static void put16(byte[] b, int o, int v) {
        b[o] = (byte) (v >> 8);
        b[o + 1] = (byte) v;
    }
}
