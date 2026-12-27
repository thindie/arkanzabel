# Changelog

All notable changes to this project are documented in this file. The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and this file adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

### Added

- Anti-DPI: Evasive mode. The preference `PREF_ANTI_DPI_EVASIVE` enables the Xray freedom fragment outbound without the expert fragment toggle, and `populateTlsSettings` falls back to a browser uTLS fingerprint when a profile carries none. MMKV runs in `MULTI_PROCESS_MODE`, so the daemon measures profiles under the mode the tunnel will actually use.
- Anti-DPI: New "Block bypass" section in Settings with the "Усиленно хитрить" toggle. Flipping it drops the measured-delay caches and re-launches the sweep under the shared `PING_KEY`, so a stored delay always describes the mode the tunnel uses. `ToggleRow` gained a `loading` parameter and shows an inline spinner while the sweep runs.
- Anti-DPI: Versioned fragment strategy catalogue in `app/src/main/assets/anti_dpi_strategies.json`. Fragment tuning moves from one hardcoded combination to named strategy rows. A missing or malformed asset falls back to the builtin default row, so a bad release asset cannot take the tunnel down.
- Anti-DPI: `sweepAntiDpiStrategy` clones one profile per catalogue row, measures each clone through the existing ephemeral-core measure path, and stamps the winner into the profile JSON itself. Probe ranking lives in pure functions over latency samples, so the sweep is reviewable without a device.
- Anti-DPI: A debug-only broadcast receiver triggers a sweep over one profile.
- Home: Automatic profile balancing. `ProfileBalanceWorker` runs every 15 minutes as unique periodic work, and `rebalance()` switches the active profile only when a candidate clears both the absolute and the percentage advantage. This stops flapping between near-equal servers.
- Settings: Auto-balance toggle. Turning it on first shows an experimental-feature warning dialog about background latency sweeps draining the battery. The toggle is off by default.
- Settings: Source-fallback sub-toggle, rendered only while auto-balance itself is on.
- Home: Cross-source fallback for exhausted profile pools. When the whole active pool is dead, the sweep probes the other built-in sources of the same routing policy and hot-switches to the fastest reachable server. Custom sources are left alone, and candidate measurements stay out of the measured cache so a not-yet-active source cannot leak into the UI.
- Updates: A tap on the update prompt enqueues the APK into the system `DownloadManager` instead of opening the release page. Progress is reported from the download notification, and no storage permission is needed.
- FAQ: A tap-to-download row for the latest build, so a user who missed the transient snack can still update.

- Home: Rebalance banner on the home screen, with screen previews for its states.
- Auto-balance: Reactive rebalance state published to the UI, so the banner and connect controls follow the sweep instead of polling.
- Source: Mirror fallback for built-in presets; the mirror index is kept in a `MutableStateFlow` so preset resolution stays reactive.
- Version: Latest version resolved from GitHub releases instead of a hardcoded check.

### Changed
- Auto-balance: Rebalance is guarded on the real VPN state, and balance work is scheduled only while a network is available.
- Balancer: Active profile and session state are restored before a rebalance, so a switch keeps the current session intact.


- Anti-DPI: Fragment parameters move out of `OutboundConfigStep` into the `AntiDpiStrategy` model. Expert preferences now override the default field by field, and default behaviour stays unchanged.
- Anti-DPI: The config builder resolves a strategy per profile instead of always emitting the default one. Expert preferences win outright, then a catalogue id stamped on the profile, then evasive mode rotates the shipped catalogue deterministically per profile.
- Anti-DPI: The evasive fingerprint rotates mainstream uTLS hellos per profile instead of sharing one fleet-wide fingerprint. A murmur3 finalizer mixes the seed bits before the remainder, because `String.hashCode` collides modulo the rotation size on structured seeds such as `subscription-N|server-N`. A provider-provided fingerprint is never overridden.
- Anti-DPI: A strategy id stamped by the sweep applies on ordinary connects, independently of the global fragment toggle. Proxy chaining stays skipped whenever the fragment owns the dial.
- Core: `isRunning(key)` becomes a plain cold flow over the jobs `StateFlow`, so a late subscriber replays the current value. `launchGlobal(key)` returns the `Job` when the key is free and `null` when it is busy, with an identity check so a completed job never clears a newer one.
- Core: Log dispatch is restored to registered sinks.
- Home: The FAB and the connect controls are blocked while a balance sweep runs, so a manual action cannot race the automatic switch.
- Settings: The source fallback row expands and fades in on `AnimatedVisibility` instead of appearing abruptly behind a bare conditional.

