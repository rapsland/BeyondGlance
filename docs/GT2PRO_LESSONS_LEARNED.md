# GT 2 Pro & BeyondGlance Watch — Lessons Learned (LLM-Readable)

> **Purpose:** Persistent engineering knowledge base for AI coding agents and developers working on this repository. Read this before modifying `android-companion/`, `watch-app-marstek/`, `watch-app-libre/`, or signing/build scripts. Do **not** repeat the documented dead ends.

---

## 1. Environment & Current Verified State (2026-12-20)

| Component | Identifier / Path | Verified Version | Notes |
|---|---|---|---|
| **Watch** | `HUAWEI WATCH GT 2-58F` (`Latona-B19V`) | Firmware `11.2.17.6` | LiteOS 2.0, WearEngine Service `v303`, API 3, `454×454`, Type `38` (Lite Wearable) |
| **Test Phone** | Xiaomi `2311DRK48G` | ADB serial `IFD6XCNBGE9LIRTS` | No root (`ro.debuggable=0`). Ignore `015d3c267d0c220a` (Nexus 7). |
| **Android Companion** | `de.rapsland.huaweiwatch` (`android-companion/`) | **`v1.16.2`** (`version.properties`) | Paired directly over BT Classic SPP (no Huawei Health required). |
| **Marstek Watch App** | `de.rapsland.beyondglance.marstek` (`watch-app-marstek/`) | **`v1.3.3`** (code `1000303`) | Bundled at `android-companion/app/src/main/assets/Marstek.bin` (`166,075 B`). **32 chars** (>30-char LiteOS buffer!). |
| **Libre Watch App** | `de.rapsland.beyondglance.libre` (`watch-app-libre/`) | **`v1.0.1`** (code `1000001`) | Bundled at `android-companion/app/src/main/assets/Libre.bin` (`159,595 B`). **30 chars** (exact fit for LiteOS buffer). |
| **Legacy Watch App** | `watch-app/` | DO NOT MODIFY | Legacy combined app; keep untouched unless explicitly asked. |
| **Signing Profiles** | `signing/profiles/*.p7b` | Valid until **`2027-01-02`** | Huawei debug `.cer` and `.p7b` expire after **14 days**. |

---

## 2. Hard Product Constraints (NEVER Violate)

1. **NO notification spam** on the watch (never push periodic status notifications to trigger wakeups).
2. **NO unprompted watch-app auto-launches** (never send `P2P.Kind.PING` from background loops or receivers).
3. **NO requiring the user to pull out the phone** to refresh values when opening the watch app.
4. **Always bump semantic version + build number** before building/flashing (`android-companion/version.properties`, `watch-app-marstek/entry/src/main/config.json`, `watch-app-libre/entry/src/main/config.json`).
5. **Do NOT rename `de.rapsland.beyondglance.marstek`** to a shorter package name (causes `103` at 50% and deadlocks with the existing undeletable 32-char installation).
6. **Do NOT edit `watch-app/`** (legacy combined app).
7. **Windows PowerShell 5.1:** Use `;` and check `$LASTEXITCODE` (never `&&` / `||`). Set `ANDROID_HOME='C:\Users\Rapsland\AppData\Local\Android\Sdk'`.

---

## 3. Verified Root Causes & Solutions

