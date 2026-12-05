# REA + JADX Analysis Report: `huawei.health_17.0.10.300.apk`

Standalone Companion Protocol Reconstruction for **Huawei Watch GT 2 Pro** (`BeyondGlance Watch`, `de.rapsland.huaweiwatch`) without sacrificing WhatsApp, Notifications, Weather, Sleep, and Health features.

---

## 1. Analyzed Target & Engine Identity

- **Artifact Path**: `android-companion/app/src/main/java/de/rapsland/huaweiwatch/References/huawei.health_17.0.10.300.apk`
- **SHA-256**: `27e6c6dbaa96e09e1314a1b40d00db4e87e73e8c8c8cbb54bcd495cf386c3119`
- **Package**: `com.huawei.health` (`versionCode = 1700010300`)
- **Static Inventory**: `39,921` DEX classes, `14,794` resources
- **Analysis Engine**: `jadx-headless-mcp` `0.7.1` (`ev_ee470fcb2469f7b5464cd7ddc42643567a704ea054399ce4612a392523cb902b`, parent `ev_684a5cd4abc0d58a6ac34b3154e99b65c8fde52f74ef081542c96cee022d42a6`)
- **Scope Note**: All findings below come from static JADX decompilation and metadata inspection of the shipped APK. The APK was not executed.

---

## 2. Why Official WearEngine Co-Existence Fails (Static Observation)

In `com.huawei.wearengine.service.api.WearEngineManagerImpl.b` (`ev_6826fc8d73d635662fad977bbb2e96e53367037d0e66d0c59720a67008cb23f0`) and `defpackage.aafd.b` (`ev_97265328bcef0fa448f2e810bd19e90bf25d9a5cbf351a895336c45d5d6d3d70`), every incoming WearEngine binder call runs `AuthorityCheck`:

1. Checks Huawei ID login in Huawei Health (`error 3` if not logged in).
2. Checks user authorization in Huawei Health (`error 7` if not authorized).
3. Calls `this.f64a.checkScopeAvailability(aahcVar.a(), aafbVar.c(), aafbVar.e(), "wearEngine")` (`ScopeManager`), returning **`error 8`** (`"check scope not availability in cloud"`) when the caller's package/signing certificate lacks the cloud-approved WearEngine scope.
4. Checks local auth storage (`error 9`).

**Architectural Conclusion**: Personal Huawei developer accounts do not receive cloud WearEngine P2P scope approval, and bypassing or spoofing Huawei Health's binder checks is unsupported. Because the Huawei Watch GT 2 Pro only maintains one active LinkLayer (`0xFE86` / SPP) companion session at a time, the clean solution is to implement the missing Huawei LinkLayer services (`0x01`, `0x02`, `0x0F`, `0x07`) directly inside **BeyondGlance Watch**, while keeping the 1-tap release button for occasional Huawei Health handoff (e.g., firmware updates or cloud sync).

---

## 3. Protocol Findings by Feature (LinkLayer `0x5A` Framing & Huawei TLV)

Note: Huawei Health encodes TLV payloads via `ese` (hex string helpers) and `DeviceCommand(serviceID, commandID, dataContent)`. In `BeyondGlance Watch`, `HuaweiPacket` frames `(serviceId, commandId, body)` with `0x5A` magic, length, slice header (when `sliced = true`), and CRC-16/XMODEM, with `HuaweiTLV` encoding VarInt lengths.

### 3.1 Time & Timezone Sync (`ServiceID = 0x01`, `CommandID = 0x05`)
- **Evidence**: `HandleIntentService.a` (`ev_f9edc51df56cab61c1ddac714170677cd42bbf7cf2277b8baa51ecb8355ce0d8`), `defpackage.cvu.c()` (`ev_b35c2c7807c25189f563321bb263b12306b68a8828f11ccbdd83c8099ef1908b`)

| Tag | Length | Encoding | Meaning |
|---|---|---|---|
| `0x01` | 4B BE | `uint32` | Unix epoch seconds (`millis / 1000`, rounded `+1` if `millis % 1000 >= 500`) |
| `0x02` | 2B BE | `uint16` | Timezone `(offsetByte << 8) \| absMinutes`, where `offsetHours = offsetMs / 3_600_000`, `absHours = abs(offsetHours) + (if (offsetMs < 0) 128 else 0)`, `absMinutes = (abs(offsetMs % 3_600_000) * 60) / 3_600_000` |

