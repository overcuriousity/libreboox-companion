# AGENTS.md

libreboox Companion is an Android app (Java, Android Views) that points a BOOX tablet's vendor-cloud settings at the owner's self-hosted server libreboox. It is derived from AragonitePowerSync.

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
- `app/src/main/res/values/strings.xml` source strings; every other `values-<locale>` folder must cover every string (lint enforces it).

## Commands

- `JAVA_HOME=$HOME/.local/share/jdks/jdk-17.0.21.1+2 ANDROID_HOME=$HOME/Android/Sdk ./gradlew :app:testDebugUnitTest :app:lintDebug`
- Release: `./gradlew :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease`. Signing is read from `~/.local/share/libreboox-companion/signing/app.properties`; without that file the release variant is unsigned. Agents never create the key.
- CI (`.github/workflows/ci.yml`) runs tests, lint and a debug build only. There is no release workflow: release signing stays on the owner's machine.

## Deviations

| Rule | Deviation | Why | Status |
|---|---|---|---|
| Stack and `[web]` rules | Java/Android Views; the manifest's web rules do not apply | The app is a native Android client, not a served web app | accepted |
