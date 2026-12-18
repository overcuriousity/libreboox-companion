package dev.overcuriousity.libreboox.companion;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Locale;

/** Reads one DNS query and builds the answers the filter gives itself (blocked, SERVFAIL). */
final class DnsMessage {
    static final int TYPE_A = 1;
    static final int TYPE_AAAA = 28;
    static final int TTL = 60;

    private static final int HEADER = 12;

    /** A parsed standard query with exactly one question; {@code raw} is the query's own bytes. */
    record Query(int id, String name, int type, byte[] raw) {}

    private DnsMessage() {}

    /** The query in buf[off, off+len), or null if it is not a standard query with one plain question. Never throws. */
    static Query parse(byte[] buf, int off, int len) {
        try {
            if (buf == null || off < 0 || len < HEADER + 5 || off > buf.length - len) return null;
            int flags = u16(buf, off + 2);
            if ((flags & 0x8000) != 0 || ((flags >> 11) & 0x0f) != 0) return null;
            if (u16(buf, off + 4) != 1) return null;
            int end = off + len;
            int p = off + HEADER;
            StringBuilder name = new StringBuilder();
            while (true) {
                if (p >= end) return null;
                int l = buf[p++] & 0xff;
                if (l == 0) break;
                if (l > 63) return null; // also rejects compression pointers (0xC0..)
                if (p + l > end) return null;
                if (name.length() > 0) name.append('.');
                name.append(new String(buf, p, l, StandardCharsets.ISO_8859_1));
                if (name.length() > 253) return null;
                p += l;
            }
            if (name.length() == 0 || p + 4 > end) return null;
            if (u16(buf, p + 2) != 1) return null; // class IN only
            int type = u16(buf, p);
            return new Query(u16(buf, off), name.toString().toLowerCase(Locale.ROOT), type, Arrays.copyOfRange(buf, off, end));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The blocked answer: A is 0.0.0.0, AAAA is ::, any other type an empty NOERROR. */
    static byte[] blocked(Query q) {
        int qLen = questionEnd(q.raw());
        int rdata = q.type() == TYPE_A ? 4 : q.type() == TYPE_AAAA ? 16 : 0;
        byte[] out = new byte[qLen + (rdata == 0 ? 0 : 12 + rdata)];
        header(q, out, 0, qLen);
        if (rdata != 0) {
            out[7] = 1;
            int p = qLen;
            out[p++] = (byte) 0xC0; // pointer to the question name
            out[p++] = 0x0C;
            out[p++] = 0; out[p++] = (byte) q.type();
            out[p++] = 0; out[p++] = 1; // class IN
            out[p++] = 0; out[p++] = 0; out[p++] = 0; out[p++] = TTL;
            out[p++] = 0; out[p] = (byte) rdata;
        }
        return out;
    }

    /** A SERVFAIL answer echoing the question. */
    static byte[] servfail(Query q) {
        int qLen = questionEnd(q.raw());
        byte[] out = new byte[qLen];
        header(q, out, 2, qLen);
        return out;
    }

    private static void header(Query q, byte[] out, int rcode, int qLen) {
        System.arraycopy(q.raw(), 0, out, 0, qLen);
        int rd = q.raw()[2] & 1;
        out[2] = (byte) (0x80 | rd);
        out[3] = (byte) (0x80 | rcode);
        out[4] = 0; out[5] = 1;
        out[6] = 0; out[7] = 0;
        out[8] = 0; out[9] = 0;
        out[10] = 0; out[11] = 0;
    }

    /** Length of header plus the single question; the query was validated by parse. */
    private static int questionEnd(byte[] raw) {
        int p = HEADER;
        while (raw[p] != 0) p += (raw[p] & 0xff) + 1;
        return p + 1 + 4;
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }
}