### 3.2 WhatsApp & Notifications (`ServiceID = 0x02`)
- **Evidence**:
  - Listener & WhatsApp VoIP/call handling: `NotificationPushListener` (`ev_33ee03789bcfd2d718448f5ce34777cb8ccc281b40d9e7cf1944724680938eab`, `ev_c9f6a4d001104a0ca7a5f57de422f259d729b693dd46c741daede166e35d336c`, `ev_ea2c4fed9c4c9d7e589d51dbc96da7a45cfe006e73860d742b062b0ac4ecfe05`)
  - Broadcast router & WhatsApp category routing: `IntegratedServicesReceiver` (`ev_aab1d45c874c110af8ed1aaf8e2fdfedc74e2416f543973f9f8f61789ca39552`, `ev_d20b0dce2d361fe2a6bc85e44d2819d0c0c4c5f0c66e047ba29f1724f1c80c68`, `ev_85399d3d3edb731b107c3c3e5df60b0d60cac25d9190186b1d874f0ec99afd26`)
  - App-type mapping: `defpackage.crs.c` (`ev_b161aa70b3053b5bb4664939ad6a4fa2683e51a65df1ed2f118786a748d774fe`, `ev_83810874a15dad27a9af6ea41ba4c807bc4789515ef127965360860e471c8229`)
  - TLV Builders: `defpackage.ocq` & `defpackage.ocv` (`ev_d923438a4a33666001babf7b7878721a58fd7e6cc1a608bee3b7785e9bad2c55`, `ev_9c0b25b1a3a54218de442b1faf840b07802107d0354d0268d167fed63da1aa96`, `ev_9a35a3e4d93a57741c85cf7319da9141d9a02d33812fd4b4ccd489401e84ea52`, `ev_36f246d2d0010e2a8cf8c156a4ec76068aca0ab5f0b362e72c14086923ca5427`, `ev_0753f5ddd075ddb7f87b3aedf000dd61a9eda3ec2f8fef820373883382cdd8da`, `ev_c3a5a57a59e47eeeaeaca88dfcd2cf346e49c53b73dc19241bb7c155843b67bc`)

#### `msgType` (`tag 0x02`) Mapping (`crs.c`):
| `msgType` | Hex | Category / Packages |
|---|---|---|
| `2` | `0x02` | SMS / MMS (`com.google.android.apps.messaging`, `com.android.mms`, `com.samsung.android.messaging`) |
| `3` | `0x03` | WeChat (`com.tencent.mm`) |
| `11` | `0x0B` | QQ (`com.tencent.mobileqq`) |
| `14` | `0x0E` | Calendar |
| `15` | `0x0F` | Email (`com.huawei.email`, `com.hihonor.email`, `com.android.email`, `com.netease.mobimail`, Gmail/Outlook) |
| `127` | `0x7F` | `DEFAULT_TYPE` — WhatsApp (`com.whatsapp`, `com.whatsapp.w4b`), Telegram, Signal, and other third-party apps (watch resolves icon from `tag 0x11` `packageName`) |

#### Push Notification (`0x02 / 0x01`):
| Tag | Length | Value |
|---|---|---|
| `0x01` | 2B BE | `messageId` |
| `0x02` | 1B | `msgType` (`2`, `3`, `11`, `14`, `15`, or `127`) |
| `0x03` | 1B | `motorEnable` (`1` = vibrate, `0` = silent) |
| `0x84` | nested | Wrapper containing `0x8C` -> repeated `0x8D` items (`0x0E`: `0x03`=title, `0x02`=sender, `0x01`=body; `0x0F`: `0x02` UTF-8; `0x10`: UTF-8 bytes) |
| `0x11` | UTF-8 | `packageName` (max 127 bytes, e.g. `"com.whatsapp"`) |
| `0x13` | 2B | `0x00, 0x0F` (`reminderTlv` when vibration enabled) |
| `0x15` | 4B BE | Unix timestamp seconds |

#### Dismiss / Remove Notification (`0x02 / 0x06`, `ocq.e`):
| Tag | Length | Value |
|---|---|---|
| `0x01` | 1B | `msgType` |
| `0x02` | 2B BE | `messageId` |

