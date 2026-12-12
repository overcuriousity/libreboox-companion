package dev.overcuriousity.quire.companion;

/** The firmware switch, on the device only: the app's saved choice first, then the device. */
final class PrivacySwitch {
    interface Device { void apply(boolean allowed) throws Exception; }
    /** The app's persisted choice; saved before the device step so a crash never leaves it behind. */
    interface Store {
        boolean get() throws Exception;
        void set(boolean allowed) throws Exception;
    }

    private PrivacySwitch() {}

    /** The saved choice, then the device. If the device step fails, the saved choice is put back
     * to the previous value (best effort) and the original error rethrown. */
    static void setFirmware(boolean allowed, Store store, Device device) throws Exception {
        boolean previous = store.get();
        store.set(allowed);
        try {
            device.apply(allowed);
        } catch (Exception e) {
            try {
                store.set(previous);
            } catch (Exception restore) {
                e.addSuppressed(restore);
            }
            throw e;
        }
    }
}
