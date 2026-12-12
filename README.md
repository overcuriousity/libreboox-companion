# libreboox Companion

Android app (Java) that points a BOOX tablet's vendor-cloud settings at the
owner's self-hosted server, libreboox. It enrolls with the server using a single-use
code, configures the stock sync service, and restores the previous configuration
offline. Derived from AragonitePowerSync (Apache-2.0); see `NOTICE`.

libreboox is an independent project, not affiliated with or endorsed by Onyx
International. BOOX is a trademark of Onyx International.

Renamed from Quire Companion (2026-12-12); no old name is accepted anywhere.

Requires Android 11 (API 30) or later.

Build and test (JDK 17):

    export JAVA_HOME=$HOME/.local/share/jdks/jdk-17.0.21.1+2 ANDROID_HOME=$HOME/Android/Sdk
    ./gradlew :app:testDebugUnitTest :app:lintDebug
    ./gradlew :app:assembleRelease

Release signing reads `~/.local/share/libreboox-companion/signing/app.properties`
(keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it the
release APK is unsigned; use the debug variant for qualification.

Not copied from AragonitePowerSync: the diagnostic probe module, experiments,
scripts, tests, design notes and docs. Background on the native BOOX interfaces
lives in the AragonitePowerSync repository's `docs/`.

Behaviour is currently identical to PowerSync 0.6.0 apart from names and strings;
the libreboox-specific changes follow in later tasks.

Licence: Apache-2.0 (`LICENSE`).
