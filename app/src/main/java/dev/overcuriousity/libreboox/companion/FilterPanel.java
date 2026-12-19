package dev.overcuriousity.libreboox.companion;

/**
 * The BOOX filter panel on the home screen and on Check connections: one status line, the hosts
 * count, and one button that says what it will do. Pure Java; the English texts here mirror
 * strings.xml (filter_status_*, filter_hosts_*), which MainActivity shows.
 */
final class FilterPanel {
    private FilterPanel() {}

    /** What the single button does. */
    enum Action { TURN_ON, TURN_OFF, ALLOW }

    /** How the list size is worded: "blocked" only while the filter really runs. */
    enum Count { BLOCKED, ON_THE_LIST, NONE }

    /**
     * Off offers to turn on (which fetches the list); a filter that is turned on (running, starting,
     * paused or waiting for its list) offers to turn off; a paused one never offers anything that
     * would take the other VPN's slot. Missing permission asks Android (MainActivity keeps the
     * other-VPN guard).
     */
    static Action action(FilterState.Kind kind) {
        return switch (kind) {
            case OFF -> Action.TURN_ON;
            case STARTING, ON, PAUSED_OTHER_VPN, NO_LIST -> Action.TURN_OFF;
            case NOT_ALLOWED -> Action.ALLOW;
        };
    }

    /** Turned on but no list stored: a second button fetches it now. */
    static boolean offersListFetch(FilterState.Kind kind) { return kind == FilterState.Kind.NO_LIST; }

    /**
     * Whether the panel is shown: whenever this tablet is enrolled (a profile is stored), whatever
     * its connection, and whenever the filter is turned on, so it can always be seen and turned off.
     */
    static boolean shown(boolean hasProfile, FilterState.Kind kind) { return hasProfile || kind != FilterState.Kind.OFF; }

    static Count count(FilterState.Kind kind, int hosts) {
        if (hosts <= 0 || kind == FilterState.Kind.NO_LIST) return Count.NONE;
        return kind == FilterState.Kind.ON ? Count.BLOCKED : Count.ON_THE_LIST;
    }

    /** English status line (filter_status_*). */
    static String status(FilterState.Kind kind, int hosts) {
        return switch (kind) {
            case OFF -> "BOOX filter: off";
            case STARTING -> "BOOX filter: starting…";
            case ON -> "BOOX filter: on — " + hostsBlocked(hosts);
            case PAUSED_OTHER_VPN -> "BOOX filter: paused — another VPN is active";
            case NOT_ALLOWED -> "BOOX filter: needs Android's permission";
            case NO_LIST -> "BOOX filter: on, waiting for the block list";
        };
    }

    /** English count line under the status, or null when there is none (ON has it in the status). */
    static String countLine(FilterState.Kind kind, int hosts) {
        return switch (count(kind, hosts)) {
            case BLOCKED -> hostsBlocked(hosts);
            case ON_THE_LIST -> hosts + (hosts == 1 ? " host" : " hosts") + " on the list";
            case NONE -> null;
        };
    }

    private static String hostsBlocked(int hosts) { return hosts + (hosts == 1 ? " host" : " hosts") + " blocked"; }
}
