package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.Test;

public class DnsForwarderTest {
    private static final InetAddress A = addr(192, 168, 1, 1), B = addr(192, 168, 1, 2);

    private static InetAddress addr(int a, int b, int c, int d) {
        try { return InetAddress.getByAddress(new byte[] {(byte) a, (byte) b, (byte) c, (byte) d}); }
        catch (IOException e) { throw new AssertionError(e); }
    }

    private static DnsMessage.Query query(int id) {
        byte[] q = {(byte) (id >> 8), (byte) id, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0,
            7, 'e', 'x', 'a', 'm', 'p', 'l', 'e', 3, 'o', 'r', 'g', 0, 0, 1, 0, 1};
        return DnsMessage.parse(q, 0, q.length);
    }

    private static byte[] answerFor(DnsMessage.Query q, int marker) {
        byte[] r = Arrays.copyOf(q.raw(), q.raw().length + 1);
        r[2] |= (byte) 0x80; // QR
        r[r.length - 1] = (byte) marker;
        return r;
    }

    /** Fake upstream: per server a queue of replies (null = silence for the whole wait). */
    private static final class Fake implements DnsForwarder.SocketFactory {
        long now;
        final Map<InetAddress, Deque<byte[]>> replies = new HashMap<>();
        final List<InetAddress> sentTo = new ArrayList<>();
        final List<Integer> waits = new ArrayList<>();

        void reply(InetAddress server, byte[]... r) { replies.computeIfAbsent(server, k -> new ArrayDeque<>()).addAll(Arrays.asList(r)); }

        @Override public DnsForwarder.Exchange open() {
            return new DnsForwarder.Exchange() {
                InetAddress server;
                @Override public void send(byte[] query, InetAddress to) { server = to; sentTo.add(to); }
                @Override public byte[] receive(int timeoutMs) {
                    waits.add(timeoutMs);
                    Deque<byte[]> q = replies.get(server);
                    byte[] r = q == null || q.isEmpty() ? null : q.poll();
                    if (r == null) now += timeoutMs; else now += 5;
                    return r;
                }
                @Override public void close() {}
            };
        }
    }

    /** Android's resolver refusing: the servers are asked directly. */
    private static final DnsForwarder.NetworkResolver NO_RESOLVER = (network, query, timeoutMs) -> { throw new IOException("not usable"); };

    private static UpstreamDns upstream(InetAddress... servers) {
        UpstreamDns u = new UpstreamDns();
        if (servers.length > 0) {
            u.capabilities("wifi", false, true);
            u.linkProperties("wifi", Arrays.asList(servers), null);
        }
        return u;
    }

