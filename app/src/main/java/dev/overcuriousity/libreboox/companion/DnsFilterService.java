package dev.overcuriousity.libreboox.companion;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import android.net.DnsResolver;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.IBinder;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.json.JSONObject;

/**
 * DNS-only VPN: the tunnel carries nothing but packets to the two virtual DNS addresses. Blocked
 * names are answered here, everything else goes to the underlying network: through Android's own
 * resolver for it, or else to its DNS servers through protected sockets. The tunnel carries that
 * network's search domains, so short names work as without the filter. If the loop dies the tunnel is closed and Android returns to normal DNS.
 * Never always-on, never lockdown, no default route.
 */
public final class DnsFilterService extends VpnService {
    static final String ACTION_START = "dev.overcuriousity.libreboox.companion.filter.START";
    static final String ACTION_STOP = "dev.overcuriousity.libreboox.companion.filter.STOP";
    static final String LIST_KEY = "filter-list";

    private static final String TAG = "librebooxFilter";
    private static final String ADDRESS4 = "10.111.222.1", DNS4 = "10.111.222.2";
    private static final String ADDRESS6 = "fd6c:6272:6f78::1", DNS6 = "fd6c:6272:6f78::2";
    private static final byte[] DNS4_BYTES = {10, 111, (byte) 222, 2};
    private static final byte[] DNS6_BYTES = {(byte) 0xfd, 0x6c, 0x62, 0x72, 0x6f, 0x78, 0, 0, 0, 0, 0, 0, 0, 0, 0, 2};
    private static final int MAX_IN_FLIGHT = 16;
    private static final int MTU = 1500;
    private static final long UPSTREAM_WAIT_MS = 1000;
    private static final int MAX_UDP_ANSWER = 65535 - 48; // IPv6 header + UDP header

    /** Reports to {@link FilterState} (wired by {@link FilterControl}); called from service threads. */
    interface Listener {
        /** Another VPN took Android's VPN slot. */
        void onRevoked();
        /** The tunnel is up. */
        default void onStarted() { }
        /** establish() refused: the VPN authorisation is missing. */
        default void onNotAllowed() { }
        /** The worker ended without being asked to (failure, no list). */
        default void onStopped() { }
    }

    private static volatile Listener listener;
    private static volatile DnsFilterService current;

    private final UpstreamDns upstream = new UpstreamDns();
    private final Object lock = new Object();
    private Thread worker;
    private ParcelFileDescriptor tun;
    private List<String> tunDomains = List.of(); // the search domains tun was set up with
    private ConnectivityManager.NetworkCallback callback;
    private volatile FilterList list;
    private volatile String serverHost;
    private volatile boolean running;

    static void setListener(Listener l) { listener = l; }

    /** True while the tunnel is up and the packet loop runs. */
    static boolean running() {
        DnsFilterService s = current;
        return s != null && s.running;
    }

    /** Stops the filter in this process, if it runs; Android returns to normal DNS. */
    static void stopNow() {
        DnsFilterService s = current;
        if (s == null) return;
        s.shutDown();
        s.stopSelf();
    }

    /** Swaps in the stored list without restarting the VPN; does nothing when the filter is not running. Call off the main thread. */
    static void reload(Context context) {
        DnsFilterService s = current;
        if (s == null || !s.running) return;
        try {
            s.loadList(new PrivateState(context));
        } catch (Exception e) {
            Log.w(TAG, "reload failed: " + e.getClass().getSimpleName());
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            shutDown();
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent == null || !ACTION_START.equals(intent.getAction())) return START_NOT_STICKY;
        begin();
        return START_NOT_STICKY;
    }