### L1. Watch → Android `2060: Send message fail` & Silent Open-App Live Sync
- **Symptom:** On GT 2 Pro (`LiteOS 2.0`, WearEngine `v303`), both `FeatureAbility.detect` and `FeatureAbility.sendMsg` fail **locally** with `"2060: Send message fail"` and emit **zero** outgoing `0x34` Bluetooth packets — even when `setPackageName` (`P:1`), `setFingerprint` (`C:1`), `subscribeMsg`, `PhoneInfo`, and `0x34/0x01` match Huawei Health (`17.0.10.300`) byte-for-byte.
- **Working Solution (Live-Verified):**
  - Android (`HuaweiBleManager.kt` → `startWatchAppPresenceLoop()` / `checkOpenWatchAppsOnce()`) sends a **silent** `P2P.Kind.DATA` (`kind=2`) probe with payload `{"t":"p"}` every **3 seconds** (automatically paused while `uploadProgress != null`).
  - **Critical protocol distinction on GT 2 Pro:**
    - `P2P.Kind.PING` (`kind=1`): **WAKES / AUTO-LAUNCHES** a closed watch app! Only allowed on explicit user click of smartphone **"Sync now"** (`manualSyncMarstekToWatch()` / `manualSyncLibreToWatch()` with `allowWake = true`).
    - `P2P.Kind.DATA` (`kind=2`): **NEVER** launches a closed watch app. When closed, watch replies `0xCE` in ~40 ms (suppressed from logcat). When the user opens the watch app, watch replies **`0xCF`**.
  - On transition to `0xCF` (or cooldown ≥ 15 s), Android immediately triggers `requestMarstekRefresh(forceNetwork = true)` / `requestLibreRefresh(forceNetwork = true)` and pushes fresh telemetry back to the watch (~180 ms latency in live logcat).
  - In `watch-app-marstek/entry/src/main/js/default/pages/main/main.js` (`v1.3.3`), **do not** cancel `"Updating..."` early on `2060`; keep the 9-second timeout so `"Updating..."` transitions cleanly to `"Stand: HH:mm"` when the `0xCF`-triggered push arrives.
- **DO:** Use `P2P.Kind.DATA` for presence detection and background pushes (`allowWake = false`).
- **DO NOT:** Use `P2P.Kind.PING` in any background loop, timer, or broadcast receiver.

---

### L2. LiteOS 30-Character Package Name Limit (`0x2A/0x03` Empty Tag & Remote Delete `106`)
- **Symptom 1 (Stale / "Not installed" version in Android UI):** `0x2A/0x03` returns an **empty** package name (`03 00`) for `de.rapsland.beyondglance.marstek` (32 chars), while still returning version (`04="1.3.3"`) and app name (`06="Marstek"`).
- **Symptom 2 (Remote uninstall fails with `106` / `0x6A`):** `0x2A/0x01` delete fails on packages > 30 characters.
- **Live Evidence (`0x2A/0x03 raw`, 2026-12-20 11:32:27):**
  ```text
  Libre (30 chars):   82 47 | 03 1E "de.rapsland.beyondglance.libre" | 04 05 "1.0.1" | 06 04 "Libr"
  Marstek (32 chars): 82 2C | 03 00 ""                               | 04 05 "1.3.3" | 06 07 "Marstek"
  ```
- **Fix:** `HuaweiBleManager.kt` uses `resolveFullWatchPackageName(rawPkg, rawAppName)` to match tag `0x06` (`"Marstek"` / `"Libre"` / `"BeyondGlance"`) when tag `0x03` is empty, and `HuaweiSession.kt` logs the raw `0x2A/0x03` TLV.
- **DO:** Keep new watch app bundle IDs **≤ 30 characters**. Keep `de.rapsland.beyondglance.marstek` as-is because it is already installed and updates reliably (`102`).
- **DO NOT:** Assume tag `0x03` in `0x2A/0x03` is always non-empty.

---

### L3. Install Error `103` (`0x67`) — Diagnose by Last Progress Percentage
In OpenHarmony `gt_bundle_installer.cpp` (`PreCheckBundle` → `CheckVersionAndSignature` → `ExtractHap`), the last progress percent reported via `0x2A/0x02` before `103` identifies the failing stage:

| Last % before `103` | Failing Stage | Typical Causes |
|---|---|---|
| **`10%`** | `PreCheckBundle` / `VerifySignature` | Watch UDID missing from `.p7b`, expired `.cer`/`.p7b`, cert mismatch, wrong `bundle-name`. |
| **`48%–50%`** (within ~15 ms) | Right after signature check: `ParseHapProfile` / `CheckProvisionInfoIsValid` / `CheckVersionAndSignature` / watch state | Missing `icon_small.bin`, `version.code` downgrade, different signing cert than installed version, stale `tmp` install leftovers or watch state (fixed by restarting watch or freeing space/watchfaces), or installing a second app variant. |

