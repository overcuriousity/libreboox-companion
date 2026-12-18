package dev.overcuriousity.libreboox.companion;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The DNS servers of the underlying (non-VPN) network the filter forwards to. Fed by a
 * ConnectivityManager callback in {@link DnsFilterService}; network keys are opaque here.
 * Choice: a validated network wins over an unvalidated one; among equals the one that appeared
 * last (a Wi-Fi switch brings the new network up before the old one is lost). VPN networks and
 * networks without DNS servers are never used.
 */
final class UpstreamDns {
    private static final class Link {
        boolean vpn;
        boolean validated;
        List<InetAddress> servers = List.of();
    }

    private final Map<Object, Link> links = new LinkedHashMap<>(); // insertion order = order of appearance

    synchronized void capabilities(Object network, boolean vpn, boolean validated) {
        Link l = link(network);
        l.vpn = vpn;
        l.validated = validated;
    }

    synchronized void linkProperties(Object network, List<InetAddress> servers) {
        link(network).servers = List.copyOf(servers);
    }

    synchronized void lost(Object network) {
        links.remove(network);
    }

    /** The servers to ask, in order; empty when no usable network is known. */
    synchronized List<InetAddress> servers() {
        Link best = null;
        for (Link l : links.values()) {
            if (l.vpn || l.servers.isEmpty()) continue;
            if (best == null || l.validated || !best.validated) best = l;
        }
        return best == null ? List.of() : new ArrayList<>(best.servers);
    }

    private Link link(Object network) {
        return links.computeIfAbsent(network, k -> new Link());
    }
}