### 3.3 Weather (`ServiceID = 0x0F` & Location Request `0x18 / 0x06`)
- **Evidence**:
  - Incoming watch requests: `defpackage.oeq.c` & `oeq.b` (`ev_c4ba63661e2bb4432a0f8890c46dbfce5af10bc6a35bfb07c67588e75fa17cdd`, `ev_7410c3c111eff3745001d66a6a9e2ecddab1fbdc9654d78537e6d788cfba570f`): watch requests weather via `0x0F/0x04`, unit via `0x0F/0x05`, and location via `0x18/0x06`.
  - Current weather (`0x0F / 0x01`): `defpackage.oem.c`, `oem.d`, `oem.h`, `oem.f`, `oem.b`, `oem.a` (`ev_8cab909bdde8f22c2eb4a35eea87dfc1ee766e19e844d929e785883122780261`, `ev_2ceaf05b1549ff1215923c0e94aa383f25adc8575d6df616df9a30937d73ee3c`, `ev_40fc1d650474181d5f0e1b875075da7a732491b7c85a708da47a4ca032f7066a`, `ev_dce12a7886c98baef27b1204861563ce362062da1f11f9a76e5e4300b1903a0a`, `ev_a2808d06a131a0d1ee09637312eb125522a87bb285c640085259d2555bcb14c5`, `ev_8e8c04af48b4e7af9228e2ee99f5f579d209a083790de344df734c10f1ae4821`, `ev_7e1718abeaff7a2ba72500ce08138e93dbceb223781ce83fef1125b24c146f1b`)
  - Future daily forecast (`0x0F / 0x08`): `defpackage.oel.b` (`ev_0c88ac323d8e569629178e086d32bf648e4909181c7a6ae7a5f7a20127cd9241`, `ev_997980e5c91367b977b8b3db904e89f866ab41b9c77c58efa156330b936c8181`)

#### Current Weather (`0x0F / 0x01`):
| Tag | Length | Value |
|---|---|---|
| `0x81` | nested | `0x02` (1B `weatherIcon`), `0x03` (2B: `windDirection` 1B, `windLevel` 1B) |
| `0x04` | 2B BE | `int16` `currentTemperature` |
| `0x82` | nested | `0x06` (1B signed `todayHighTemp`), `0x07` (1B signed `todayLowTemp`) |
| `0x08` | UTF-8 | `cityName` |
| `0x09` | 1B | `airQualityIndexLevel` (`0..5`, default `1`) |
| `0x0A` | 1B | `temperatureUnit` (`0` = Celsius, `1` = Fahrenheit) |
| `0x0C` | 4B BE | `observationTimeSec` (Unix seconds) |

#### Daily Forecast (`0x0F / 0x08`):
- Outer container `0x90` (`144`) holding repeated `0x91` (`145`) day items:
  - `0x12` (4B BE): `timestampSec`
  - `0x13` (1B): `weatherIcon`
  - `0x14` (1B signed): `highestTemperature`
  - `0x15` (1B signed): `lowestTemperature`

### 3.4 Health, Steps, Heart Rate & Sleep (`ServiceID = 0x07` & `0x28`)
- **Evidence**:
  - Today's Totals request (`0x07 / 0x03`): `defpackage.mtg.b` (`ev_0e43f969b43b23c65b23466fbdd1839143895c98fb443baf551ff53f770fdfa1`) & `mtd.d` (`ev_834849fcb236ef72a9fdd013982db56ba4dbcf8b9412859b4dcc2b546c5acf9b`): sends `01 00` (`HuaweiTLV().with(0x01)`).
  - Today's Totals parser: `defpackage.mtl.c`, `mtl.d`, `mtl.b` (`ev_0db37cce0cdda0337e52b90cd3c2bcaf75d01b866d05f96b5b20c5d1eeedce13`, `ev_c6491eee33205f128d172539d5bf567f2b483d26fd8d9759dbcf82c8eaef2998`, `ev_e813401d0b775b4316ac32f363a838971d99b02dc236caf514829edcca3c18a0`):
    - `0x02`: `totalCalories`
    - `0x09` (5B): `HeartRateDetect` (`0..3` 4B BE `timestampSec`, `4` 1B `heartRateBpm`)
    - Nested `DataTotalMotion` containers: `0x04` (`motion_type`, including `6`=shallow sleep, `7`=deep sleep), `0x05` (`step`), `0x06` (`calorie`), `0x07` (`distance` in meters), `0x08` (`sleep_time` in minutes), `0x0A` (`height`).
  - Sensor switches: `mtg.d` (`ev_5f272e3e4a1371e7ef89cec1e8a886a818124f29d58e4c49be6e9247777bc1c3`) -> `0x07 / 0x16` (`22`) for CoreSleep (`0x01 = 0/1`); `mtg.c` (`ev_b7f432d1a5dfc877d633c7d49deafc8a7df7463f91e688a6595373f2d563ba17`) -> `0x07 / 0x1C` (`28`) for Continuous Heart Rate (`0x01 = 0/1`).
  - TruSleep file transfer (`sleep_state.bin`, `fileType = 14` via `0x28`): `defpackage.nyh.e` (`ev_c0d8f746ab96b60ff4a39dc5c5028ac9bc7aa45bb5a77fbc90fe6fd103593b2c`).

