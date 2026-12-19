# AGENTS.md

libreboox Companion (shown as "libreboox" on the tablet) is an Android app (Java, Android Views) that points a BOOX tablet's vendor-cloud settings at the owner's self-hosted server libreboox. It is derived from AragonitePowerSync.

## Rules

This app follows the overcuriousity dev manifest **v2026.11.3**:
https://github.com/overcuriousity/overcuriousity-dev-manifest/tree/v2026.11.3/manifest

- Language: java (Android). Kind: android app (no web, tui or cli).
- Profile: not applicable (no web UI).
- Read the manifest files in number order before changing UI, security or ops.
- Before declaring work done, run `manifest/99-review-checklist.md`.
- Never commit agent working files (`.superpowers/`, `.claude/`).

## Layout

- `app/` the single Gradle module `:app`; package `dev.overcuriousity.libreboox.companion`.
- `scripts/release.sh` the release script (see Commands).
- `ConnectionProbe.java`: Check connections (DNS lookup and a bare TCP connect per host libreboox names, the active cluster entry flattened as `part.key`); libreboox judges the facts; `Overview.java` turns its rows (and the filter's state) into the Check connections overview: problems by name and the folded sections.
- DNS filter: `DnsFilterService.java` (the DNS-only VpnService), `FilterControl.java` / `FilterState.java` / `ResumePolicy.java` (switch, boot start, taking turns with another VPN), `FilterList.java` (the stored list), `DnsMessage.java` / `IpPacket.java` / `DnsForwarder.java` / `UpstreamDns.java` (packets, answers, forwarding to the network's DNS).
- `NoteCount.java`: counts notebooks (`type` 1) and folders (`type` 0) outside the trash (`status` 1) from the notes app's exported provider (`content://com.onyx.android.sdk.note.ContentProvider/NoteModel`, columns `type` and `status` only); the numbers go to libreboox (`POST notes`) on every open and with Check connections, best effort.
- `TransitionController.java`: connect (USB setup's provision), endpoint updates (journal `endpoint-update`, deleted when a new enrollment starts and when Unenroll finishes) and Unenroll (`restore`: the native return; a suspension an older companion left is ended by `endSuspension`, one it left half-way finishes as an ordinary return). Error texts point only at Unenroll and USB setup.
- `app/src/main/res/values/strings.xml` source strings; every other `values-<locale>` folder must cover every string (lint enforces it).

## Commands

- `JAVA_HOME=$HOME/.local/share/jdks/jdk-17.0.21.1+2 ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:testReleaseUnitTest :app:lintDebug`
- Release: `scripts/release.sh VERSION [--publish]` (POSIX sh; VERSION must be `versionName`; runs `:app:testReleaseUnitTest :app:lintRelease :app:assembleRelease`, refuses an unsigned APK, `apksigner verify --print-certs`, package and version via `aapt2` (required), writes `dist/`; `--publish` needs main == origin/main, a signed-in gh and no existing tag, and lets `gh release create --target HEAD` make the tag, prints libreboox's `companion.lock`). Signing is read from `~/.local/share/libreboox-companion/signing/app.properties`; without that file the release variant is unsigned and the script stops. Agents never create the key; they may run `--publish` on the owner's machine, where the key is (owner, 2026-12-15).
- The APK is distributed only inside libreboox's release bundles: libreboox's `companion.lock` pins this repository's GitHub release asset (version, URL, SHA-256, certificate SHA-256).
- CI (`.github/workflows/ci.yml`) runs tests, lint and a debug build only. There is no release workflow: release signing stays on the owner's machine.
- `shellcheck scripts/release.sh`

## Deviations

| Rule | Deviation | Why | Status |
|---|---|---|---|
| Stack and `[web]` rules | Java/Android Views; the manifest's web rules do not apply | The app is a native Android client, not a served web app | accepted |
