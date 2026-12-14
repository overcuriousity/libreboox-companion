# libreboox Companion

Android app (Java) that points a BOOX tablet's vendor-cloud settings at the
owner's self-hosted server, libreboox. It enrolls with the server using a single-use
code, configures the stock sync service, and restores the previous configuration
offline. Derived from AragonitePowerSync (Apache-2.0); see `NOTICE`.

libreboox is an independent project, not affiliated with or endorsed by Onyx
International. BOOX is a trademark of Onyx International.

## Setup

The tablet is set up over USB from libreboox's web app (Devices, Set up tablet; Chromium over
WebUSB, or `libreboox-setup.sh` with adb in other browsers). It installs this app, grants what it
needs, enrolls it with libreboox and connects it, then switches USB debugging off after a restart.
Nothing is typed on the tablet. The companion is not uploaded: every libreboox release bundles the
release-signed APK (see Release below). Entering libreboox's address and an enrollment code in the
app still works as a fallback.

Renamed from Quire Companion (2026-12-12); no old name is accepted anywhere.

Requires Android 11 (API 30) or later.

Build and test (JDK 17):

    export JAVA_HOME=$HOME/.local/share/jdks/jdk-17.0.21.1+2 ANDROID_HOME=$HOME/Android/Sdk
    ./gradlew :app:testReleaseUnitTest :app:lintDebug
    ./gradlew :app:assembleRelease

Release signing reads `~/.local/share/libreboox-companion/signing/app.properties`
(keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it the
release APK is unsigned; use the debug variant for qualification.

## Release

The signed APK ships only inside libreboox's release bundles. On the machine that holds the
signing key, on a clean `main` whose `versionName` in `app/build.gradle.kts` is the new version
(with a higher `versionCode`):

    scripts/release.sh VERSION             # build, test, lint, verify the signature; dist/ only
    scripts/release.sh VERSION --publish   # main pushed first; the same, then the GitHub release (gh creates tag vVERSION)

It refuses an unsigned build, runs `apksigner verify --print-certs`, writes
`dist/libreboox-companion-VERSION.apk` with its SHA-256 and certificate SHA-256, and prints the
`companion.lock` to paste into the libreboox repository; libreboox's next release tag then bundles
this APK. `JAVA_HOME`, `ANDROID_HOME`, `BUILD_TOOLS` and `GRADLE_FLAGS` (e.g. `--offline`) override
the defaults. Release notes come from `CHANGELOG.md` (`## [VERSION]`) when it has a section.

Not copied from AragonitePowerSync: the diagnostic probe module, experiments,
scripts, tests, design notes and docs. Background on the native BOOX interfaces
lives in the AragonitePowerSync repository's `docs/`.

Behaviour is currently identical to PowerSync 0.6.0 apart from names and strings;
the libreboox-specific changes follow in later tasks.

Licence: Apache-2.0 (`LICENSE`).
