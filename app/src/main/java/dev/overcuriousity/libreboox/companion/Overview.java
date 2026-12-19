package dev.overcuriousity.libreboox.companion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What the Check connections page shows, made from libreboox's probe answer and the filter's state:
 * the problems by name and the folded sections. libreboox judges; the companion's only own judgement
 * is "the BOOX filter is not running". Pure Java.
 */
final class Overview {
    enum Group { PROBLEM, BLOCKED, LIBREBOOX, CUSTOM, NOT_FILTERED, INFO }

    /** A host and what was measured; {@code why} is why it is not blocked (Not filtered only, else empty). */
    record Entry(String host, String result, String why) {
        Entry(String host, String result) { this(host, result, ""); }
    }

    static final String NOT_MEASURABLE = "not measurable by DNS";
    /** The reason for the addresses built into the apps; the page shows it localised. */
    static final String NOT_MEASURABLE_WHY = "Built into the apps as a bare address, not a name: a DNS filter cannot block it. Not used by release builds as far as known.";

    private final long checkedAt;
    private final boolean serverSaysProblems;
    private final List<String> problems;
    private final Map<Group, List<Entry>> sections;

    private Overview(long checkedAt, boolean serverSaysProblems, List<String> problems, Map<Group, List<Entry>> sections) {
        this.checkedAt = checkedAt;
        this.serverSaysProblems = serverSaysProblems;
        this.problems = Collections.unmodifiableList(problems);
        this.sections = Collections.unmodifiableMap(sections);
    }

    /** The English problem line for a filter that is not running; null when nothing is wrong. */
    static String filterProblem(FilterState.Kind kind) {
        return switch (kind) {
            case OFF -> "BOOX filter is off — listed hosts may be reachable";
            case NOT_ALLOWED -> "BOOX filter is not allowed by Android — listed hosts may be reachable";
            case NO_LIST -> "BOOX filter has no block list yet — listed hosts may be reachable";
            case STARTING, ON, PAUSED_OTHER_VPN -> null;
        };
    }

    static Overview from(JSONObject response, FilterState.Kind kind, long checkedAt) {
        return from(response, kind, checkedAt, Overview::filterProblem);
    }

    /** {@code filterText} gives the (localised) problem line for a kind, or null. */
    static Overview from(JSONObject response, FilterState.Kind kind, long checkedAt, Function<FilterState.Kind, String> filterText) {
        List<String> problems = new ArrayList<>();
        String own = filterText.apply(kind);
        if (own != null) problems.add(own);
        Map<Group, List<Entry>> sections = new LinkedHashMap<>();
        for (Group g : new Group[] {Group.BLOCKED, Group.LIBREBOOX, Group.CUSTOM, Group.NOT_FILTERED}) sections.put(g, new ArrayList<>());
        JSONArray rows = response == null ? null : response.optJSONArray("rows");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            JSONArray lines = row == null ? null : row.optJSONArray("lines");
            for (int j = 0; lines != null && j < lines.length(); j++) {
                JSONObject l = lines.optJSONObject(j);
                if (l == null) continue;
                String item = l.optString("item"), result = l.optString("result");
                Group group = group(l);
                if (group == Group.PROBLEM) problems.add(problem(item, result));
                else if (group == Group.NOT_FILTERED) sections.get(group).add(new Entry(item, result, why(l, row)));
                else if (sections.containsKey(group)) sections.get(group).add(new Entry(item, result));
            }
        }
        JSONArray unmeasured = response == null ? null : response.optJSONArray("notMeasured");
        for (int i = 0; unmeasured != null && i < unmeasured.length(); i++) {
            String ip = unmeasured.optString(i, "");
            if (!ip.isEmpty()) sections.get(Group.NOT_FILTERED).add(new Entry(ip, NOT_MEASURABLE, NOT_MEASURABLE_WHY));
        }
        boolean serverProblems = response != null && "problems".equals(response.optString("verdict"));
        return new Overview(checkedAt, serverProblems, problems, sections);
    }

    /** Why a not-filtered host is not blocked: the line's own reason, or (older libreboox) its row's description. */
    private static String why(JSONObject line, JSONObject row) {
        String why = line.optString("why", "").trim();
        return why.isEmpty() ? row.optString("how", "").trim() : why;
    }

    private static Group group(JSONObject line) {
        String g = line.optString("group", "");
        switch (g) {
            case "problem": return Group.PROBLEM;
            case "blocked": return Group.BLOCKED;
            case "libreboox": return Group.LIBREBOOX;
            case "custom": return Group.CUSTOM;
            case "not_filtered": return Group.NOT_FILTERED;
            case "info": return Group.INFO;
            default: break;
        }
        // An older libreboox sends no group: warnings and failures are problems, the rest by its route.
        String state = line.optString("state");
        if ("warn".equals(state) || "fail".equals(state)) return Group.PROBLEM;
        boolean ok = "ok".equals(state);
        switch (line.optString("via")) {
            case "cluster entry": return ok ? Group.LIBREBOOX : Group.INFO;
            case "block list":
                if (!ok) return Group.INFO;
                return line.optString("result").contains("libreboox") ? Group.LIBREBOOX : Group.BLOCKED;
            case "not listed": return Group.NOT_FILTERED;
            default: return Group.INFO;
        }
    }

    /** "index1.boox.com reachable (47.88.4.191)": host and what was measured. */
    private static String problem(String item, String result) {
        if (result.equals("open")) return item + " reachable";
        if (result.startsWith("open (")) return item + " reachable" + result.substring(4);
        return result.isEmpty() ? item : item + " " + result;
    }

    /** The last page index that exists for this many entries (0 for none). */
    static int lastPage(int count, int size) { return count <= 0 ? 0 : (count - 1) / size; }

    /** One page of entries; a page number beyond the end (a shorter list after a new check) shows the last page. */
    static <T> List<T> page(List<T> entries, int page, int size) {
        int p = Math.max(0, Math.min(page, lastPage(entries.size(), size)));
        return entries.subList(Math.min(p * size, entries.size()), Math.min(entries.size(), p * size + size));
    }

    boolean allGood() { return problems.isEmpty() && !serverSaysProblems; }
    List<String> problems() { return problems; }
    Map<Group, List<Entry>> sections() { return sections; }
    long checkedAt() { return checkedAt; }
}
