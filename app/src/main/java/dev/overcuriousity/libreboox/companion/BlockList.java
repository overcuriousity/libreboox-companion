package dev.overcuriousity.libreboox.companion;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/** libreboox's block list as the companion shows, copies and saves it. */
final class BlockList {
    private static final Pattern HOST = Pattern.compile("[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,62}[a-z0-9])?)+");

    private BlockList() {}

    /** The host names of the served list; comments, blank lines and anything not a host name are dropped. */
    static List<String> parse(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String h = line.trim().toLowerCase(java.util.Locale.ROOT);
            if (h.isEmpty() || h.startsWith("#") || h.length() > 253 || !HOST.matcher(h).matches()) continue;
            if (!out.contains(h)) out.add(h);
        }
        return out;
    }

    /** One host per line, as /blocklist.txt serves it, ending with a line feed. */
    static String text(List<String> hosts) {
        StringBuilder b = new StringBuilder();
        for (String h : hosts) b.append(h).append('\n');
        return b.toString();
    }
}
