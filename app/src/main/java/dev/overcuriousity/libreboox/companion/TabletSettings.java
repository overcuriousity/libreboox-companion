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

    static final String NTP = "ntp_server";
    static final String[] CAPTIVE = {"captive_portal_http_url", "captive_portal_https_url", "captive_portal_fallback_url"};
    static final String OTHER_FALLBACKS = "captive_portal_other_fallback_urls";
    static final String[] KEYS = {NTP, CAPTIVE[0], CAPTIVE[1], CAPTIVE[2], OTHER_FALLBACKS};
    /** Snapshot value for "the key had no row". Cannot be a real setting value. */
    static final String ABSENT = "\u0000absent";

    private TabletSettings() {}

    /** libreboox's values from the profile's settings object; captive keys only with a check address. */
    static JSONObject desired(JSONObject settings) throws JSONException {
        JSONObject out = new JSONObject();
        JSONArray ntp = settings == null ? null : settings.optJSONArray("ntp");
        if (ntp != null && ntp.length() > 0 && !ntp.optString(0, "").isEmpty()) out.put(NTP, ntp.getString(0));
        String check = settings == null || settings.isNull("captivePortal") ? "" : settings.optString("captivePortal", "");
        if (!check.isEmpty()) {
            for (String k : CAPTIVE) out.put(k, check);
            // Empty: no further fallback probe goes anywhere but libreboox.
            out.put(OTHER_FALLBACKS, "");
        }
        return out;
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
