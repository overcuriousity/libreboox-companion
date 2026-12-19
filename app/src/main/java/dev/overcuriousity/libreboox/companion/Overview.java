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
 *
 * <p>Blocked and Your entries list hosts. Sent to libreboox lists services (a row's label) with the
 * hosts they replace; Not filtered (accepted) lists each reason once with its hosts. Neither shows
 * cluster field names, addresses or measurements.
 */
final class Overview {
    enum Group { PROBLEM, BLOCKED, LIBREBOOX, CUSTOM, NOT_FILTERED, INFO }

    /** A host and what was measured (Blocked, Your entries). */
    record Entry(String host, String result) {}

    /**
     * How a service's cluster entry stands, least to most severe: sent to libreboox (✓), not in this
     * firmware or not checked (–), could not be read on the tablet or not sent to libreboox (⚠).
     */
    enum Note { SENT, NOT_IN_FIRMWARE, UNKNOWN, UNREADABLE, NOT_SENT }

    /** A service sent to libreboox: its label, how its cluster entry stands, the hosts it replaces. */
    record Service(String label, Note note, List<String> replaces) {}

    /** One reason a host is accepted, and the hosts it applies to. */
    record Accepted(String why, List<String> hosts) {}

    /** The reason for the addresses built into the apps; the page shows it localised. */
    static final String NOT_MEASURABLE_WHY = "Fixed addresses that a name filter can't block. Normal builds don't seem to use them.";

    private final long checkedAt;
    private final boolean serverSaysProblems;
    private final List<String> problems;
    private final Map<Group, List<Entry>> sections;
    private final List<Service> services;
    private final List<Accepted> accepted;

    private Overview(long checkedAt, boolean serverSaysProblems, List<String> problems, Map<Group, List<Entry>> sections,
                     List<Service> services, List<Accepted> accepted) {
        this.checkedAt = checkedAt;
        this.serverSaysProblems = serverSaysProblems;
        this.problems = Collections.unmodifiableList(problems);
        this.sections = Collections.unmodifiableMap(sections);
        this.services = Collections.unmodifiableList(services);
        this.accepted = Collections.unmodifiableList(accepted);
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

    /** The English problem line for a service whose cluster entry does not point at libreboox. */
    static String notSent(String service) { return service + ": not sent to libreboox"; }

    static Overview from(JSONObject response, FilterState.Kind kind, long checkedAt) {
        return from(response, kind, checkedAt, Overview::filterProblem, Overview::notSent);
    }

    /**
     * {@code filterText} gives the (localised) problem line for a kind, or null; {@code notSentText}
     * the line for a service whose cluster entry does not point at libreboox.
     */
    static Overview from(JSONObject response, FilterState.Kind kind, long checkedAt, Function<FilterState.Kind, String> filterText,
                         Function<String, String> notSentText) {
        List<String> problems = new ArrayList<>();
        String own = filterText.apply(kind);
        if (own != null) problems.add(own);
        Map<Group, List<Entry>> sections = new LinkedHashMap<>();
        for (Group g : new Group[] {Group.BLOCKED, Group.CUSTOM}) sections.put(g, new ArrayList<>());
        List<Service> services = new ArrayList<>();
        Map<String, List<String>> accepted = new LinkedHashMap<>();
        JSONArray rows = response == null ? null : response.optJSONArray("rows");
        for (int i = 0; rows != null && i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            JSONArray lines = row == null ? null : row.optJSONArray("lines");
            boolean cluster = false;
            Note note = Note.SENT;
            List<String> replaces = new ArrayList<>();
            for (int j = 0; lines != null && j < lines.length(); j++) {
                JSONObject l = lines.optJSONObject(j);
                if (l == null) continue;
                String item = l.optString("item"), result = l.optString("result");
                Group group = group(l);
                String via = l.optString("via");
                if ("cluster entry".equals(via)) {
                    // The row's cluster fields decide how the service stands: the worst one. A failing
                    // field is named by its service, once, never by the field or its value.
                    cluster = true;
                    Note n = note(group, result);
                    if (n == Note.NOT_SENT && note != Note.NOT_SENT) problems.add(notSentText.apply(label(row)));
                    if (n.compareTo(note) > 0) note = n;
                    continue;
                }
                // The owner's own entries stay theirs, even when libreboox's address answers them.
                if ("your entry".equals(via) && group == Group.LIBREBOOX) group = Group.CUSTOM;
                if (group == Group.LIBREBOOX) replaces.add(item);
                else if (group == Group.PROBLEM) problems.add(problem(item, result));
                else if (group == Group.NOT_FILTERED) accepted.computeIfAbsent(why(l, row), k -> new ArrayList<>()).add(item);
                else if (sections.containsKey(group)) sections.get(group).add(new Entry(item, result));
            }
            if (cluster || !replaces.isEmpty()) services.add(new Service(label(row), note, replaces));
        }
        JSONArray unmeasured = response == null ? null : response.optJSONArray("notMeasured");
        for (int i = 0; unmeasured != null && i < unmeasured.length(); i++) {
            String ip = unmeasured.optString(i, "");
            if (!ip.isEmpty()) accepted.computeIfAbsent(NOT_MEASURABLE_WHY, k -> new ArrayList<>()).add(ip);
        }
        List<Accepted> reasons = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : accepted.entrySet()) reasons.add(new Accepted(e.getKey(), List.copyOf(e.getValue())));
        boolean serverProblems = response != null && "problems".equals(response.optString("verdict"));
        return new Overview(checkedAt, serverProblems, problems, sections, services, reasons);
    }

    /** How one cluster field stands, from libreboox's group and result. */
    private static Note note(Group group, String result) {
        if (group == Group.PROBLEM) return Note.NOT_SENT;
        if (group == Group.LIBREBOOX) return Note.SENT;
        if (result.equals("unreadable")) return Note.UNREADABLE;
        if (result.startsWith("absent")) return Note.NOT_IN_FIRMWARE;
        return Note.UNKNOWN;
    }

    /** A row's name for the owner: its label (an id only if a server sent none). */
    private static String label(JSONObject row) {
        String label = row == null ? "" : row.optString("label", "").trim();
        return label.isEmpty() && row != null ? row.optString("id", "") : label;
    }

    /** Why an accepted host is not blocked: the line's own reason, or (older libreboox, no reason) its row's label. */
    private static String why(JSONObject line, JSONObject row) {
        String why = line.optString("why", "").trim();
        return why.isEmpty() ? label(row) : why;
    }

    /** Hosts as one line: "a.boox.com · b.boox.com". */
    static String joined(List<String> hosts) { return String.join(" · ", hosts); }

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
    /** Blocked and Your entries. */
    Map<Group, List<Entry>> sections() { return sections; }
    List<Service> services() { return services; }
    List<Accepted> accepted() { return accepted; }

    /** What a section's button counts: hosts, services for Sent to libreboox. */
    int count(Group group) {
        return switch (group) {
            case LIBREBOOX -> services.size();
            case NOT_FILTERED -> accepted.stream().mapToInt(a -> a.hosts().size()).sum();
            default -> sections.containsKey(group) ? sections.get(group).size() : 0;
        };
    }
    long checkedAt() { return checkedAt; }
}
