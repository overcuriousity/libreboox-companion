package dev.overcuriousity.libreboox.companion;

import android.content.pm.PackageManager;
import java.util.HashSet;
import java.util.Set;

/** The old PowerSync app rewrites the same BOOX cluster settings, so the two must not coexist. */
final class ConflictCheck {
    /** Package names are declared in the manifest's queries, which is what makes the lookup visible. */
    static final String[] CONFLICTING = {"dev.aragonite.powersync.client", "dev.aragonite.powersync"};
    private ConflictCheck() {}

    /** The first installed conflicting package, or null. */
    static String blocking(Set<String> installed) {
        for (String name : CONFLICTING) if (installed.contains(name)) return name;
        return null;
    }

    // A disabled but still installed PowerSync blocks too, on purpose: it can be re-enabled at any time.
    static Set<String> installed(PackageManager pm) {
        Set<String> found = new HashSet<>();
        for (String name : CONFLICTING) {
            try {
                if (android.os.Build.VERSION.SDK_INT >= 33) pm.getPackageInfo(name, PackageManager.PackageInfoFlags.of(0));
                else pm.getPackageInfo(name, 0);
                found.add(name);
            }
            catch (PackageManager.NameNotFoundException notInstalled) { }
        }
        return found;
    }

    static void require(PackageManager pm) throws UserError {
        if (blocking(installed(pm)) != null) throw new UserError(R.string.error_uninstall_powersync);
    }
}