### 3.5 Multi-Day History (`0x07 / 0x0A..0x0D`) & Common File Transfer (`0x2C`)
- **Evidence**:
  - Frame count & index requests: `defpackage.mtd.a(long, long)` (`ev_9e2a7bdd89ed5a9e43a6024b2fa7f61fd9dc3e82c1b8ad2766c3cbf7780e2824`), `mtd.e(int)` (`ev_8d743c1e38dedcc96d3874ddda486b1c2a3b6f8d4b2800de440feab4ab0a658c`), `mtd.a(int)` (`ev_d37e2f8cfb60bf6caaeb303dcce4d0eb699d009a895834478a2a7756cee43d72`).
  - Frame count parser: `defpackage.mtk.e(byte[])` (`ev_f0661dbc5f21a89690027b11e31b637be75ad5de930ee887f63b2248325f72a9`), `mth.a(byte[])` (`ev_ee06a08d6c8f19f0a2ebfdbb47636546d6021f09fede51a576a8a9dd4b4c0a9d`) -> tag `0x02` inside `0x81`.
  - Sample frame (`0x07 / 0x0B`): `defpackage.mtk.e()` (`ev_2254a3f3183d5b375c771848fa36a87c34b72eafe383a520e5c019a456fd35c6`), `mtk.d()` (`ev_87f1520d7ff0f448e04479bb653a73edcbfac6d7db25ab5c6ad4c756d2737514`), `msr.c(int)` (`ev_9fbca82e04ae8af62dde9f16299f4ecd386ddb093383a4c648339c1df8395d1c`). Uses continuation-bit bitmap in tag `0x06`: 2-byte fields (bits 0..4: altitude, steps, calories, distance, floors) and 1-byte fields (bits 5,6,8,9: resting HR, HR, SpO2, skin temp).
  - Status frame (`0x07 / 0x0D`): `defpackage.msr.b(int, HashMap)` (`ev_96d5c3fc07fad938093ac38b22f229e694906d680eb241b6d7217200a3babefd`). Maps `1=20002` (walk), `2=20003` (run), `3=20004` (cycle), `4=20005` (climb), `6=22002` (deep sleep), `7=22001` (light sleep), `9=20007` (stand/awake).
  - Common File Transfer (`0x2C / 0x01, 0x03, 0x04, 0x05`): `defpackage.noo.e` (`ev_63ff769405fb511cacdb9582dd0516f03b88b5f9f094ce22f9e3854e1849d7cc`), `noo.i` (`ev_a6dca129c80c01b95802b0417aac08fc8ef5f12480f3e912d717005d71618276`), `noo.d` (`ev_70589e8be2ab1c9435b515c0059d7f617969ad05e5607a8826ace546ad840561`) for `sleep_state.bin` (`type=14`) & `sleep_data.bin` (`type=15`).
  - Native JNI boundary: `HwCoreSleepDataProvider.GetSleepResult(byte[], byte[], int)` (`ev_31536d3a96fea3785794fb8264b39363a8609080725cac1bd54d93539a6367fb`) decodes proprietary TruSleep binaries in native `.so` code.

### 3.6 Alarms (`ServiceID = 0x08`, `CommandID = 0x01`)
- **Evidence**: `defpackage.mra.d`, `mra.c`, `mrf` — sends `0x81` container holding 5 `0x82` event alarm slots (`0x03` index `1..5`, `0x04` enabled `0/1`, `0x05` `hhmm` 2B BE, `0x06` repeat weekday bitmask, `0x07` UTF-8 title, `0x09`/`0x0A` 8B created/modified timestamps).