- **Verified Example (Libre `v1.0.1`):** Failed once at `50% -> 103` (`11:17:29`, 13 ms after `50%`), even though `Libre.bin` had identical cert, UDIDs, JerryScript v24 header, and icons to `Marstek.bin`. After retrying cleanly (no code/profile change needed), it sailed through `50% -> 55% -> 60% -> 70% -> 75% -> 85% -> 90% -> 95% -> 102 INSTALLIERT` (`11:32:27`).
- **Always run before debugging `103`:**
  1. `python tools/check_watch_bin.py android-companion/app/src/main/assets/<App>.bin`
  2. `& "C:\Program Files\Huawei\DevEco Studio\jbr\bin\java.exe" -jar ".sdk\ohos9\toolchains\lib\hap-sign-tool.jar" verify-profile -inFile signing/profiles/<bundle>.p7b -outFile tmp_prof.json` (and delete `tmp_prof.json`).
  3. Confirm the leaf cert in `signing/beyondglance-debug.cer` matches `bundle-info.development-certificate` inside the `.p7b` **and** that `validity.not-after` is in the future.
  4. If `103` happens ~13 ms after `50%` on a verified `.bin`, **restart the watch** and retry before changing package IDs or signing files.

---

### L4. Signing & 14-Day Profile Expiration
- Huawei AppGallery Connect **debug certificates (`.cer`)** and **debug profiles (`.p7b`)** expire after **14 days**.
- All apps (`marstek`, `libre`, `beyondglance`) share the same signing cert (`signing/beyondglance-debug.cer`, `signing/beyondglance.p12`, alias `beyondglance`).
- Current `not-after`: `1798917036` (`2027-01-02`).
- Note: `tools/build_watch_app.py` now validates the signed `.bin` with `check_bin(signed_bin)` right after signing and prints a clear expiration hint if invalid.

---

### L5. GT 2 Pro Bitmap Font Glyphs
- On GT 2 Pro, **`22px` bitmap font omits several ASCII letters** (e.g., `v`, `C`, `D`, `S`, `e` vanish or render as blank gaps).
- **DO:** Always use **`30px` or `38px`** for text on GT 2 Pro watch screens (especially diagnostic/info screens).

---

### L6. Build Toolchain & Bytecode Requirements (`tools/build_watch_app.py`)
- GT 2 Pro (`compatible API 3`) **only runs** `.bin` packages compiled with:
  - Legacy OpenHarmony 3.2 SDK (`.sdk/ohos9`)
  - Node 16 (`.sdk/node16/node.exe`)
  - JerryScript **v24** bytecode snapshots (`.sdk/jerry21/jerry-snapshot.exe` → `.bc` alongside every `.js`, magic `0x5952524A`, version `24`)
  - Both `icon.bin` (`114×114`) and `icon_small.bin` (`41×41`) under `/assets/entry/resources/base/media/`
- **DO NOT** pass `--use-deveco-sdk` (DevEco 6.x output installs fine but freezes the watch at launch).
- Build commands:
  ```powershell
  python tools/build_watch_app.py --app watch-app-marstek --mode release
  python tools/build_watch_app.py --app watch-app-libre --mode release
  ```

---

### L7. Huawei Health Protocol Alignment (`HuaweiAuth.kt`, `HuaweiSession.kt`)
- `0x01/0x10` `PhoneInfo.answer` must match Huawei Health (`odx`/`odz`: `0x0D=0x02`, `0x0E=0x01`, `0x11=1700010300`, `0x16=0x01`) and **must not** be dropped before `isPaired` is true (covered by unit test `phoneInfoAnswerMatchesHuaweiHealthAndroidTags`).
- Connect sequence sends `0x34/0x01` + `0x35` capability queries and `sendWearEngineHandshake()`.

---

## 4. Failed Experiments & Dead Ends — DO NOT REPEAT

