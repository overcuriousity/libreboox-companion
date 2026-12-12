package dev.overcuriousity.quire.companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class PrivacySwitchTest {
    private final List<String> calls = new ArrayList<>();

    private PrivacySwitch.Device device(Exception failure) {
        return allowed -> {
            calls.add("device " + allowed);
            if (failure != null) throw failure;
        };
    }

    private PrivacySwitch.Store store(boolean initial) {
        boolean[] value = {initial};
        return new PrivacySwitch.Store() {
            public boolean get() { calls.add("get " + value[0]); return value[0]; }
            public void set(boolean allowed) { value[0] = allowed; calls.add("save " + allowed); }
        };
    }

    @Test
    public void choiceIsSavedBeforeTheDevice() throws Exception {
        PrivacySwitch.setFirmware(true, store(false), device(null));
        assertEquals(List.of("get false", "save true", "device true"), calls);
    }

    @Test
    public void deviceFailureRestoresTheSavedChoice() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(false, store(true), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("get true", "save false", "device false", "save true"), calls);
    }

    @Test
    public void deviceFailureKeepsAnUnchangedChoice() {
        Exception failure = new Exception("device");
        try {
            PrivacySwitch.setFirmware(true, store(true), device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("get true", "save true", "device true", "save true"), calls);
    }

    @Test
    public void storeFailureLeavesTheDeviceUntouched() {
        Exception failure = new Exception("store");
        PrivacySwitch.Store broken = new PrivacySwitch.Store() {
            public boolean get() { calls.add("get false"); return false; }
            public void set(boolean allowed) throws Exception { calls.add("save " + allowed); throw failure; }
        };
        try {
            PrivacySwitch.setFirmware(true, broken, device(null));
            fail("expected the store failure");
        } catch (Exception e) {
            assertSame(failure, e);
        }
        assertEquals(List.of("get false", "save true"), calls);
    }

    @Test
    public void restoreFailureStillThrowsTheDeviceError() {
        Exception failure = new Exception("device");
        int[] saves = {0};
        PrivacySwitch.Store flaky = new PrivacySwitch.Store() {
            public boolean get() { calls.add("get false"); return false; }
            public void set(boolean allowed) throws Exception {
                calls.add("save " + allowed);
                if (++saves[0] > 1) throw new IllegalStateException("restore");
            }
        };
        try {
            PrivacySwitch.setFirmware(true, flaky, device(failure));
            fail("expected the device failure");
        } catch (Exception e) {
            assertSame(failure, e);
            assertEquals(1, e.getSuppressed().length);
        }
        assertEquals(List.of("get false", "save true", "device true", "save false"), calls);
    }
}
