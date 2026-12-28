# libreboox Companion

Android app (Java) that points a BOOX tablet's vendor-cloud settings at the
owner's self-hosted server, libreboox. libreboox's USB setup enrolls it with the server and
connects the stock sync service; Unenroll restores the previous configuration offline.
Derived from AragonitePowerSync (Apache-2.0); see `NOTICE`.

libreboox is an independent project, not affiliated with or endorsed by Onyx
International. BOOX is a trademark of Onyx International.

## Setup

The tablet is set up over USB from libreboox's web app (Devices, Set up tablet; Chromium over
WebUSB, or `libreboox-setup.sh` with adb in other browsers). It installs this app, grants what it
needs, enrolls it with libreboox and connects it, then switches USB debugging off after a restart.
Nothing is typed on the tablet, and USB setup is the only way to enroll: the app has no address or
code form. The companion is not uploaded: every libreboox release bundles the release-signed APK
(see Release below).

Renamed from Quire Companion (2026-12-12); no old name is accepted anywhere.

Requires Android 11 (API 30) or later.

Build and test (JDK 17):

    export JAVA_HOME=$HOME/.local/share/jdks/jdk-17.0.21.1+2 ANDROID_HOME=$HOME/Android/Sdk
    ./gradlew :app:testReleaseUnitTest :app:lintDebug
    ./gradlew :app:assembleRelease

Release signing reads `~/.local/share/libreboox-companion/signing/app.properties`
(keys `storeFile`, `storePassword`, `keyAlias`, `keyPassword`). Without it the
release APK is unsigned; use the debug variant for qualification.

## DNS filter

An optional, DNS-only filter, shown in the app as the "BOOX filter". The app runs a local VpnService; only DNS lookups go through the
tunnel (no default route, never always-on or lockdown). Names on the list, and their subdomains,
get `0.0.0.0` / `::`; everything else is looked up on the network as without the filter (Android's
own resolver, the network's DNS servers and search domains). The list is
libreboox's block list plus the owner's custom entries (edited in libreboox's web app), fetched
from `GET /api/v1/companion/filter`; an older libreboox without that route gives the public
`/blocklist.txt` only.

- The filter is off after USB setup. The home screen (whenever the tablet is enrolled, connected or
  not, and whenever the filter is turned on) and the Check connections page (also the overview:
  verdict, problems by name, folded sections) show the same panel: a status line ("BOOX filter:
  off", "on — N hosts blocked", "paused — another VPN is active", ...) and one button that says what
  it does (**Turn BOOX filter on** / **Turn BOOX filter off** / **Allow and turn on**). While it is
  not on, the count reads "N hosts on the list".
- Turning it on fetches the list; offline it uses the stored list. Without a stored list the panel
  reads "BOOX filter: on, waiting for the block list" and offers **Get block list now**; the list is
  otherwise fetched only while the app is open and libreboox is reachable.
- It needs Android's VPN permission: USB setup grants it (appops `ACTIVATE_VPN`), otherwise
  Android's one-time dialog appears via **Allow and turn on** (not while another VPN is up).
- Another VPN (e.g. WireGuard) takes the slot: the panel shows "BOOX filter: paused — another VPN
  is active" and the filter turns back on by itself once that VPN is gone, at the earliest 30 s
  after it was pushed out. If the filter is pushed out and no other VPN appears (e.g. "Disconnect"
  in Android's VPN dialog), it ends off.
- It starts by itself about 8 s after a reboot, only if no other VPN is up. Force-stop leaves
  normal DNS; opening the app brings the filter back.
- Strict Private DNS bypasses the filter.
- Unenroll turns the filter off and deletes the stored list first.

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

Not copied from AragonitePowerSync: its diagnostic probe module (Check connections is this
app's own), experiments, scripts, tests, design notes and docs.

Licence: Apache-2.0 (`LICENSE`).