### 3.7 Favorite Contacts (`ServiceID = 0x03`, `CommandID = 0x01`)
- **Evidence**: `defpackage.mrb.d`, `mrb.a` — sends `0x81` container with up to 10 `0x82` contact blocks (`0x03` index `1..10`, `0x04` UTF-8 display name, `0x85` -> `0x86` phone block holding `0x07` tag & `0x08` number). Selected via `Intent.ACTION_PICK` (`ContactsContract.CommonDataKinds.Phone.CONTENT_URI`) with no `READ_CONTACTS` permission required.

### 3.8 DND, Raise-to-Wake, Sedentary, BT Link-Loss & Find Watch/Phone (`0x01`, `0x07`, `0x0B`)
- **DND (`0x01 / 0x0C`)**: `nak.a`, `nak.b` — `0x81` container with `0x02=0x01`, `0x03=enabled`, `0x05=startHhmm`, `0x06=endHhmm`, `0x07=repeatMask`.
- **Raise-to-Wake (`0x01 / 0x1B`)**: `ttf.setRotateSwitchScreen` (`0x01 = 0/1`).
- **Sedentary Reminder (`0x07 / 0x04`)**, **Auto SpO2 (`0x07 / 0x22`)**, **Auto Stress (`0x20 / 0x06`)**: switch TLV (`0x01 = 0/1`).
- **Find Phone (`0x0B / 0x01` incoming & P2P `"findPhone"`)**, **Find Watch (`0x0B / 0x02`)**, **BT Link-Loss (`0x0B / 0x03`)**: `msk.e`, `mui.onDataReceived`, `mui.a`.

### 3.9 Music Upload & Media Controls (`ServiceID = 0x28` Type `2` & `0x25`)
- Sends audio files via `0x28` (`FileType.MUSIC = 2`, `.mp3/.wav/.aac/.m4a/.flac/.opus`), replies to `0x25/0x09` metadata requests (`index`, `title`, `artist` via `MediaMetadataRetriever`), queries storage via `0x25/0x04`, pushes active track/volume via `0x25/0x02`, and dispatches watch media key events (`0x25/0x03`) to `AudioManager`.

### 3.10 Stress (`ServiceID = 0x20 / 0x01..0x02`) & Workouts (`ServiceID = 0x17 / 0x07..0x08`)
- **Stress (`nyk.d`, `nyk.a`, `nyj`)**: `0x20/0x01` fetches frame count/indices; `0x20/0x02` decodes timestamped stress scores (`1..99`).
- **Workouts (`HwExerciseCommandUtil`, `HwWorkoutServiceManager`)**: `0x17/0x07` fetches record IDs and `0x17/0x08` decodes duration, distance, calories, steps, HR min/max, and sport type; `0x07/0x0D` status segments ≥ 300 s synthesize fallback activity entries if needed.

### 3.11 Watchface Manager (`ServiceID = 0x27`)
- Lists on-watch faces (`0x27/0x02`), resolves localized titles (`0x27/0x06`), activates/deletes faces (`0x27/0x03` op `1`/`2`), and installs bundled (`Donen.hwt`, `Light_Speed.hwt`) or picked `.hwt` archives via `0x28` (`FileType.WATCHFACE`).

---

## 4. Finding Ledger & Remaining Hardware Verification

