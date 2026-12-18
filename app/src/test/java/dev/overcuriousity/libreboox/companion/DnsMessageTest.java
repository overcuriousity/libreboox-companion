package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.junit.Test;

public class DnsMessageTest {
    private static byte[] query(int id, int flags, String name, int type) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(id >> 8); o.write(id);
        o.write(flags >> 8); o.write(flags);
        o.write(0); o.write(1);
        for (int i = 0; i < 6; i++) o.write(0);
        for (String label : name.split("\\.")) {
            byte[] b = label.getBytes(StandardCharsets.US_ASCII);
            o.write(b.length);
            o.write(b, 0, b.length);
        }
        o.write(0);
        o.write(type >> 8); o.write(type);
        o.write(0); o.write(1);
        return o.toByteArray();
    }

    private static int u16(byte[] b, int i) {
        return ((b[i] & 0xff) << 8) | (b[i + 1] & 0xff);
    }

    @Test
    public void parsesAQuery() {
        byte[] q = query(0xBEEF, 0x0100, "Index1.BOOX.com", 1);
        DnsMessage.Query parsed = DnsMessage.parse(q, 0, q.length);
        assertNotNull(parsed);
        assertEquals(0xBEEF, parsed.id());
        assertEquals("index1.boox.com", parsed.name());
        assertEquals(1, parsed.type());
        assertArrayEquals(q, parsed.raw());
    }

    @Test
    public void parsesWithOffset() {
        byte[] q = query(7, 0x0100, "a.example.com", 28);
        byte[] padded = new byte[q.length + 5];
        System.arraycopy(q, 0, padded, 3, q.length);
        DnsMessage.Query parsed = DnsMessage.parse(padded, 3, q.length);
        assertNotNull(parsed);
        assertEquals("a.example.com", parsed.name());
        assertArrayEquals(q, parsed.raw());
    }

    @Test
    public void blockedA() {
        byte[] q = query(0x1234, 0x0100, "ads.example.com", 1);
        byte[] a = DnsMessage.blocked(DnsMessage.parse(q, 0, q.length));
        assertEquals(0x1234, u16(a, 0));
        assertEquals(1, a[2] >> 7 & 1);       // QR
        assertEquals(1, a[2] & 1);            // RD copied
        assertEquals(1, a[3] >> 7 & 1);       // RA
        assertEquals(0, a[3] & 0x0f);         // RCODE
        assertEquals(1, u16(a, 4));           // QDCOUNT
        assertEquals(1, u16(a, 6));           // ANCOUNT
        int qEnd = q.length;
        assertArrayEquals(Arrays.copyOfRange(q, 12, qEnd), Arrays.copyOfRange(a, 12, qEnd));
        assertEquals(0xC00C, u16(a, qEnd));
        assertEquals(1, u16(a, qEnd + 2));
        assertEquals(1, u16(a, qEnd + 4));
        assertEquals(0, u16(a, qEnd + 6));
        assertEquals(DnsMessage.TTL, u16(a, qEnd + 8));
        assertEquals(4, u16(a, qEnd + 10));
        assertArrayEquals(new byte[4], Arrays.copyOfRange(a, qEnd + 12, qEnd + 16));
        assertEquals(qEnd + 16, a.length);
    }

    @Test
    public void blockedAaaa() {
        byte[] q = query(1, 0x0100, "ads.example.com", 28);
        byte[] a = DnsMessage.blocked(DnsMessage.parse(q, 0, q.length));
        assertEquals(1, u16(a, 6));
        assertEquals(28, u16(a, q.length + 2));
        assertEquals(16, u16(a, q.length + 10));
        assertArrayEquals(new byte[16], Arrays.copyOfRange(a, q.length + 12, q.length + 28));
        assertEquals(q.length + 28, a.length);
    }

    @Test
    public void blockedOtherTypeIsEmptyNoerror() {
        byte[] q = query(1, 0x0100, "ads.example.com", 16);
        byte[] a = DnsMessage.blocked(DnsMessage.parse(q, 0, q.length));
        assertEquals(0, u16(a, 6));
        assertEquals(0, a[3] & 0x0f);
        assertEquals(1, a[2] >> 7 & 1);
        assertEquals(q.length, a.length);
    }

    @Test
    public void rdIsCopiedWhenClear() {
        byte[] q = query(1, 0x0000, "ads.example.com", 1);
        byte[] a = DnsMessage.blocked(DnsMessage.parse(q, 0, q.length));
        assertEquals(0, a[2] & 1);
    }

    @Test
    public void servfail() {
        byte[] q = query(0x4242, 0x0100, "ads.example.com", 1);
        byte[] a = DnsMessage.servfail(DnsMessage.parse(q, 0, q.length));
        assertEquals(0x4242, u16(a, 0));
        assertEquals(1, a[2] >> 7 & 1);
        assertEquals(2, a[3] & 0x0f);
        assertEquals(0, u16(a, 6));
        assertEquals(q.length, a.length);
    }

    @Test
    public void rejectsCompressionLoop() {
        byte[] q = query(1, 0x0100, "a.example.com", 1);
        q[12] = (byte) 0xC0;
        q[13] = 12;
        assertNull(DnsMessage.parse(q, 0, q.length));
    }

    @Test
    public void rejectsLabelOver63() {
        byte[] q = query(1, 0x0100, "a".repeat(64) + ".com", 1);
        assertNull(DnsMessage.parse(q, 0, q.length));
    }

    @Test
    public void rejectsTruncatedHeader() {
        byte[] q = query(1, 0x0100, "a.example.com", 1);
        assertNull(DnsMessage.parse(q, 0, 11));
        assertNull(DnsMessage.parse(q, 0, 0));
    }

    @Test
    public void rejectsTruncatedQuestion() {
        byte[] q = query(1, 0x0100, "a.example.com", 1);
        for (int len = 12; len < q.length; len++) assertNull("len " + len, DnsMessage.parse(q, 0, len));
    }

    @Test
    public void rejectsNameOver253() {
        String label = "a".repeat(60);
        byte[] q = query(1, 0x0100, label + "." + label + "." + label + "." + label + "." + label, 1);
        assertNull(DnsMessage.parse(q, 0, q.length));
    }

    @Test
    public void rejectsResponse() {
        byte[] q = query(1, 0x8100, "a.example.com", 1);
        assertNull(DnsMessage.parse(q, 0, q.length));
    }

    @Test
    public void rejectsNonStandardOpcodeAndWrongQuestionCount() {
        byte[] q = query(1, 0x2800, "a.example.com", 1);
        assertNull(DnsMessage.parse(q, 0, q.length));
        byte[] two = query(1, 0x0100, "a.example.com", 1);
        two[5] = 2;
        assertNull(DnsMessage.parse(two, 0, two.length));
        byte[] none = query(1, 0x0100, "a.example.com", 1);
        none[5] = 0;
        assertNull(DnsMessage.parse(none, 0, none.length));
    }

    @Test
    public void badArgumentsReturnNull() {
        assertNull(DnsMessage.parse(null, 0, 0));
        assertNull(DnsMessage.parse(new byte[20], 15, 20));
        assertNull(DnsMessage.parse(new byte[20], -1, 20));
    }

    @Test
    public void rejectsNonInClass() {
        byte[] q = query(1, 0x0100, "a.example.com", 1);
        q[q.length - 1] = 3; // CH
        assertNull(DnsMessage.parse(q, 0, q.length));
    }
}
