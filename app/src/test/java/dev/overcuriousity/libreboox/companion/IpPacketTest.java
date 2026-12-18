package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public class IpPacketTest {
    private static final byte[] CLIENT4 = {10, 0, 0, 2};
    private static final byte[] DNS4 = {10, 0, 0, 1};
    private static final byte[] CLIENT6 = {(byte) 0xfd, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
    private static final byte[] DNS6 = {(byte) 0xfd, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1};
    private static final byte[] PAYLOAD = {1, 2, 3, 4, 5};

    private static void put16(byte[] b, int o, int v) { b[o] = (byte) (v >> 8); b[o + 1] = (byte) v; }

    /** IPv4 UDP packet with an optional number of option words (IHL = 5 + optWords). */
    private static byte[] v4(byte[] src, byte[] dst, int sp, int dp, byte[] payload, int optWords, int fragField, int proto) {
        int ihl = 20 + optWords * 4;
        byte[] p = new byte[ihl + 8 + payload.length];
        p[0] = (byte) (0x40 | (5 + optWords));
        put16(p, 2, p.length);
        put16(p, 6, fragField);
        p[8] = 64;
        p[9] = (byte) proto;
        System.arraycopy(src, 0, p, 12, 4);
        System.arraycopy(dst, 0, p, 16, 4);
        put16(p, ihl, sp); put16(p, ihl + 2, dp); put16(p, ihl + 4, 8 + payload.length);
        System.arraycopy(payload, 0, p, ihl + 8, payload.length);
        return p;
    }

    private static byte[] v6(byte[] src, byte[] dst, int sp, int dp, byte[] payload, int next) {
        byte[] p = new byte[40 + 8 + payload.length];
        p[0] = 0x60;
        put16(p, 4, 8 + payload.length);
        p[6] = (byte) next;
        p[7] = 64;
        System.arraycopy(src, 0, p, 8, 16);
        System.arraycopy(dst, 0, p, 24, 16);
        put16(p, 40, sp); put16(p, 42, dp); put16(p, 44, 8 + payload.length);
        System.arraycopy(payload, 0, p, 48, payload.length);
        return p;
    }

    /** Independent one's-complement sum over data[off,off+len) plus extra, folded; 0xffff means valid. */
    private static int onesSum(byte[] data, int off, int len, byte[] pseudo) {
        long sum = 0;
        for (byte[] part : new byte[][] {pseudo, Arrays.copyOfRange(data, off, off + len)}) {
            for (int i = 0; i < part.length; i += 2) {
                int hi = part[i] & 0xff;
                int lo = i + 1 < part.length ? part[i + 1] & 0xff : 0;
                sum += (hi << 8) | lo;
            }
        }
        while ((sum >> 16) != 0) sum = (sum & 0xffff) + (sum >> 16);
        return (int) sum;
    }

    private static byte[] pseudo(byte[] src, byte[] dst, int udpLen) {
        if (src.length == 4) {
            byte[] r = new byte[12];
            System.arraycopy(src, 0, r, 0, 4);
            System.arraycopy(dst, 0, r, 4, 4);
            r[9] = 17;
            put16(r, 10, udpLen);
            return r;
        }
        byte[] r = new byte[40];
        System.arraycopy(src, 0, r, 0, 16);
        System.arraycopy(dst, 0, r, 16, 16);
        r[34] = (byte) (udpLen >> 8); r[35] = (byte) udpLen;
        r[39] = 17;
        return r;
    }

    @Test
    public void parsesIpv4Udp() {
        byte[] p = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0, 17);
        IpPacket.Udp u = IpPacket.parseUdp(p, p.length);
        assertNotNull(u);
        assertEquals(4, u.version());
        assertArrayEquals(CLIENT4, u.src());
        assertArrayEquals(DNS4, u.dst());
        assertEquals(4000, u.srcPort());
        assertEquals(53, u.dstPort());
        assertEquals(28, u.payloadOffset());
        assertEquals(5, u.payloadLength());
    }

    @Test
    public void parsesIpv4WithOptions() {
        byte[] p = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 2, 0x4000, 17); // DF set is fine
        IpPacket.Udp u = IpPacket.parseUdp(p, p.length);
        assertNotNull(u);
        assertEquals(36, u.payloadOffset());
        assertEquals(5, u.payloadLength());
    }

    @Test
    public void parsesIpv6Udp() {
        byte[] p = v6(CLIENT6, DNS6, 5000, 53, PAYLOAD, 17);
        IpPacket.Udp u = IpPacket.parseUdp(p, p.length);
        assertNotNull(u);
        assertEquals(6, u.version());
        assertArrayEquals(CLIENT6, u.src());
        assertArrayEquals(DNS6, u.dst());
        assertEquals(5000, u.srcPort());
        assertEquals(53, u.dstPort());
        assertEquals(48, u.payloadOffset());
        assertEquals(5, u.payloadLength());
    }

    @Test
    public void rejectsTcp() {
        byte[] p = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0, 6);
        assertNull(IpPacket.parseUdp(p, p.length));
        byte[] q = v6(CLIENT6, DNS6, 4000, 53, PAYLOAD, 6);
        assertNull(IpPacket.parseUdp(q, q.length));
    }

    @Test
    public void rejectsFragment() {
        byte[] mf = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0x2000, 17);
        assertNull(IpPacket.parseUdp(mf, mf.length));
        byte[] off = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0x0001, 17);
        assertNull(IpPacket.parseUdp(off, off.length));
    }

    @Test
    public void rejectsIpv6ExtensionHeader() {
        byte[] p = v6(CLIENT6, DNS6, 4000, 53, PAYLOAD, 0); // hop-by-hop
        assertNull(IpPacket.parseUdp(p, p.length));
    }

    @Test
    public void rejectsBadLengths() {
        byte[] p = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0, 17);
        assertNull(IpPacket.parseUdp(p, p.length - 1)); // total length > len
        assertNull(IpPacket.parseUdp(p, 10));
        assertNull(IpPacket.parseUdp(p, 0));
        byte[] badUdp = p.clone();
        put16(badUdp, 24, 200);
        assertNull(IpPacket.parseUdp(badUdp, badUdp.length));
        byte[] badIhl = p.clone();
        badIhl[0] = 0x44;
        assertNull(IpPacket.parseUdp(badIhl, badIhl.length));
        byte[] q = v6(CLIENT6, DNS6, 4000, 53, PAYLOAD, 17);
        assertNull(IpPacket.parseUdp(q, q.length - 1));
        byte[] badVersion = p.clone();
        badVersion[0] = 0x55;
        assertNull(IpPacket.parseUdp(badVersion, badVersion.length));
    }

    @Test
    public void trailingBytesBeyondTotalLengthAreIgnored() {
        byte[] p = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0, 17);
        byte[] big = Arrays.copyOf(p, p.length + 10);
        IpPacket.Udp u = IpPacket.parseUdp(big, big.length);
        assertNotNull(u);
        assertEquals(5, u.payloadLength());
    }

    @Test
    public void replySwapsAndChecksumsIpv4() {
        byte[] req = v4(CLIENT4, DNS4, 4000, 53, new byte[] {9}, 2, 0, 17);
        IpPacket.Udp u = IpPacket.parseUdp(req, req.length);
        byte[] out = new byte[70000];
        int n = IpPacket.reply(u, PAYLOAD, out);
        assertEquals(20 + 8 + 5, n);
        assertEquals(0x45, out[0] & 0xff);
        assertEquals(n, ((out[2] & 0xff) << 8) | (out[3] & 0xff));
        assertEquals(64, out[8] & 0xff);
        assertEquals(17, out[9] & 0xff);
        assertArrayEquals(DNS4, Arrays.copyOfRange(out, 12, 16));
        assertArrayEquals(CLIENT4, Arrays.copyOfRange(out, 16, 20));
        assertEquals(53, ((out[20] & 0xff) << 8) | (out[21] & 0xff));
        assertEquals(4000, ((out[22] & 0xff) << 8) | (out[23] & 0xff));
        assertEquals(13, ((out[24] & 0xff) << 8) | (out[25] & 0xff));
        assertArrayEquals(PAYLOAD, Arrays.copyOfRange(out, 28, 33));
        assertEquals(0xffff, onesSum(out, 0, 20, new byte[0]));
        assertEquals(0xffff, onesSum(out, 20, 13, pseudo(DNS4, CLIENT4, 13)));
        // the produced packet parses back
        IpPacket.Udp back = IpPacket.parseUdp(out, n);
        assertNotNull(back);
        assertEquals(4000, back.dstPort());
    }

    @Test
    public void replyIpv6ChecksumValid() {
        byte[] req = v6(CLIENT6, DNS6, 5000, 53, new byte[] {9}, 17);
        IpPacket.Udp u = IpPacket.parseUdp(req, req.length);
        byte[] out = new byte[70000];
        int n = IpPacket.reply(u, PAYLOAD, out);
        assertEquals(40 + 8 + 5, n);
        assertEquals(0x60, out[0] & 0xf0);
        assertEquals(13, ((out[4] & 0xff) << 8) | (out[5] & 0xff));
        assertEquals(17, out[6] & 0xff);
        assertEquals(64, out[7] & 0xff);
        assertArrayEquals(DNS6, Arrays.copyOfRange(out, 8, 24));
        assertArrayEquals(CLIENT6, Arrays.copyOfRange(out, 24, 40));
        assertEquals(5000, ((out[42] & 0xff) << 8) | (out[43] & 0xff));
        assertEquals(0xffff, onesSum(out, 40, 13, pseudo(DNS6, CLIENT6, 13)));
        assertNotNull(IpPacket.parseUdp(out, n));
    }

    @Test
    public void replyChecksumNeverZeroOnWire() {
        // checksum field 0 would mean "none"; whatever the payload, a computed 0 must be sent as 0xffff
        byte[] req = v4(CLIENT4, DNS4, 4000, 53, new byte[] {9}, 0, 0, 17);
        IpPacket.Udp u = IpPacket.parseUdp(req, req.length);
        byte[] out = new byte[100];
        for (int i = 0; i < 300; i++) {
            int n = IpPacket.reply(u, new byte[] {(byte) (i >> 8), (byte) i, 7}, out);
            int ck = ((out[26] & 0xff) << 8) | (out[27] & 0xff);
            assertEquals(0xffff, onesSum(out, 20, n - 20, pseudo(DNS4, CLIENT4, n - 20)));
            if (ck == 0) throw new AssertionError("zero checksum");
        }
    }

    @Test(expected = IllegalArgumentException.class)
    public void replyRejectsSmallOutput() {
        byte[] req = v4(CLIENT4, DNS4, 4000, 53, PAYLOAD, 0, 0, 17);
        IpPacket.reply(IpPacket.parseUdp(req, req.length), PAYLOAD, new byte[20]);
    }
}
