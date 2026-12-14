package dev.overcuriousity.libreboox.companion;

import android.content.ContentResolver;
import android.provider.Settings;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * The Android settings the companion points away from BOOX: the time server and the connectivity
 * check. Computes libreboox's values, records what the tablet had before the first change, writes
 * and reads back, and restores exactly the recorded values on Unenroll.
 */
final class TabletSettings {
    /** Settings.Global, or a stand-in in tests. get returns null for a key with no row. */
    interface Store {
        String get(String key) throws Exception;
        void put(String key, String value) throws Exception;
        void delete(String key) throws Exception;
    }

    /** Android's time servers: a |-separated list of ntp:// addresses (Android 15). */
    static final String NTP = "ntp_server";
    /**
     * BOOX's connectivity check: its NetworkStack reads only this JSON setting (http, https and
     * fallback probe lists) and ignores Android's captive_portal_*_url settings (tablet finding,
     * firmware 4.2 and 4.3.1).
     */
    static final String CAPTIVE = "captive_portal_http_url_config";
    static final String[] KEYS = {NTP, CAPTIVE};
    /** Snapshot value for "the key had no row". Cannot be a real setting value. */
    static final String ABSENT = "\u0000absent";

    private TabletSettings() {}

    /** libreboox's values from the profile's settings object; the check only with an address. */
    static JSONObject desired(JSONObject settings) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray ntp = settings == null ? null : settings.optJSONArray("ntp");
        List<String> servers = new ArrayList<>();
        for (int i = 0; ntp != null && i < ntp.length(); i++) {
            String h = ntp.optString(i, "");
            // A bare host:port is invalid there (Android falls back to time.android.com): always ntp://.
            if (!h.isEmpty()) servers.add("ntp://" + h);
        }
        if (!servers.isEmpty()) out.put(NTP, String.join("|", servers));
        String check = settings == null || settings.isNull("captivePortal") ? "" : settings.optString("captivePortal", "");
        if (!check.isEmpty()) {
            // Built as text in a fixed order, so the read-back compares equal every time. The
            // fallbacks too: otherwise NetworkStack falls back to Google's addresses.
            String list = "[" + quote(check) + "]";
            out.put(CAPTIVE, "{\"captivePortalHttpUrls\":" + list + ",\"captivePortalHttpsUrls\":" + list
                + ",\"defaultCaptivePortalFallbackUrls\":" + list + "}");
        }
        return out;
    }

    /** A JSON string the same on every platform (org.json's quote escapes "/" on Android only). */
    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** existing's entries, plus the live value (or ABSENT) of every desired key it lacks. Writes nothing. */
    static JSONObject snapshot(JSONObject desired, JSONObject existing, Store s) throws Exception {
        JSONObject out = existing == null ? new JSONObject() : new JSONObject(existing.toString());
        for (Iterator<String> it = desired.keys(); it.hasNext(); ) {
            String k = it.next();
            if (out.has(k)) continue;
            String v = s.get(k);
            out.put(k, v == null ? ABSENT : v);
        }
        return out;
    }

    /** Puts each desired key whose live value differs, and reads it back. */
    static void write(JSONObject desired, Store s) throws Exception {
        for (Iterator<String> it = desired.keys(); it.hasNext(); ) {
            String k = it.next(), want = desired.getString(k);
            if (want.equals(s.get(k))) continue;
            s.put(k, want);
            if (!want.equals(s.get(k))) throw new UserError(R.string.error_setting_readback, k);
        }
    }

    /** Puts back every recorded value; deletes keys that had no row. A null snapshot changes nothing. */
    static void restore(JSONObject snapshot, Store s) throws Exception {
        if (snapshot == null) return;
        for (Iterator<String> it = snapshot.keys(); it.hasNext(); ) {
            String k = it.next(), v = snapshot.getString(k);
            if (ABSENT.equals(v)) s.delete(k); else s.put(k, v);
        }
    }

    /** Keys whose live value is not libreboox's; a key that cannot be read counts as differing. */
    static List<String> differing(JSONObject desired, Store s) {
        List<String> out = new ArrayList<>();
        for (Iterator<String> it = desired.keys(); it.hasNext(); ) {
            String k = it.next();
            try { if (!Objects.equals(desired.getString(k), s.get(k))) out.add(k); }
            catch (Exception e) { out.add(k); }
        }
        java.util.Collections.sort(out, (a, b) -> Integer.compare(order(a), order(b)));
        return out;
    }

    private static int order(String key) {
        for (int i = 0; i < KEYS.length; i++) if (KEYS[i].equals(key)) return i;
        return KEYS.length;
    }

    /** Settings.Global through the app's ContentResolver; writes need WRITE_SECURE_SETTINGS. */
    static final class AndroidStore implements Store {
        private final ContentResolver resolver;
        AndroidStore(ContentResolver resolver) { this.resolver = resolver; }
        @Override public String get(String key) { return Settings.Global.getString(resolver, key); }
        @Override public void put(String key, String value) { Settings.Global.putString(resolver, key, value); }
        // Settings.Global has no public delete; an absent row and a null value read the same.
        @Override public void delete(String key) { Settings.Global.putString(resolver, key, null); }
    }
}
