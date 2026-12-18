package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import org.junit.Test;

public class UpstreamDnsTest {
    private static InetAddress addr(int d) {
        try { return InetAddress.getByAddress(new byte[] {(byte) 192, (byte) 168, 1, (byte) d}); }
        catch (IOException e) { throw new AssertionError(e); }
    }

    @Test public void followsNetworkChange() {
        UpstreamDns u = new UpstreamDns();
        assertTrue(u.servers().isEmpty());
        u.capabilities("wifi1", false, true);
        u.linkProperties("wifi1", List.of(addr(1)));
        assertEquals(List.of(addr(1)), u.servers());
        // DNS servers change on the same network (DHCP renew)
        u.linkProperties("wifi1", List.of(addr(2), addr(3)));
        assertEquals(List.of(addr(2), addr(3)), u.servers());
        // Wi-Fi switch: the new network comes up before the old one is lost
        u.capabilities("wifi2", false, true);
        u.linkProperties("wifi2", List.of(addr(9)));
        assertEquals(List.of(addr(9)), u.servers());
        u.lost("wifi1");
        assertEquals(List.of(addr(9)), u.servers());
        u.lost("wifi2");
        assertTrue(u.servers().isEmpty());
    }

    @Test public void prefersValidatedNetwork() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)));
        u.capabilities("captive", false, false);
        u.linkProperties("captive", List.of(addr(2)));
        assertEquals(List.of(addr(1)), u.servers());
        u.lost("wifi");
        assertEquals(List.of(addr(2)), u.servers());
    }

    @Test public void skipsNetworkWithoutDnsServers() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)));
        u.capabilities("other", false, true);
        u.linkProperties("other", List.of());
        assertEquals(List.of(addr(1)), u.servers());
    }

    @Test public void ignoresVpnNetworks() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("vpn", true, true);
        u.linkProperties("vpn", List.of(addr(7)));
        assertTrue(u.servers().isEmpty());
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)));
        u.capabilities("vpn2", true, true);
        u.linkProperties("vpn2", List.of(addr(8)));
        assertEquals(List.of(addr(1)), u.servers());
    }
}
