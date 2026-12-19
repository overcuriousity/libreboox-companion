package dev.overcuriousity.libreboox.companion;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NoRouteToHostException;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Measures what libreboox's reference asks for (GET reference), for POST probe: per host a DNS
 * lookup and a TCP connect to the reference's port, closed at once. Nothing is sent over the
 * connection, no TLS, no HTTP. libreboox judges the result; this class only records facts.
 */
final class ConnectionProbe {
    interface Resolver { InetAddress[] lookup(String host) throws UnknownHostException; }
    /** "open", "refused", "timeout" or "unreachable". */
    interface Connector { String connect(InetAddress address, int port, int timeoutMs); }

    static final int TIMEOUT_MS = 3000, PARALLEL = 8, MAX_HOSTS = 600, MAX_ADDRESSES = 16;
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}");
    private static final Pattern HOST = Pattern.compile("[a-zA-Z0-9.-]{1,253}");
    private static final String[] PARTS = {"clusterHost", "ossConfig", "couchbase", "messageCouchbase"};

    static final Resolver SYSTEM_RESOLVER = InetAddress::getAllByName;
    static final Connector SOCKET = (address, port, timeoutMs) -> {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress(address, port), timeoutMs);
            return "open";
        } catch (SocketTimeoutException e) {
            return "timeout";
        } catch (ConnectException e) {
            return "refused";
        } catch (NoRouteToHostException e) {
            return "unreachable";
        } catch (IOException e) {
            return "unreachable";
        }
    };

    private ConnectionProbe() {}

    /** An address a blocker answers with instead of the real one. */
    static boolean sinkhole(InetAddress a) { return a.isAnyLocalAddress() || a.isLoopbackAddress(); }

    /** One host's facts: {host, dns, addresses, tcp}. An IP literal is not looked up. */
    static JSONObject host(String name, int port, Resolver resolver, Connector connector) throws JSONException {
        JSONObject out = new JSONObject().put("host", name);
        JSONArray addresses = new JSONArray();
        InetAddress target = null;
        if (IPV4.matcher(name).matches()) {
            out.put("dns", "skipped");
            try { target = InetAddress.getByName(name); } catch (UnknownHostException e) { target = null; }
        } else {
            try {
                InetAddress[] found = resolver.lookup(name);
                if (found == null || found.length == 0) out.put("dns", "none");
                else {
                    out.put("dns", "ok");
                    for (int i = 0; i < found.length && i < MAX_ADDRESSES; i++) addresses.put(found[i].getHostAddress());
                    for (InetAddress a : found) if (!sinkhole(a)) { target = a; break; }
                }
            } catch (UnknownHostException e) {
                out.put("dns", "none");
            } catch (RuntimeException e) {
                out.put("dns", "error");
            }
        }
        out.put("addresses", addresses);
        out.put("tcp", target == null ? "skipped" : connector.connect(target, port, TIMEOUT_MS));
        return out;
    }

    /** The active cluster entry of the native configuration, as part.key → value; null without one. */
    static JSONObject flatCluster(JSONObject nativeConfig) throws JSONException {
        if (nativeConfig == null) return null;
        JSONObject map = nativeConfig.optJSONObject("clusterMap");
        String current = nativeConfig.optString("curClusterId", "");
        JSONObject entry = map == null || current.isEmpty() ? null : map.optJSONObject(current);
        if (entry == null) return null;
        JSONObject out = new JSONObject();
        for (String part : PARTS) {
            JSONObject values = entry.optJSONObject(part);
            if (values == null) continue;
            Iterator<String> keys = values.keys();
            while (keys.hasNext()) {
                String k = keys.next();
                Object v = values.opt(k);
                if (v instanceof String) out.put(part + "." + k, v);
            }
        }
        return out;
    }

    /** The libreboox host's addresses, to tell "points at libreboox" from "reachable". */
    static JSONArray serverAddresses(String serverHost, Resolver resolver) {
        JSONArray out = new JSONArray();
        try {
            InetAddress[] found = resolver.lookup(serverHost);
            for (int i = 0; found != null && i < found.length && i < MAX_ADDRESSES; i++) out.put(found[i].getHostAddress());
        } catch (UnknownHostException | RuntimeException ignored) { }
        return out;
    }

    /**
     * The report for POST probe. {@code settings} holds the asked Settings.Global keys that are set;
     * {@code cluster} is {@link #flatCluster} (null when it could not be read).
     */
    static JSONObject measure(JSONObject reference, String serverHost, JSONObject cluster, Map<String, String> settings,
                              long now, Resolver resolver, Connector connector) throws Exception {
        if (reference.optInt("version") != 1) throw new IOException("unsupported reference");
        int port = reference.optInt("port", 443);
        JSONArray names = reference.getJSONArray("hosts");
        List<String> hosts = new ArrayList<>();
        for (int i = 0; i < names.length() && hosts.size() < MAX_HOSTS; i++) {
            String h = names.optString(i, "");
            if (HOST.matcher(h).matches()) hosts.add(h);
        }
        ExecutorService pool = Executors.newFixedThreadPool(PARALLEL);
        JSONArray measured = new JSONArray();
        try {
            List<Future<JSONObject>> futures = new ArrayList<>();
            for (String h : hosts) futures.add(pool.submit(() -> host(h, port, resolver, connector)));
            for (Future<JSONObject> f : futures) measured.put(f.get(60, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
        JSONObject asked = new JSONObject();
        JSONArray keys = reference.optJSONArray("settings");
        for (int i = 0; keys != null && i < keys.length(); i++) {
            String k = keys.optString(i, "");
            String v = settings.get(k);
            if (!k.isEmpty() && v != null) asked.put(k, v);
        }
        return new JSONObject()
            .put("version", 1)
            .put("measuredAt", now)
            .put("serverAddresses", serverAddresses(serverHost, resolver))
            .put("cluster", cluster == null ? JSONObject.NULL : cluster)
            .put("settings", asked)
            .put("hosts", measured);
    }
}
