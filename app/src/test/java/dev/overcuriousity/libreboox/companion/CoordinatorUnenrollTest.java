package dev.overcuriousity.libreboox.companion;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class CoordinatorUnenrollTest {
    @Test public void unenrollStopsFilterFirst() throws Exception {
        List<String> calls = new ArrayList<>();
        Coordinator.unenrollInOrder(() -> calls.add("filter off"), () -> calls.add("delete list"), () -> calls.add("restore"));
        assertEquals(List.of("filter off", "delete list", "restore"), calls);
    }

    @Test public void filterCleanupFailuresNeverBlockTheRestore() throws Exception {
        List<String> calls = new ArrayList<>();
        Coordinator.unenrollInOrder(
            () -> { calls.add("filter off"); throw new java.io.IOException("disk"); },
            () -> { calls.add("delete list"); throw new IllegalStateException("gone"); },
            () -> calls.add("restore"));
        assertEquals(List.of("filter off", "delete list", "restore"), calls);
    }

    @Test public void aFailedRestoreStillFails() {
        try {
            Coordinator.unenrollInOrder(() -> { }, () -> { }, () -> { throw new java.io.IOException("native"); });
            fail();
        } catch (Exception expected) {
            assertEquals("native", expected.getMessage());
        }
    }
}