    /**
     * Start by binding: the fallback when Android refuses startService() in the background. Once
     * the tunnel is up Android binds the VPN itself, so the caller may unbind.
     */
    @Override public IBinder onBind(Intent intent) {
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            begin();
            return new Binder();
        }
        return super.onBind(intent);
    }

    @Override public void onCreate() {
        super.onCreate();
        FilterControl.attach(this);
    }

    private void begin() {
        synchronized (lock) {
            current = this;
            if (worker != null && worker.isAlive()) {
                new Thread(() -> reload(this), "dns-filter-reload").start();
            } else {
                worker = new Thread(this::run, "dns-filter");
                worker.start();
            }
        }
    }

    @Override public void onRevoke() {
        shutDown();
        tell(Listener::onRevoked);
        super.onRevoke();
    }

    @Override public void onDestroy() {
        shutDown();
        if (current == this) current = null;
        super.onDestroy();
    }

    private void run() {
        ThreadPoolExecutor pool = new ThreadPoolExecutor(0, MAX_IN_FLIGHT, 30, TimeUnit.SECONDS, new SynchronousQueue<>());
        try {
            PrivateState state = new PrivateState(this);
            if (!loadList(state)) {
                Log.i(TAG, "no stored block list; not starting");
                return;
            }
            if (!watchUpstream()) return; // stopped meanwhile
            upstream.await(UPSTREAM_WAIT_MS); // for the search domains; offline the tunnel starts without
            List<String> domains = upstream.domains();
            if (domains == null) domains = List.of();
            ParcelFileDescriptor fd = tunnel(domains);
            if (fd == null) {
                Log.w(TAG, "VPN not allowed");
                tell(Listener::onNotAllowed);
                return;
            }
            synchronized (lock) {
                if (Thread.currentThread() != worker) { fd.close(); return; } // stopped meanwhile
                tun = fd;
                tunDomains = domains;
                running = true;
            }
            tell(Listener::onStarted);
            updateDomains(); // the network may have changed since
            while (fd != null) {
                try {
                    loop(fd, pool);
                } catch (IOException e) {
                    if (!replaced(fd)) throw e;
                }
                fd = replaced(fd) ? currentTunnel() : null;
            }
        } catch (Throwable e) {
            Log.w(TAG, "filter stopped: " + e.getClass().getSimpleName());
        } finally {
            pool.shutdownNow();
            boolean mine;
            synchronized (lock) {
                mine = Thread.currentThread() == worker;
                if (mine) worker = null;
            }
            if (mine) {
                shutDown();
                stopSelf();
                tell(Listener::onStopped);
            }
        }
    }

    private ParcelFileDescriptor tunnel(List<String> domains) {
        Builder b = new Builder()
                .setSession(getString(R.string.app_name))
                .addAddress(ADDRESS4, 32).addAddress(ADDRESS6, 128)
                .addDnsServer(DNS4).addDnsServer(DNS6)
                .addRoute(DNS4, 32).addRoute(DNS6, 128)
                .setMtu(MTU)
                .setMetered(false) // inherit meteredness from Wi-Fi; a metered VPN would stop "Wi-Fi only" transfers
                .setBlocking(true);
        for (String d : domains) b.addSearchDomain(d);
        return b.establish();
    }

    /**
     * Another Wi-Fi, other search domains: they are fixed when a tunnel is set up, so a new one
     * replaces it. Android swaps the two without a gap; closing the old one moves the packet loop
     * on. While no network is known the tunnel stays as it is.
     */
    private void updateDomains() {
        synchronized (lock) {
            List<String> domains = upstream.domains();
            if (!running || tun == null || domains == null || domains.equals(tunDomains)) return;
            ParcelFileDescriptor next;
            try {
                next = tunnel(domains);
            } catch (RuntimeException e) {
                Log.w(TAG, "search domains not updated: " + e.getClass().getSimpleName());
                return;
            }
            if (next == null) return; // VPN no longer allowed; onRevoke ends the filter
            ParcelFileDescriptor old = tun;
            tun = next;
            tunDomains = domains;
            try { old.close(); } catch (IOException ignored) { }
        }
    }

    /** True when fd is no longer this worker's tunnel because {@link #updateDomains} put another in its place. */
    private boolean replaced(ParcelFileDescriptor fd) {
        synchronized (lock) {
            return Thread.currentThread() == worker && tun != null && tun != fd;
        }
    }

    private ParcelFileDescriptor currentTunnel() {
        synchronized (lock) { return tun; }
    }

    private static void tell(java.util.function.Consumer<Listener> event) {
        Listener l = listener;
        if (l == null) return;
        try {
            event.accept(l);
        } catch (RuntimeException e) {
            Log.w(TAG, "listener failed: " + e.getClass().getSimpleName());
        }
    }

    private void loop(ParcelFileDescriptor fd, ThreadPoolExecutor pool) throws IOException {
        DnsForwarder forwarder = new DnsForwarder(upstream, DnsFilterService::askAndroid, new DnsForwarder.SocketFactory() {
            @Override public DnsForwarder.Exchange open() throws IOException { return openProtected(); }

            @Override public byte[] exchangeTcp(byte[] query, InetAddress server, int timeoutMs) throws IOException {
                return tcpProtected(query, server, timeoutMs);
            }
        });
        FileInputStream in = new FileInputStream(fd.getFileDescriptor());
        FileOutputStream out = new FileOutputStream(fd.getFileDescriptor());
        byte[] buf = new byte[32767];
        while (running) {
            int n = in.read(buf); // IOException when the tunnel is closed: ends the loop
            if (n < 0) return;
            if (n == 0) continue;
            try {
                handle(buf, n, out, forwarder, pool);
            } catch (RuntimeException e) {
                Log.w(TAG, "packet dropped: " + e.getClass().getSimpleName());
            }
        }
    }

    private void handle(byte[] buf, int n, FileOutputStream out, DnsForwarder forwarder, ThreadPoolExecutor pool) {
        IpPacket.Udp udp = IpPacket.parseUdp(buf, n);
        if (udp == null || !isDnsTarget(udp)) return;
        DnsMessage.Query q = DnsMessage.parse(buf, udp.payloadOffset(), udp.payloadLength());
        if (q == null) return;
        byte[] local = localAnswer(q, list, serverHost);
        if (local != null) {
            write(out, udp, local);
            return;
        }
        try {
            pool.execute(() -> {
                try {
                    byte[] answer = forwarder.answer(q);
                    if (answer.length > MAX_UDP_ANSWER) answer = DnsMessage.servfail(q); // does not fit one reply packet
                    write(out, udp, answer);
                } catch (RuntimeException e) {
                    Log.w(TAG, "answer failed: " + e.getClass().getSimpleName());
                    try {
                        write(out, udp, DnsMessage.servfail(q)); // the asker gets an answer, not a timeout
                    } catch (RuntimeException again) {
                        Log.w(TAG, "answer dropped: " + again.getClass().getSimpleName());
                    }
                }
            });
        } catch (RejectedExecutionException full) {
            write(out, udp, DnsMessage.servfail(q));
        }
    }

    private void write(FileOutputStream out, IpPacket.Udp request, byte[] payload) {
        byte[] packet = new byte[(request.version() == 4 ? 28 : 48) + payload.length];
        int len = IpPacket.reply(request, payload, packet);
        synchronized (out) {
            try {
                out.write(packet, 0, len);
            } catch (IOException e) {
                Log.w(TAG, "write failed: " + e.getClass().getSimpleName()); // tunnel closing; the read loop ends
            }
        }
    }

    /** Android's resolver on the given network, as an app without the filter would use it. */
    private static byte[] askAndroid(Object network, byte[] query, int timeoutMs) throws IOException {
        CompletableFuture<byte[]> result = new CompletableFuture<>();
        CancellationSignal cancel = new CancellationSignal();
        try {
            DnsResolver.getInstance().rawQuery((Network) network, query, DnsResolver.FLAG_EMPTY, Runnable::run, cancel,
                    new DnsResolver.Callback<byte[]>() {
                        @Override public void onAnswer(byte[] answer, int rcode) { result.complete(answer); }
                        @Override public void onError(DnsResolver.DnsException e) { result.completeExceptionally(e); }
                    });
            return result.get(Math.max(1, timeoutMs), TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            cancel.cancel();
            return null;
        } catch (InterruptedException e) {
            cancel.cancel();
            Thread.currentThread().interrupt();
            return null;
        } catch (ExecutionException | RuntimeException e) {
            throw new IOException("Android's resolver failed", e);
        }
    }

    private DnsForwarder.Exchange openProtected() throws IOException {
        DatagramSocket s = new DatagramSocket();
        if (!protect(s)) {
            s.close();
            throw new IOException("protect failed");
        }
        return new DnsForwarder.Exchange() {
            @Override public void send(byte[] query, InetAddress server) throws IOException {
                s.connect(new InetSocketAddress(server, 53));
                s.send(new DatagramPacket(query, query.length));
            }

            @Override public byte[] receive(int timeoutMs) throws IOException {
                s.setSoTimeout(Math.max(1, timeoutMs));
                DatagramPacket p = new DatagramPacket(new byte[65535], 65535);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    return null;
                }
                return Arrays.copyOf(p.getData(), p.getLength());
            }

            @Override public void close() { s.close(); }
        };
    }

    /** DNS over TCP through a protected socket; the whole exchange stays within timeoutMs. */
    private byte[] tcpProtected(byte[] query, InetAddress server, int timeoutMs) throws IOException {
        long deadline = System.nanoTime() / 1_000_000 + timeoutMs;
        try (Socket s = new Socket()) {
            if (!protect(s)) throw new IOException("protect failed");
            s.connect(new InetSocketAddress(server, 53), Math.max(1, timeoutMs));
            byte[] framed = new byte[2 + query.length];
            framed[0] = (byte) (query.length >> 8);
            framed[1] = (byte) query.length;
            System.arraycopy(query, 0, framed, 2, query.length);
            s.getOutputStream().write(framed);
            InputStream in = s.getInputStream();
            byte[] len = readFully(s, in, 2, deadline);
            if (len == null) return null;
            return readFully(s, in, ((len[0] & 0xff) << 8) | (len[1] & 0xff), deadline);
        } catch (SocketTimeoutException e) {
            return null;
        }
    }

    /** n bytes, or null when the deadline passes or the stream ends early. */
    private static byte[] readFully(Socket s, InputStream in, int n, long deadline) throws IOException {
        byte[] b = new byte[n];
        int got = 0;
        while (got < n) {
            long left = deadline - System.nanoTime() / 1_000_000;
            if (left <= 0) return null;
            s.setSoTimeout((int) left);
            int r = in.read(b, got, n - got);
            if (r < 0) return null;
            got += r;
        }
        return b;
    }

    /** Reads the stored list and the server host; false when no list is stored. */
    private boolean loadList(PrivateState state) throws Exception {
        JSONObject stored = state.read(LIST_KEY);
        if (stored == null) return false;
        serverHost = serverHost(state.read("profile"));
        list = FilterList.fromJson(stored);
        return true;
    }

    /** Registers the network callback; false when this worker was stopped meanwhile. */
    private boolean watchUpstream() {
        ConnectivityManager cm = getSystemService(ConnectivityManager.class);
        NetworkRequest request = new NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                .build();
        ConnectivityManager.NetworkCallback cb = new ConnectivityManager.NetworkCallback() {
            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                upstream.capabilities(network, caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED));
                updateDomains();
            }

            @Override public void onLinkPropertiesChanged(Network network, LinkProperties lp) {
                upstream.linkProperties(network, lp.getDnsServers(), lp.getDomains());
                updateDomains();
            }

            @Override public void onLost(Network network) {
                upstream.lost(network);
                updateDomains();
            }
        };
        synchronized (lock) {
            if (Thread.currentThread() != worker) return false;
            cm.registerNetworkCallback(request, cb);
            callback = cb;
            return true;
        }
    }

    /** Idempotent: closes the tunnel (Android falls back to normal DNS) and stops watching networks. */
    private void shutDown() {
        ParcelFileDescriptor fd;
        ConnectivityManager.NetworkCallback cb;
        synchronized (lock) {
            running = false;
            worker = null;
            fd = tun;
            tun = null;
            cb = callback;
            callback = null;
        }
        if (fd != null) {
            try { fd.close(); } catch (IOException ignored) { }
        }
        if (cb != null) {
            try { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(cb); } catch (RuntimeException ignored) { }
        }
    }

    // ---- pure helpers (unit-tested) ----

    /** The blocked answer for a listed name, or null to forward. The libreboox host and names under it are never blocked. */
    static byte[] localAnswer(DnsMessage.Query q, FilterList list, String serverHost) {
        if (list == null || exempt(q.name(), serverHost) || !list.blocks(q.name())) return null;
        return DnsMessage.blocked(q);
    }

    /** True when name is the server host or a name under it. */
    static boolean exempt(String name, String serverHost) {
        if (name == null || serverHost == null || serverHost.isEmpty()) return false;
        String n = name.trim().toLowerCase(Locale.ROOT);
        while (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        return n.equals(serverHost) || n.endsWith("." + serverHost);
    }

    /** Lower-case host of the profile's serverURL, or null. */
    static String serverHost(JSONObject profile) {
        if (profile == null) return null;
        try {
            String host = new URI(profile.optString("serverURL", "")).getHost();
            if (host == null || host.isEmpty()) return null;
            host = host.toLowerCase(Locale.ROOT);
            while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
            return host;
        } catch (Exception e) {
            return null;
        }
    }

    /** A packet to port 53 of one of the two virtual DNS addresses. */
    static boolean isDnsTarget(IpPacket.Udp udp) {
        return udp.dstPort() == 53 && Arrays.equals(udp.dst(), udp.version() == 4 ? DNS4_BYTES : DNS6_BYTES);
    }
}
