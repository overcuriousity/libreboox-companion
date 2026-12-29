# Changelog

All notable changes are recorded here, following [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).
The companion ships only inside libreboox's release bundle; its version is the app's `versionName`.

## [Unreleased]

## [0.5.4] - 2026-12-29

### Fixed
- Names that exist only on your own network open with the BOOX filter on. The filter now passes on the Wi-Fi's search domain, so short names (`nas` for `nas.home.lan`) work, and follows it when the Wi-Fi changes. Names it does not block are looked up by Android's own resolver for that Wi-Fi, which chooses the DNS server as it does without the filter; the filter asks the network's DNS servers itself only when that resolver cannot be used. Not confirmed on a tablet yet.

## [0.5.3] - 2026-12-19

### Fixed
- Check connections is easier to read. **Sent to libreboox** lists services by name (for example "Main API (account, sync control, AI, library, telemetry)"), ✓ when the tablet's settings send it to libreboox, ⚠ "not sent to libreboox" or "could not be read on the tablet" otherwise ("not in this firmware" for the Template Hub on older firmware), and under each the BOOX hosts it replaces. Those hosts are no longer under **Not filtered (accepted)**. **Problems** names such a service the same way, never a setting name or address. Your own entries stay under **Your entries**, also when libreboox answers them.
- **Not filtered (accepted)** shows each reason once, in one short sentence, with its hosts beneath it; no addresses or measurements. The two hosts handwriting recognition calls directly stay here. With an older libreboox, which sends no reasons, the service's name heads its hosts.

## [0.5.2] - 2026-12-19

### Added
- Check connections, **Not filtered (accepted)**: every host shows, directly under it in smaller text, why it is not blocked (the reason comes from libreboox; an older libreboox shows the row's description instead). The two addresses built into the apps say that a DNS filter cannot block them.

## [0.5.1] - 2026-12-19

### Fixed
- The BOOX filter can be found and turned on: the home screen shows its status whenever the tablet is enrolled (connected or not) and one button (**Turn BOOX filter on** / **Turn BOOX filter off** / **Allow and turn on**); Check connections shows the same panel. The stock switch, which e-paper drew as a faint grey circle, is gone, and so is the one-time home hint.
- Wording: the list size reads "N hosts on the list" unless the filter is on ("N hosts blocked"); every filter text says "BOOX filter" and no longer points at a switch or a Resume button. Turned on without a stored list, it reads "on, waiting for the block list" with **Turn BOOX filter off** and **Get block list now**, and says when libreboox could not be reached.

## [0.5.0] - 2026-12-19

### Added
- DNS filter: a DNS-only VPN that answers listed names (and their subdomains) with `0.0.0.0` / `::`. Only DNS goes through the tunnel; the filter is off after USB setup and is switched on the Check connections page. The list comes from libreboox (`GET /api/v1/companion/filter`: its block list plus the owner's custom entries; older servers: public `/blocklist.txt`).
- Another VPN takes the slot: "Filter paused", resumed by itself once it is gone (at the earliest 30 s later). The filter starts by itself after a reboot unless another VPN is up. Strict Private DNS bypasses it.
- USB setup grants the VPN permission; the Resume button asks via Android's dialog otherwise. The home screen hints at the switch until it was first used.

### Changed
- Check connections is now the overview: verdict, problems by name, folded sections.
- **Unenroll** turns the filter off and deletes the list first.

## [0.4.1] - 2026-12-15

### Fixed
- A server-address update that failed or was interrupted no longer comes back after **Unenroll** and USB setup: its record is deleted when Unenroll finishes and when a new setup enrolls the tablet. Before, the app kept showing its attention screen and every USB setup asked for Unenroll again.
- Error messages no longer point at removed screens: they say what was (not) changed and point at **Unenroll** and USB setup; a missing All files access points at **Update the companion** over USB; "Revoke it on libreboox's Devices page" reads **Remove**.

### Removed
- Leftovers of the suspension removed in 0.3.0 (a suspension an older companion left behind is still ended by **Unenroll**; one it left half-way now finishes as an ordinary Unenroll), the unused error-body reader, the `Accept-Language` header (libreboox answers the companion in English), and package queries for `com.onyx` and the notes app (the notes provider stays declared).

## [0.4.0] - 2026-12-14

### Added
- The home screen shows "Notebooks on this tablet: n", counted from the notes app (notebooks in its trash left out; "unknown" when the notes app cannot be read). The app sends libreboox the number of notebooks and folders, never titles or content, when it opens and with **Check connections** (`POST /api/v1/companion/notes`), so libreboox's Integrations overview can compare them with what it holds. An older libreboox without that route is simply not told.

### Changed
- The app is called **libreboox** on the tablet (was libreboox Companion); messages say "this app".
- Made for the e-paper screen: all text black on white, larger type, full-width buttons at least 64 dp tall with a thick outline, shown inverted while pressed and dashed while unavailable; **Unenroll** sits apart from the other buttons. No shadows, ripples, dimming or window animations.
- Running USB setup again on a tablet with a failed, unfinished or suspended connection no longer counts as "already connected": the setup page is told to have the owner press **Unenroll** first. Only a tablet that is connected to that libreboox, matches it and is still known there counts as set up.
- When libreboox has removed the tablet, the app says so ("libreboox no longer knows this tablet") instead of "Server returned HTTP 401", and offers **Unenroll**; Unenroll then no longer warns that libreboox did not confirm forgetting the tablet.
- An Unenroll that restored the BOOX settings but could not sign the previous BOOX account back in now says exactly that, counts as unenrolled, and the tablet can be set up again over USB right away.
- A failed USB setup's reason now shows when the app is first opened, also after a restart.
- Messages no longer point at Troubleshooting, Refresh, Return to previous server or enrollment codes; they point at Unenroll and USB setup.
- The home screen says when USB debugging is on and nothing will switch it off (for example after a setup that failed before it finished).
- A tablet with PowerSync installed is refused with its own reason, before anything is checked or changed.

## [0.3.0] - 2026-12-14

### Added
- **Check connections** shows libreboox's block list with **Copy** and **Save as file**.

### Changed
- Three things only: status, **Check connections** and **Unenroll** (was Return to previous server). Refreshing the status, applying the server's endpoint changes and finishing an interrupted connection happen on their own when the app opens.
- Unenroll also finishes a suspension an older companion left behind.
- The time server and connectivity check stay as BOOX set them: the BOOX launcher writes both back on every start, so the companion leaves them alone. A `settings` object from an older libreboox is ignored.

### Removed
- Suspension (temporary return for BOOX Feedback), the on-tablet server and code form (setup is USB only), Troubleshooting with its buttons (refresh, check for updates, restart library sync, server recovery status, open BOOX settings, technical details), Enable sync, Grant access, Open libreboox.
- The provider's `record-get` and `record-put` methods: libreboox no longer has USB Undo or a setup record.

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
