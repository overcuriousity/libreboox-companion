package dev.overcuriousity.libreboox.companion;

import java.io.IOException;
import java.net.InetAddress;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * Forwards one query to the underlying network; SERVFAIL when no answer comes within {@link #TIMEOUT_MS}.
 * Android's own resolver for that network is asked first, so a name gets the answer it would get
 * without the filter (same server choice, same Private DNS); the network's DNS servers are asked
 * directly only when that resolver cannot be used.
 */
final class DnsForwarder {
    static final int TIMEOUT_MS = 3000;
    private static final int MAX_SERVERS = 3;

    /** One upstream socket: sends to a server, waits for one datagram. */
    interface Exchange extends AutoCloseable {
        void send(byte[] query, InetAddress server) throws IOException;

        /** The next datagram, or null when none arrived within timeoutMs. */
        byte[] receive(int timeoutMs) throws IOException;

        @Override void close();
    }

    interface SocketFactory {
        Exchange open() throws IOException;

        /**
         * One DNS-over-TCP exchange (2-byte length prefix) with server port 53: the full answer, or
         * null when none came within timeoutMs (connect, send and read together).
         */
        default byte[] exchangeTcp(byte[] query, InetAddress server, int timeoutMs) throws IOException {
            return null;
        }
    }

    /** Android's resolver, asked on one given network. */
    interface NetworkResolver {
        /** The answer, or null when none came within timeoutMs; IOException when the resolver cannot be used. */
        byte[] query(Object network, byte[] query, int timeoutMs) throws IOException;
    }

    private final UpstreamDns upstream;
    private final NetworkResolver resolver;
    private final SocketFactory sockets;
    private final LongSupplier clockMs;
    /** Questions the resolver is working on, as "type name". */
    private final Set<String> asking = ConcurrentHashMap.newKeySet();

    DnsForwarder(UpstreamDns upstream, NetworkResolver resolver, SocketFactory sockets) {
        this(upstream, resolver, sockets, () -> System.nanoTime() / 1_000_000);
    }

    DnsForwarder(UpstreamDns upstream, NetworkResolver resolver, SocketFactory sockets, LongSupplier clockMs) {
        this.upstream = upstream;
        this.resolver = resolver;
        this.sockets = sockets;
        this.clockMs = clockMs;
    }

    /** The upstream answer, or SERVFAIL. Never throws for network trouble, never waits longer than TIMEOUT_MS in total. */
    byte[] answer(DnsMessage.Query q) {
        long deadline = clockMs.getAsLong() + TIMEOUT_MS;
        Object network = upstream.network();
        String question = q.type() + " " + q.name();
        // The same question again while the resolver works on it: should Android have sent the
        // resolver's own lookup back into the tunnel, asking the servers directly ends the circle.
        if (network != null && asking.add(question)) {
            try {
                byte[] r = resolver.query(network, q.raw(), TIMEOUT_MS);
                if (r == null) return DnsMessage.servfail(q); // time is up
                if (r.length >= 12) {
                    r[0] = (byte) (q.id() >> 8); // the resolver may use an ID of its own
                    r[1] = (byte) q.id();
                    if (answers(q, r)) return r;
                }
            } catch (IOException e) {
                // resolver not usable: ask the servers directly
            } finally {
                asking.remove(question);
            }
        }
        return askServers(q, deadline);
    }

    private byte[] askServers(DnsMessage.Query q, long deadline) {
        List<InetAddress> servers = upstream.servers();
        if (servers.size() > MAX_SERVERS) servers = servers.subList(0, MAX_SERVERS);
        for (int i = 0; i < servers.size(); i++) {
            long remaining = deadline - clockMs.getAsLong();
            if (remaining <= 0) break;
            long sliceEnd = clockMs.getAsLong() + remaining / (servers.size() - i); // the last server gets all that is left
            try (Exchange x = sockets.open()) {
                x.send(q.raw(), servers.get(i));
                while (true) {
                    long wait = sliceEnd - clockMs.getAsLong();
                    if (wait <= 0) break;
                    byte[] r = x.receive((int) wait);
                    if (r == null) break;
                    if (answers(q, r)) return truncated(r) ? overTcp(q, servers.get(i), r, deadline) : r;
                }
            } catch (IOException e) {
                // unreachable or socket failure: try the next server
            }
        }
        return DnsMessage.servfail(q);
    }

    /**
     * The truncated UDP answer retried over TCP with the same server, within what is left of the
     * total deadline. If TCP fails, the truncated answer is passed on: it is the server's genuine
     * reply and the client may use what it holds; SERVFAIL would only make it repeat the same query.
     */
    private byte[] overTcp(DnsMessage.Query q, InetAddress server, byte[] truncated, long deadline) {
        long left = deadline - clockMs.getAsLong();
        if (left <= 0) return truncated;
        try {
            byte[] full = sockets.exchangeTcp(q.raw(), server, (int) left);
            if (full != null && answers(q, full)) return full;
        } catch (IOException e) {
            // TCP refused or broken: keep the UDP answer
        }
        return truncated;
    }

    private static boolean truncated(byte[] r) {
        return (r[2] & 0x02) != 0;
    }

    /** A response (QR set) with the query's ID. */
    private static boolean answers(DnsMessage.Query q, byte[] r) {
        return r.length >= 12 && (r[2] & 0x80) != 0 && (((r[0] & 0xff) << 8) | (r[1] & 0xff)) == q.id();
    }
}