### Fixed

- App: The balance worker decoded `PREF_AUTO_BALANCE_ENABLED` as a String while the `Setting` writes a Boolean. MMKV refuses cross-type reads, so the scheduled sweep silently never started.
- Anti-DPI: An unreachable stored-profile endpoint no longer discards the sweep winner. The source cache is stamped first, so a dead storage backend only costs persistence.

### Removed
- Storage: Local saved profiles, autosave and WebDAV profile storage removed, along with dead MMKV keys and storage helpers.
- Engine: Dead `Save`, mode, bypass and legacy code, the unused `BootReceiver`, the Logging tab MVI and a stale VLESS security test removed.
- WebDAV: Legacy strings and constants removed.


- Anti-DPI: The dead `updateOutboundFragment` wrapper.
- Docs: Stale anti-DPI audit and research notes, and the `ProfilePingManager` trace that described a class which no longer exists.

### Build / CI

- Release: Publishes the fixed `Arkanzabel-latest.apk` alias next to the tag-named asset. The `releases/latest/download/<asset>` form the in-app updater relies on needs an asset name that never changes between releases.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.2.0...HEAD

## [v1.2.0] - 2026-10-15

### Added

- Settings: New "Performance" section with stepper rows for configuring parallel ping count and ASAP series size.
- Profiles: In-progress ping UI, including a cancel control to stop an active profile ping job.
- Profiles: Profile text and icon color change based on ping state.
- UIKit: `tintColor` option added to `SentenceRowIcon`.

### Changed

- Home: Concurrent ephemeral-core ping measurement for faster results.
- Home: VPN warm-up before connect, using a measured-profiles cache key.
- Profiles: Next-best selection and latency checks moved into the profile-based flow and repository.
- UIKit: `SentenceRow` redesigned to a slot-based API.
- ApplicationScope: Live log sink subscription disabled.

### Fixed

- Home: "Next Best" no longer selects unreachable servers.

### Build / CI

- Debug builds now use a separate application id.
- Release CI pipeline hardened: dynamic `apksigner` discovery and modern `--ks-pass pass:...` flag format.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.1.0...v1.2.0

## [v1.1.0] - 2026-09-28

### Added

- Home: Next-best profile switching with a seeking indicator and a localized snack.
- Home: VPN errors are surfaced as snackbar messages, and the connected profile is cleared on error.
- Core: Configurable duration for `Snack` UI events, previously a fixed 2s.

### Changed

- Home: The update-available snack is debounced by 3s, shown exactly once when the flag flips, and auto-dismisses after 6s. The release link now points to the GitHub releases page.
- Core: Remote version check cache TTL reduced from 7 days to 10 minutes, so update prompts appear much faster.
- Engine: Daemon and main messaging migrated to type-aware broadcast transport.
- Engine: Typed extras in IPC mappers, new `SaveProfile` event, core event and state model.

### Removed

- Trimmed unused `ConnectionProfileRepository` API and dropped dead code across v2ray-engine.
- Centralized daemon event collection, with process-specific init in `Application.onCreate`.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.8...v1.1.0

## [v1.0.8] - 2026-09-16

### Fixed

- CI: Use the modern `apksigner` flag format `--ks-pass pass:...`.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.6...v1.0.8

## [v1.0.6] - 2026-09-16

### Fixed

- CI: Find `apksigner` dynamically instead of a hardcoded build-tools version.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.5...v1.0.6

## [v1.0.5] - 2026-09-16

### Fixed

- CI: Release pipeline fixes.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.4...v1.0.5

## [v1.0.4] - 2026-09-16

### Fixed

- CI: Install Android SDK packages step.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.3...v1.0.4

## [v1.0.3] - 2026-09-16

### Fixed

- CI: Install Android SDK packages step.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.2...v1.0.3

## [v1.0.2] - 2026-09-16

### Fixed

- CI: Install Android SDK packages step.

**Full Changelog**: https://github.com/thindie/arkanzabel/compare/v1.0.1...v1.0.2

## [v1.0.1] - 2026-09-16

First feature freeze. Home connect flow cleanup, bottom navigation pattern, and the project README.

**Full Changelog**: https://github.com/thindie/arkanzabel/commits/v1.0.1