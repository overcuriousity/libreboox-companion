package dev.overcuriousity.libreboox.companion;

import org.junit.Test;
import static org.junit.Assert.*;

public class ConflictGateTest {
    private static final class Refusing implements TransitionController.Guard {
        int calls;
        public void check() throws Exception { calls++; throw new UserError(R.string.error_uninstall_powersync); }
    }
    private interface Call { void run(TransitionController c) throws Exception; }
    private static void refuses(Call call) throws Exception {
        Refusing g = new Refusing();
        try { call.run(new TransitionController(g)); fail("not gated"); }
        catch (UserError e) { assertEquals(R.string.error_uninstall_powersync, e.message); }
        assertEquals(1, g.calls);
    }
    private static void notGated(Call call) {
        Refusing g = new Refusing();
        try { call.run(new TransitionController(g)); } catch (Throwable ignored) { }
        assertEquals(0, g.calls);
    }
    @Test public void gated_methods_refuse() throws Exception {
        refuses(TransitionController::connect);
        refuses(TransitionController::resumeConnection);
        refuses(TransitionController::resumeFromSuspension);
        refuses(TransitionController::applyEndpointUpdate);
        refuses(TransitionController::enableSync);
        refuses(c -> c.enroll("https://libreboox.test", "CODE"));
        refuses(c -> c.enrollProvisioned("https://libreboox.test", "CODE"));
    }
    private static TransitionController open() { return new TransitionController(() -> { }); }
    private static void refusesAs(int message, Call call) throws Exception {
        try { call.run(open()); fail("not refused"); } catch (UserError e) { assertEquals(message, e.message); }
    }
    // The provisioned path re-checks the address itself, before any state or network is touched.
    @Test public void provisioned_enroll_checks_the_address_first() throws Exception {
        refusesAs(R.string.error_use_an_https_server_address_without_a, c -> c.enrollProvisioned("http://libreboox.test", "CODE"));
        refusesAs(R.string.error_server_points_at_boox, c -> c.enrollProvisioned("https://send2boox.com", "CODE"));
        refusesAs(R.string.error_enter_code, c -> c.enrollProvisioned("https://libreboox.test", " "));
    }
    @Test public void return_paths_are_never_gated() {
        notGated(TransitionController::restore);
        notGated(TransitionController::suspend);
        notGated(TransitionController::endSuspension);
        notGated(TransitionController::endpointPlan);
    }
}
