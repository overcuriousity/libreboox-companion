package dev.overcuriousity.libreboox.companion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;

/** The effective DNS block list: libreboox's listed hosts plus the owner's custom entries. */
final class FilterList {
    private static final Pattern HOST = Pattern.compile("[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?)*");

    private final List<String> listed;
    private final List<String> custom;
    private final Set<String> all = new HashSet<>();

    private FilterList(List<String> listed, List<String> custom) {
        this.listed = Collections.unmodifiableList(listed);
        this.custom = Collections.unmodifiableList(custom);
        all.addAll(listed);
        all.addAll(custom);
    }

    static FilterList fromServer(JSONObject filterJson, String serverHost) {
        return build(filterJson.optJSONArray("listed"), filterJson.optJSONArray("custom"), serverHost);
    }

    static FilterList fromPublicList(String text, String serverHost) {
        Set<String> out = new LinkedHashSet<>();
        String host = normalize(serverHost);
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.startsWith("#")) continue;
            String e = normalize(t);
            if (e != null && !covers(e, host)) out.add(e);
        }
        return new FilterList(new ArrayList<>(out), new ArrayList<>());
    }

    static FilterList fromJson(JSONObject stored) {
        return build(stored.optJSONArray("listed"), stored.optJSONArray("custom"), null);
    }

    JSONObject toJson() {
        try {
            return new JSONObject().put("version", 1)
                    .put("listed", new JSONArray(listed)).put("custom", new JSONArray(custom));
        } catch (org.json.JSONException e) {
            throw new IllegalStateException(e);
        }
    }

    /** True when the name or any parent domain is an entry. */
    boolean blocks(String name) {
        String n = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        while (n.endsWith(".")) n = n.substring(0, n.length() - 1);
        while (!n.isEmpty()) {
            if (all.contains(n)) return true;
            int dot = n.indexOf('.');
            if (dot < 0) break;
            n = n.substring(dot + 1);
        }
        return false;
    }

    int size() { return all.size(); }

    List<String> listed() { return listed; }

    List<String> custom() { return custom; }

    /** The fetched list, unless it is empty while the current one is not. */
    static FilterList replace(FilterList current, FilterList fetched) {
        return fetched.size() == 0 && current.size() != 0 ? current : fetched;
    }

    private static FilterList build(JSONArray l, JSONArray c, String serverHost) {
        String host = serverHost == null ? null : normalize(serverHost);
        return new FilterList(entries(l, host), entries(c, host));
    }

    private static List<String> entries(JSONArray a, String host) {
        Set<String> out = new LinkedHashSet<>();
        if (a != null) {
            for (int i = 0; i < a.length(); i++) {
                String e = normalize(a.optString(i, ""));
                if (e != null && !covers(e, host)) out.add(e);
            }
        }
        return new ArrayList<>(out);
    }

    private static boolean covers(String entry, String host) {
        return host != null && (host.equals(entry) || host.endsWith("." + entry));
    }

    /** Lowercase, no trailing dot, no leading "*."; null when not a host name. */
    private static String normalize(String s) {
        if (s == null) return null;
        String e = s.trim().toLowerCase(Locale.ROOT);
        if (e.startsWith("*.")) e = e.substring(2);
        while (e.endsWith(".")) e = e.substring(0, e.length() - 1);
        if (e.isEmpty() || e.length() > 253 || !HOST.matcher(e).matches()) return null;
        return e;
    }
}