| Feature | Status in `BeyondGlance Watch v1.7.0` | Evidence Type |
|---|---|---|
| WearEngine Cloud Scope Gate (`error 8`) | Confirmed why Huawei Health co-existence fails | Static DEX (`aafd.b`) |
| Time & Timezone Sync (`0x01 / 0x05`) | Implemented & unit tested | Static DEX (`cvu.c`, `HandleIntentService.a`) |
| WhatsApp & Notifications (`0x02 / 0x01`, `0x02 / 0x06`) + Per-App Selector + Quick Replies | Implemented (`WatchNotificationListenerService`, `NotificationAppRepository`, `QuickRepliesScreen`, P2P `reply`) & unit tested | Static DEX (`crs.c`, `ocq`, `NotificationPushListener`) |
| Weather Current + 7-Day Forecast (`0x0F / 0x01`, `0x0F / 0x08`) + Automatic GPS | Implemented (`WeatherProvider` via Open-Meteo + Android GPS/Geocoder) & unit tested | Static DEX (`oem`, `oel`, `oeq`) |
| Steps, Calories, Distance, Resting HR, SpO2, Skin Temp & Sleep (`0x07 / 0x03`, `0x16`, `0x1C`, `0x22`) | Implemented (`WatchHealth`, `HealthScreens`, `Spo2TempDetailScreen`) & unit tested | Static DEX (`mtg`, `mtd`, `mtl`) |
| Multi-Day History, Stress (`0x20`), Workouts (`0x17`) & TruSleep (`0x07/0x0D` + `0x2C`) | Implemented (`WatchHealth`, `WatchStress`, `WatchWorkouts`, `TruSleepAnalyzer`, `TrainingTab`) & unit tested | Static DEX (`mtd`, `mtk`, `msr`, `nyk`, `noo`) |
| Alarms (`0x08`), Contacts (`0x03`), DND/Gestures (`0x01/0x0B`), Find Watch/Phone, Music (`0x25/0x28`), Watchfaces (`0x27`) | Implemented (`HuaweiExtendedFeatures`, `PhoneRinger`, `DeviceExtraScreens`, `InstallerTab`) & unit tested | Static DEX (`mra`, `mrb`, `nak`, `msk`, `ttf`) |
| Real Watch Firmware Behavior on GT 2 Pro | **Pending hardware test on GT 2 Pro** | Requires physical watch session |

---

## 5. Known Implementation Challenges (for Future LLMs)

1. **Notification App Allowlist UI (installed apps + per-app toggle)**:
   - On Android 11+ (`targetSdk >= 30`), `PackageManager.getInstalledApplications()` only returns a small subset of packages unless `QUERY_ALL_PACKAGES` (Play Store policy-restricted) or specific `<queries>` intents (e.g. `ACTION_MAIN` + `CATEGORY_LAUNCHER`) are declared in `AndroidManifest.xml`.
   - Each vendor/ROM (especially MIUI/HyperOS) has system apps, dual-apps/cloned apps (e.g. dual WhatsApp), and background notification channels; filtering out non-user system daemons without hiding messaging/calendar/email apps requires `CATEGORY_LAUNCHER` + merging recently seen `StatusBarNotification.packageName` values.
   - `WatchNotificationListenerService` must check a persisted allowlist (`SharedPreferences` / `HubStore`) in real time, handle grouped/summary notifications (`FLAG_GROUP_SUMMARY`), and respect MIUI's "Restricted settings" lock on `NotificationListenerService` for sideloaded APKs.
2. **TruSleep Analysis & Multi-Day History**:
   - **Proprietary native `.so` decoder**: Huawei's highest-resolution TruSleep (`sleep_state.bin` `type=14` & `sleep_data.bin` `type=15` over `0x2C`) is parsed by `HwCoreSleepDataProvider.GetSleepResult(...)` inside a closed-source native `.so` library (REM stages, sleep apnea/breathing quality, TruSleep score). BeyondGlance attempts `0x2C` pull for `sleep_state.bin` and falls back cleanly via `TruSleepAnalyzer` using `0x07/0x0D` stages and overnight SpO2 nadir.
   - **Obfuscated, version-skewed TLV + bitmasks**: `0x07/0x0B` sample frames pack multiple metrics into a variable-length continuation-bit bitmap (`tag 0x06`) with mixed 1-byte and 2-byte big-endian values, and different watch firmware versions omit or reorder optional tags.
   - **Chunked BLE transfer & memory/time windows**: Fetching 7+ days means iterating frame indices (`0x07/0x0A..0x0D`) or multi-packet `0x2C` file transfers over a single serialized LinkLayer (`0x5A`) channel without starving notifications or timing out BLE GATT/SPP reads.

---

## 6. Feature Gap Analysis: What Is Still Missing vs. Huawei Health (`v1.7.0`)

- **Health Connect Export**: Local-only persistence; no Android Health Connect sync (explicitly excluded by user request).
- **Cloud OTA Firmware Updates**: Signed Huawei firmware binaries require the official Huawei cloud; BeyondGlance shows device/firmware details (`FirmwareScreen`) and provides a 1-tap handoff to Huawei Health when an OTA update is needed.
