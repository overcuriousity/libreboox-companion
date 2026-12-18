package dev.overcuriousity.libreboox.companion;

import android.app.job.JobParameters;
import android.app.job.JobService;
import android.util.Log;

/**
 * Runs once this app's default network is no longer a VPN (scheduled by {@link FilterControl}
 * after another VPN took the slot) and starts the filter again if the switch is still on. Runs in
 * a fresh process too; a switch-off cancels it.
 */
public final class FilterResumeJob extends JobService {
    private static final long WAIT_MS = 15_000L;

    @Override public boolean onStartJob(JobParameters params) {
        new Thread(() -> {
            try {
                FilterControl.apply(getApplicationContext(), true);
                FilterState s = FilterControl.state(this);
                long until = System.currentTimeMillis() + WAIT_MS;
                // Keep the process for the start; the tunnel then holds it on its own.
                while (s.kind() == FilterState.Kind.STARTING && System.currentTimeMillis() < until) Thread.sleep(250);
            } catch (Exception e) {
                Log.w("librebooxFilter", "resume failed: " + e.getClass().getSimpleName());
            } finally {
                jobFinished(params, false);
            }
        }, "filter-resume").start();
        return true;
    }

    @Override public boolean onStopJob(JobParameters params) { return false; }
}
