package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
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
        u.linkProperties("wifi1", List.of(addr(1)), null);
        assertEquals(List.of(addr(1)), u.servers());
        // DNS servers change on the same network (DHCP renew)
        u.linkProperties("wifi1", List.of(addr(2), addr(3)), null);
        assertEquals(List.of(addr(2), addr(3)), u.servers());
        // Wi-Fi switch: the new network comes up before the old one is lost
        u.capabilities("wifi2", false, true);
        u.linkProperties("wifi2", List.of(addr(9)), null);
        assertEquals(List.of(addr(9)), u.servers());
        u.lost("wifi1");
        assertEquals(List.of(addr(9)), u.servers());
        u.lost("wifi2");
        assertTrue(u.servers().isEmpty());
    }

    @Test public void prefersValidatedNetwork() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)), null);
        u.capabilities("captive", false, false);
        u.linkProperties("captive", List.of(addr(2)), null);
        assertEquals(List.of(addr(1)), u.servers());
        u.lost("wifi");
        assertEquals(List.of(addr(2)), u.servers());
    }

    @Test public void skipsNetworkWithoutDnsServers() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)), null);
        u.capabilities("other", false, true);
        u.linkProperties("other", List.of(), null);
        assertEquals(List.of(addr(1)), u.servers());
    }

    @Test public void ignoresVpnNetworks() {
        UpstreamDns u = new UpstreamDns();
        u.capabilities("vpn", true, true);
        u.linkProperties("vpn", List.of(addr(7)), null);
        assertTrue(u.servers().isEmpty());
        u.capabilities("wifi", false, true);
        u.linkProperties("wifi", List.of(addr(1)), null);
        u.capabilities("vpn2", true, true);
        u.linkProperties("vpn2", List.of(addr(8)), null);
        assertEquals(List.of(addr(1)), u.servers());
    }

    @Test public void searchDomainsFollowTheNetwork() {
        UpstreamDns u = new UpstreamDns();
        assertNull(u.domains());
        assertNull(u.network());
        u.capabilities("home", false, true);
        u.linkProperties("home", List.of(addr(1)), "home.lan");
        assertEquals("home", u.network());
        assertEquals(List.of("home.lan"), u.domains());
        u.capabilities("office", false, true);
        u.linkProperties("office", List.of(addr(9)), null);
        assertEquals("office", u.network());
        assertEquals(List.of(), u.domains());
        u.lost("office");
        assertEquals(List.of("home.lan"), u.domains());
        u.lost("home");
        assertNull(u.domains());
    }

    @Test public void splitsSearchDomains() {
        assertEquals(List.of(), UpstreamDns.splitDomains(null));
        assertEquals(List.of(), UpstreamDns.splitDomains("  "));
        assertEquals(List.of("home.lan", "fritz.box"), UpstreamDns.splitDomains(" home.lan.  fritz.box,home.lan "));
        assertEquals(List.of("lan"), UpstreamDns.splitDomains("bad..name -x lan b\u00fcro"));
        assertEquals(6, UpstreamDns.splitDomains("a b c d e f g h").size());
    }

    @Test(timeout = 5000) public void awaitReturnsOnceANetworkIsKnown() throws Exception {
        UpstreamDns u = new UpstreamDns();
        u.await(20); // none: returns after the wait
        Thread t = new Thread(() -> {
            u.capabilities("wifi", false, true);
            u.linkProperties("wifi", List.of(addr(1)), "lan");
        });
        t.start();
        u.await(60_000);
        assertEquals(List.of("lan"), u.domains());
        t.join();
    }
}
