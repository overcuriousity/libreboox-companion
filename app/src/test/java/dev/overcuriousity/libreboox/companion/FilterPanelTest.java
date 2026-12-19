package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class FilterPanelTest {
    @Test public void buttonSaysWhatItWillDo() {
        assertEquals(FilterPanel.Action.TURN_ON, FilterPanel.action(FilterState.Kind.OFF));
        assertEquals(FilterPanel.Action.TURN_ON, FilterPanel.action(FilterState.Kind.NO_LIST));
        assertEquals(FilterPanel.Action.TURN_OFF, FilterPanel.action(FilterState.Kind.ON));
        assertEquals(FilterPanel.Action.TURN_OFF, FilterPanel.action(FilterState.Kind.STARTING));
        // Paused: never a button that would take the other VPN's slot.
        assertEquals(FilterPanel.Action.TURN_OFF, FilterPanel.action(FilterState.Kind.PAUSED_OTHER_VPN));
        assertEquals(FilterPanel.Action.ALLOW, FilterPanel.action(FilterState.Kind.NOT_ALLOWED));
    }

    @Test public void blockedOnlyWhileOn() {
        for (FilterState.Kind k : FilterState.Kind.values()) {
            FilterPanel.Count expected = k == FilterState.Kind.ON ? FilterPanel.Count.BLOCKED
                : k == FilterState.Kind.NO_LIST ? FilterPanel.Count.NONE : FilterPanel.Count.ON_THE_LIST;
            assertEquals(k.toString(), expected, FilterPanel.count(k, 39));
        }
        assertEquals(FilterPanel.Count.NONE, FilterPanel.count(FilterState.Kind.OFF, 0));
        assertEquals(FilterPanel.Count.NONE, FilterPanel.count(FilterState.Kind.NO_LIST, 39));
    }

    @Test public void englishStatusLines() {
        assertEquals("BOOX filter: off", FilterPanel.status(FilterState.Kind.OFF, 39));
        assertEquals("BOOX filter: on — 39 hosts blocked", FilterPanel.status(FilterState.Kind.ON, 39));
        assertEquals("BOOX filter: on — 1 host blocked", FilterPanel.status(FilterState.Kind.ON, 1));
        assertEquals("BOOX filter: starting…", FilterPanel.status(FilterState.Kind.STARTING, 39));
        assertEquals("BOOX filter: paused — another VPN is active", FilterPanel.status(FilterState.Kind.PAUSED_OTHER_VPN, 39));
        assertEquals("BOOX filter: needs Android's permission", FilterPanel.status(FilterState.Kind.NOT_ALLOWED, 39));
        assertEquals("BOOX filter: no block list yet", FilterPanel.status(FilterState.Kind.NO_LIST, 0));
    }

    @Test public void englishCountLines() {
        assertEquals("39 hosts on the list", FilterPanel.countLine(FilterState.Kind.OFF, 39));
        assertEquals("1 host on the list", FilterPanel.countLine(FilterState.Kind.PAUSED_OTHER_VPN, 1));
        assertEquals("39 hosts blocked", FilterPanel.countLine(FilterState.Kind.ON, 39));
        assertEquals(null, FilterPanel.countLine(FilterState.Kind.OFF, 0));
    }
}
