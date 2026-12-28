package dev.overcuriousity.libreboox.companion;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The DNS servers and search domains of the underlying (non-VPN) network the filter forwards to. Fed by a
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
        List<String> domains = List.of();
    }

    /** Six is the resolver's own limit for search domains. */
    private static final int MAX_DOMAINS = 6;
    private static final Pattern DOMAIN = Pattern.compile("[A-Za-z0-9_]([A-Za-z0-9_-]*[A-Za-z0-9_])?(\\.[A-Za-z0-9_]([A-Za-z0-9_-]*[A-Za-z0-9_])?)*");

    private final Map<Object, Link> links = new LinkedHashMap<>(); // insertion order = order of appearance

    synchronized void capabilities(Object network, boolean vpn, boolean validated) {
        Link l = link(network);
        l.vpn = vpn;
        l.validated = validated;
    }

    /** {@code domains}: LinkProperties.getDomains(), the search domains in one string, or null. */
    synchronized void linkProperties(Object network, List<InetAddress> servers, String domains) {
        Link l = link(network);
        l.servers = List.copyOf(servers);
        l.domains = splitDomains(domains);
        notifyAll();
    }

    synchronized void lost(Object network) {
        links.remove(network);
    }

    /** The servers to ask, in order; empty when no usable network is known. */
    synchronized List<InetAddress> servers() {
        Object best = network();
        return best == null ? List.of() : new ArrayList<>(links.get(best).servers);
    }

    /** The network to ask, or null when no usable one is known. */
    synchronized Object network() {
        Object best = null;
        Link bestLink = null;
        for (Map.Entry<Object, Link> e : links.entrySet()) {
            Link l = e.getValue();
            if (l.vpn || l.servers.isEmpty()) continue;
            if (bestLink == null || l.validated || !bestLink.validated) {
                best = e.getKey();
                bestLink = l;
            }
        }
        return best;
    }

    /** The search domains of {@link #network()}, in order; null when no usable network is known. */
    synchronized List<String> domains() {
        Object best = network();
        return best == null ? null : links.get(best).domains;
    }

    /** Waits until a usable network is known, at most timeoutMs. */
    synchronized void await(long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() / 1_000_000 + timeoutMs;
        while (network() == null) {
            long left = deadline - System.nanoTime() / 1_000_000;
            if (left <= 0) return;
            wait(left);
        }
    }

    /** The domains in a DHCP or router string (blanks or commas between them); what is no domain name is left out. */
    static List<String> splitDomains(String domains) {
        if (domains == null) return List.of();
        Set<String> out = new LinkedHashSet<>();
        for (String d : domains.trim().split("[\\s,]+")) {
            while (d.endsWith(".")) d = d.substring(0, d.length() - 1);
            if (d.length() <= 253 && DOMAIN.matcher(d).matches() && out.size() < MAX_DOMAINS) out.add(d);
        }
        return List.copyOf(out);
    }

    private Link link(Object network) {
        return links.computeIfAbsent(network, k -> new Link());
    }
}
