package dev.overcuriousity.libreboox.companion;

import org.junit.Test;
import java.util.Set;
import static org.junit.Assert.*;

public class ConflictCheckTest {
    @Test public void none_installed_is_null() {
        assertNull(ConflictCheck.blocking(Set.of()));
        assertNull(ConflictCheck.blocking(Set.of("com.onyx.android.ksync", "com.example.other")));
    }
    @Test public void powersync_client_blocks() {
        assertEquals("dev.aragonite.powersync.client", ConflictCheck.blocking(Set.of("dev.aragonite.powersync.client", "com.example.other")));
    }
    @Test public void probe_app_blocks() {
        assertEquals("dev.aragonite.powersync", ConflictCheck.blocking(Set.of("dev.aragonite.powersync")));
    }
}