| Experiment | Result | Why It Failed / What To Do Instead |
|---|---|---|
| Rename Marstek to `de.rapsland.marstek` (19 chars) | **`50% -> 103`**, regression & deadlock | New second app failed on GT 2 Pro while old 32-char `de.rapsland.beyondglance.marstek` could not be remotely deleted (`106`). **Keep `de.rapsland.beyondglance.marstek`.** |
| Background `P2P.Kind.PING` (`kind=1`) polling | Watch app auto-launched unprompted | `PING` wakes closed apps on LiteOS. **Use `P2P.Kind.DATA` (`kind=2`, `{"t":"p"}`) instead.** |
| Periodic Android notification every 10s | Notification spam | Unacceptable UX. **Removed; use silent `P2P.Kind.DATA` presence loop.** |
| `0x09/0x0F`-only trigger (`v1.16.0`) | Missed app opens | GT 2 Pro did not emit `0x09/0x0F` reliably on every app open. **Replaced by 3s `P2P.Kind.DATA` loop.** |
| `22px` font on Info screen (`v1.2.6`) | Missing ASCII glyphs | GT 2 Pro `22px` font lacks several letters. **Use `30px` / `38px`.** |
| Early 800 ms `"Updating..."` cancel on `2060` | Broke UX before push arrived | `2060` always happens locally on GT 2 Pro. **Keep 9s timeout; `0xCF` push arrives in ~1–3s.** |
| `hap-sign-tool verify-app -inForm bin` | `ERROR 110: Not support -inForm` | Use `verify-profile` for `.p7b` and `tools/check_watch_bin.py` for `.bin`. |
| `signing/profiles/de.rapsland.marstek.p7b` | Unused leftover file | Harmless, gitignored; not referenced by code. Do not wire it back in. |

---

## 5. Verification Commands & Expected Output

```powershell
# 1. Verify watch binaries
python tools/check_watch_bin.py android-companion/app/src/main/assets/Marstek.bin android-companion/app/src/main/assets/Libre.bin

# 2. Build & unit-test Android companion (PowerShell 5.1)
$env:ANDROID_HOME = "C:\Users\Rapsland\AppData\Local\Android\Sdk"
cd android-companion; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon

# 3. Install to Xiaomi phone ONLY (ignore 015d3c267d0c220a)
$adb = "C:\Users\Rapsland\AppData\Local\Android\Sdk\platform-tools\adb.exe"
$ver = (Get-Content version.properties | Select-String "VERSION_" | ForEach-Object { ($_ -split "=")[1] }) -join "."
& $adb -s IFD6XCNBGE9LIRTS install -r "app\build\outputs\apk\debug\BeyondGlanceWatch_v${ver}_debug.apk"
```

### Live-Verified Reference Logcat (`2026-12-20`)

**Marstek silent open-app live sync (`v1.16.2` + `v1.3.3`):**
```text
11:13:56.543 P2P RX ACK seq=7 code=0xCF
11:13:56.547 ⌚ Marstek auf Uhr geöffnet erkannt (0xCF) — hole Live-Daten…
11:13:56.550 Sync-Anfrage an MarstekBeyond gesendet (force=true)
11:13:56.725 P2P RX ACK seq=8 code=0xCF
11:13:56.733 [SENT] P2P -> de.rapsland.beyondglance.marstek (327 B)
```

**Libre successful install (`v1.0.1`, `159,595 B`) & `0x2A/0x03` raw:**
```text
11:32:09.796 [SENT] Upload-Info (de.rapsland.beyondglance.libre_INSTALL, 159595 B) (95 B)
11:32:17.735 ⌚ Installiere 10% de.rapsland.beyondglance.libre
11:32:19.183 ⌚ Installiere 48% de.rapsland.beyondglance.libre
11:32:26.712 ⌚ Installiere 50% de.rapsland.beyondglance.libre
11:32:26.784 ⌚ Installiere 70% de.rapsland.beyondglance.libre
11:32:27.048 ⌚ Installiere 90% de.rapsland.beyondglance.libre
11:32:27.270 [SUCCESS] ⌚ INSTALLIERT de.rapsland.beyondglance.libre
11:32:27.348 Installierte Apps 0x2A/0x03 raw: 81=8247031E64652E726170736C616E642E6265796F6E64676C616E63652E6C696272650405312E302E3105040000000006044C6962720704000000000904000F42410A01000B000D0101822C03000405312E332E3305040000000006074D61727374656B0704000000000904000F436F0A01000B000D0101 -> [de.rapsland.beyondglance.libre@1.0.1, @1.3.3]
```
