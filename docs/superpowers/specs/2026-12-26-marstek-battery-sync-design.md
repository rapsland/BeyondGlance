# Marstek Battery-Saving Watch Sync Design

**Date:** 2026-12-26  
**Status:** Draft (awaiting user approval)  
**Scope:** Small change (`android-companion/` only; watch apps untouched)

## Intent & Why
The user checks the Marstek watch app roughly 2–3 times per day only to glance at the rough SoC. Solar/battery telemetry changes slowly, so continuous 3-second `P2P.DATA` presence probing (~28,000 requests/day per app) wastes watch and phone battery without meaningful UX benefit.

## Goals, Non-Goals & Anti-Goals
- **Goals:**
  - Eliminate continuous 3-second `P2P.DATA` polling for Marstek (0 idle probes).
  - Reuse the existing `marstekSyncIntervalMinutes` setting with user-selectable options from **0.5 h (30 min) to 24 h (1440 min)** (plus Manual = `0`).
  - On each scheduled tick (outside quiet hours), refresh Marstek data from `MarstekBeyond` and push it to the watch with `allowWake = true` so the value is actually stored on the GT 2 Pro.
  - Keep manual "Sync now" working immediately with `allowWake = true`.
  - Check Marstek installation status properly using `resolveFullWatchPackageName` so an uninstalled app is never polled/pushed.
- **Non-Goals:**
  - Changing the Libre watch app's sync behavior in this change.
  - Rewriting Health delta-sync in this change (can be done as a separate follow-up after measuring battery impact).
- **Anti-Goals:**
  - Do not send `P2P.PING` more often than the user's chosen interval (never in a fast loop).
  - Do not send waking pushes during quiet hours.

## Approaches Considered
1. **Adaptive idle polling (10–15 s + burst to 3 s on `0x09/0x0F`):** Still sends thousands of probes per day and adds complexity for a use case where 1-hour-old data is fine.
2. **Hourly/configurable scheduled push with `allowWake = true` and NO 3-s polling (Selected):** Zero idle probes; user explicitly chooses `0.5 h – 24 h` (e.g. `30 min`, `1 h`, `2 h`, `4 h`, `8 h`, `12 h`, `24 h`, or `Manual`). Trade-off: the Marstek watch app briefly opens on the watch screen once per interval (skipped during quiet hours).
3. **Cache-only + manual push from phone:** Zero traffic, but requires pulling out the phone before checking the watch.

## Design (Short)
- **`HuaweiBleManager.kt`:**
  - Remove Marstek from `checkOpenWatchAppsOnce()` (0 background `P2P.DATA` probes for Marstek).
  - Keep `startWatchAppPresenceLoop()` running **only** for Libre if `libreAppEnabled && isLibreInstalled`.
  - In `startPeriodicSourceRefreshLoop()`: when `marstekAppEnabled && marstekSyncIntervalMinutes > 0` and the interval has elapsed (and not in quiet hours), call `requestMarstekRefresh(forceNetwork = true)` and `scheduleFallbackPushIfNoUpdate(MARSTEK_WATCH_PACKAGE, now, allowWake = true, delayMs = 6_000L)`.
  - Ensure `ExternalDataReceiver` pushes incoming Marstek data on a scheduled refresh with `allowWake = true` when a scheduled Marstek wake-sync is pending (within a short window, e.g. 20 s), while keeping normal background broadcasts silent.
  - Add lightweight counters (in-memory + log summary on request) for Marstek/Libre probes, pushes, and timeouts.
- **`HubStore.kt` / `DeviceScreens.kt`:**
  - Set default `marstekSyncIntervalMinutes` to `60` (1 h) for new installs while keeping existing saved preferences valid (`0`, `30..1440`).
  - Expose UI chips in **Gerät → Libre & Marstek Watch-Apps** for: **Manuell**, **0,5 h**, **1 h**, **2 h**, **4 h**, **8 h**, **12 h**, **24 h** (all mapped to minutes: `0, 30, 60, 120, 240, 480, 720, 1440`).
  - Respect existing quiet-hours configuration before issuing scheduled wake-pushes.
- **What's left to the builder:**
  - Reuse existing `isQuietHoursNow` helper (if present) or add a tiny helper matching `HubState` quiet-hours fields.
  - Bump `android-companion/version.properties` (`1.19.4` → `1.20.0`, minor feature/behavior change).