    @Test public void forwardsToFirstUpstream() {
        Fake f = new Fake();
        DnsMessage.Query q = query(0x1234);
        f.reply(A, answerFor(q, 1));
        f.reply(B, answerFor(q, 2));
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, f, () -> f.now).answer(q);
        assertArrayEquals(answerFor(q, 1), r);
        assertEquals(List.of(A), f.sentTo);
    }

    @Test public void triesNextUpstreamOnTimeout() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(B, answerFor(q, 2));
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, f, () -> f.now).answer(q);
        assertArrayEquals(answerFor(q, 2), r);
        assertEquals(List.of(A, B), f.sentTo);
        assertTrue(f.now <= DnsForwarder.TIMEOUT_MS);
    }

    @Test public void ignoresAnswerWithOtherId() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(A, answerFor(query(8), 9), answerFor(q, 1));
        assertArrayEquals(answerFor(q, 1), new DnsForwarder(upstream(A), NO_RESOLVER, f, () -> f.now).answer(q));
    }

    @Test public void timeoutAnswersServfail() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, f, () -> f.now).answer(q);
        assertArrayEquals(DnsMessage.servfail(q), r);
        assertTrue("waited " + f.now, f.now <= DnsForwarder.TIMEOUT_MS);
        assertEquals(List.of(A, B), f.sentTo);
        int total = 0;
        for (int w : f.waits) total += w;
        assertTrue("total wait " + total, total <= DnsForwarder.TIMEOUT_MS);
    }

    @Test public void timeoutAnswersServfailInRealTime() {
        DnsMessage.Query q = query(7);
        DnsForwarder.SocketFactory silent = () -> new DnsForwarder.Exchange() {
            @Override public void send(byte[] query, InetAddress to) {}
            @Override public byte[] receive(int timeoutMs) throws IOException {
                try { Thread.sleep(timeoutMs); } catch (InterruptedException e) { throw new IOException(e); }
                return null;
            }
            @Override public void close() {}
        };
        long start = System.nanoTime();
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, silent).answer(q);
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertArrayEquals(DnsMessage.servfail(q), r);
        assertTrue("took " + ms + " ms", ms <= DnsForwarder.TIMEOUT_MS + 200);
    }

    @Test public void sendFailureTriesNextUpstream() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(B, answerFor(q, 2));
        DnsForwarder.SocketFactory failingA = () -> {
            DnsForwarder.Exchange x = f.open();
            return new DnsForwarder.Exchange() {
                @Override public void send(byte[] query, InetAddress to) throws IOException {
                    if (to.equals(A)) throw new IOException("unreachable");
                    x.send(query, to);
                }
                @Override public byte[] receive(int t) throws IOException { return x.receive(t); }
                @Override public void close() {}
            };
        };
        assertArrayEquals(answerFor(q, 2), new DnsForwarder(upstream(A, B), NO_RESOLVER, failingA, () -> f.now).answer(q));
    }

    private static byte[] truncated(DnsMessage.Query q) {
        byte[] r = answerFor(q, 0);
        r[2] |= 0x02; // TC
        return r;
    }

    /** Fake TCP: one reply (null = silence until the timeout), records server and timeout, advances the clock. */
    private static DnsForwarder.SocketFactory withTcp(Fake f, byte[] tcpReply, long tcpCost, List<Integer> tcpTimeouts, List<InetAddress> tcpServers) {
        return new DnsForwarder.SocketFactory() {
            @Override public DnsForwarder.Exchange open() { return f.open(); }
            @Override public byte[] exchangeTcp(byte[] query, InetAddress server, int timeoutMs) {
                tcpServers.add(server);
                tcpTimeouts.add(timeoutMs);
                if (tcpReply == null) { f.now += timeoutMs; return null; }
                f.now += Math.min(tcpCost, timeoutMs);
                return tcpReply;
            }
        };
    }

    @Test public void truncatedAnswerRetriedOverTcp() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(A, truncated(q));
        byte[] full = new byte[1400];
        System.arraycopy(answerFor(q, 3), 0, full, 0, answerFor(q, 3).length);
        List<Integer> timeouts = new ArrayList<>();
        List<InetAddress> servers = new ArrayList<>();
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, withTcp(f, full, 20, timeouts, servers), () -> f.now).answer(q);
        assertArrayEquals(full, r);
        assertEquals(List.of(A), servers); // same server that sent the truncated answer
        assertEquals(List.of(A), f.sentTo);
    }

    @Test public void tcpRetryRespectsDeadline() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(A, truncated(q));
        List<Integer> timeouts = new ArrayList<>();
        List<InetAddress> servers = new ArrayList<>();
        byte[] r = new DnsForwarder(upstream(A, B), NO_RESOLVER, withTcp(f, null, 0, timeouts, servers), () -> f.now).answer(q);
        // TCP silent: the truncated UDP answer is what the client gets, within the total budget
        assertArrayEquals(truncated(q), r);
        assertEquals(1, timeouts.size());
        assertTrue("tcp timeout " + timeouts.get(0), timeouts.get(0) <= DnsForwarder.TIMEOUT_MS - 5);
        assertTrue("took " + f.now, f.now <= DnsForwarder.TIMEOUT_MS);
    }

    @Test public void tcpRetryWithWrongIdKeepsTruncatedAnswer() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(A, truncated(q));
        byte[] r = new DnsForwarder(upstream(A), NO_RESOLVER, withTcp(f, answerFor(query(8), 1), 5, new ArrayList<>(), new ArrayList<>()), () -> f.now).answer(q);
        assertArrayEquals(truncated(q), r);
    }

    @Test public void truncatedAnswerWithoutTcpSupportIsPassedOn() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        f.reply(A, truncated(q));
        assertArrayEquals(truncated(q), new DnsForwarder(upstream(A), NO_RESOLVER, f, () -> f.now).answer(q));
    }

    @Test public void noUpstreamAnswersServfail() {
        Fake f = new Fake();
        DnsMessage.Query q = query(7);
        assertArrayEquals(DnsMessage.servfail(q), new DnsForwarder(upstream(), NO_RESOLVER, f, () -> f.now).answer(q));
        assertTrue(f.sentTo.isEmpty());
        assertEquals(0, f.now);
    }

    @Test public void androidsResolverAnswersFirst() {
        Fake f = new Fake();
        DnsMessage.Query q = query(0x1234);
        byte[] fromAndroid = answerFor(q, 7);
        fromAndroid[0] = 0; // the resolver's own ID
        fromAndroid[1] = 0;
        List<Object> asked = new ArrayList<>();
        byte[] r = new DnsForwarder(upstream(A), (network, query, timeoutMs) -> {
            asked.add(network);
            assertArrayEquals(q.raw(), query);
            assertEquals(DnsForwarder.TIMEOUT_MS, timeoutMs);
            return fromAndroid;
        }, f, () -> f.now).answer(q);
        assertArrayEquals(answerFor(q, 7), r);
        assertEquals(List.of("wifi"), asked);
        assertTrue(f.sentTo.isEmpty());
    }

    @Test public void resolverTimeoutAnswersServfail() {
        Fake f = new Fake();
        DnsMessage.Query q = query(5);
        byte[] r = new DnsForwarder(upstream(A), (network, query, timeoutMs) -> null, f, () -> f.now).answer(q);
        assertArrayEquals(DnsMessage.servfail(q), r);
        assertTrue(f.sentTo.isEmpty());
    }

    @Test public void lookupComingBackIntoTheTunnelGoesToTheServers() {
        Fake f = new Fake();
        DnsMessage.Query outer = query(1), looped = query(2);
        f.reply(A, answerFor(looped, 3));
        DnsForwarder[] fw = new DnsForwarder[1];
        int[] calls = {0};
        fw[0] = new DnsForwarder(upstream(A), (network, query, timeoutMs) -> {
            calls[0]++;
            return fw[0].answer(looped);
        }, f, () -> f.now);
        assertArrayEquals(answerFor(outer, 3), fw[0].answer(outer));
        assertEquals(1, calls[0]);
        assertEquals(List.of(A), f.sentTo);
        // finished: the next lookup asks the resolver again
        f.reply(A, answerFor(looped, 4));
        fw[0].answer(outer);
        assertEquals(2, calls[0]);
    }
}
