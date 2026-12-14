# Changelog

All notable changes are recorded here, following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
The companion ships only inside libreboox's release bundle; its version is the app's `versionName`.

## [Unreleased]

## [0.2.0] - 2026-12-14

### Added
- **Troubleshooting, Check connections**: looks up every host libreboox's reference lists and opens a TCP connection to port 443 without sending anything, reads the server entry the tablet uses and its time, captive-portal and Private DNS settings, and sends the facts to libreboox (`GET`/`POST /api/v1/companion/reference`, `probe`). Shows libreboox's judgement row by row, with how each is set. Needs a libreboox with those routes.

## [0.1.0] - 2026-12-12

### Added
- First release as libreboox Companion, derived from AragonitePowerSync (see NOTICE).
- Points the tablet's vendor-cloud settings at the owner's libreboox server; enrollment, status and Return to stock.
- Shell-only provisioning provider for libreboox's USB setup: the enrollment code arrives over USB, never typed on the tablet and never baked into the APK.
- Switches USB debugging off in the boot after setup finishes.
- Own launcher icon.
