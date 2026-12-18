package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class DnsFilterServiceTest {
    private static DnsMessage.Query query(String name) {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        b.writeBytes(new byte[] {0, 1, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String label : name.split("\\.")) { b.write(label.length()); b.writeBytes(label.getBytes()); }
        b.writeBytes(new byte[] {0, 0, 1, 0, 1});
        byte[] q = b.toByteArray();
        return DnsMessage.parse(q, 0, q.length);
    }

    private static FilterList list(String... hosts) throws Exception {
        return FilterList.fromJson(new JSONObject().put("listed", new JSONArray(hosts)).put("custom", new JSONArray()));
    }

    @Test public void serverHostFromProfile() throws Exception {
        assertEquals("books.example.net", DnsFilterService.serverHost(new JSONObject().put("serverURL", "https://Books.Example.net:8443/x")));
        assertNull(DnsFilterService.serverHost(null));
        assertNull(DnsFilterService.serverHost(new JSONObject()));
        assertNull(DnsFilterService.serverHost(new JSONObject().put("serverURL", "::not a url")));
    }

    @Test public void blocksListedNames() throws Exception {
        FilterList l = list("boox.com");
        assertArrayEquals(DnsMessage.blocked(query("index1.boox.com")), DnsFilterService.localAnswer(query("index1.boox.com"), l, null));
        assertNull(DnsFilterService.localAnswer(query("example.org"), l, null));
    }

    @Test public void neverBlocksServerHostOrItsSubdomains() throws Exception {
        FilterList l = list("example.net");
        String host = "books.example.net";
        assertNull(DnsFilterService.localAnswer(query("books.example.net"), l, host));
        assertNull(DnsFilterService.localAnswer(query("cdn.books.example.net"), l, host));
        // only names equal to or under the server host are exempt
        assertTrue(DnsFilterService.localAnswer(query("example.net"), l, host) != null);
        assertTrue(DnsFilterService.localAnswer(query("xbooks.example.net"), l, host) != null);
        assertTrue(DnsFilterService.localAnswer(query("other.example.net"), l, host) != null);
    }

    @Test public void exemptMatchesCaseAndTrailingDot() throws Exception {
        assertTrue(DnsFilterService.exempt("Books.Example.NET.", "books.example.net"));
        assertFalse(DnsFilterService.exempt("example.net", "books.example.net"));
        assertFalse(DnsFilterService.exempt("books.example.net", null));
    }

    @Test public void onlyVirtualDnsAddressPort53IsHandled() {
        byte[] c4 = {10, 111, (byte) 222, 1};
        byte[] d4 = {10, 111, (byte) 222, 2};
        byte[] d6 = new byte[16];
        d6[0] = (byte) 0xfd; d6[1] = 0x6c; d6[2] = 0x62; d6[3] = 0x72; d6[4] = 0x6f; d6[5] = 0x78; d6[15] = 2;
        assertTrue(DnsFilterService.isDnsTarget(new IpPacket.Udp(4, c4, d4, 40000, 53, 28, 10)));
        assertTrue(DnsFilterService.isDnsTarget(new IpPacket.Udp(6, new byte[16], d6, 40000, 53, 48, 10)));
        assertFalse(DnsFilterService.isDnsTarget(new IpPacket.Udp(4, c4, d4, 40000, 5353, 28, 10)));
        assertFalse(DnsFilterService.isDnsTarget(new IpPacket.Udp(4, d4, c4, 40000, 53, 28, 10)));
    }
}
