# Handoff & Protokoll-Dokumentation: Huawei Watch GT 2 Pro (`BeyondGlance Watch`)

Stand: **2026-12-05** | Companion-Version: **`1.7.12`** (`android-companion/version.properties`)

---

## 1. Umgebung & Constraints

- **Uhr**: `HUAWEI WATCH GT 2-58F` (GT 2 Pro, LiteOS Firmware `11.2.17.6`, MAC `D0:B4:5D:FD:C5:8F`)
- **Test-Smartphone**: ADB Serial `IFD6XCNBGE9LIRTS` (**kein Root**: `which su` leer, `ro.debuggable=0`)
- **Companion-App**: `android-companion/` (`de.rapsland.huaweiwatch`)
- **Referenz-APK**: `android-companion/app/src/main/java/de/rapsland/huaweiwatch/References/huawei.health_17.0.10.300.apk`
- **Wichtige Regeln**:
  - `watch-app/` **nicht** verändern.
  - Bei Code-Änderungen in `android-companion/` immer `android-companion/version.properties` hochzählen (`MAJOR.MINOR.PATCH`).
  - Nach Änderungen: `cd android-companion; .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon` ausführen.

---

## 2. Aktueller Funktionsstatus (`v1.7.12` live verifiziert)

| Bereich | Status | Protokoll / Implementierung |
|---|---|---|
| Pairing & Time-Sync | Funktioniert | `HuaweiSession.kt` (`0x01/...`) |
| Schritte, Kalorien, Distanz | Funktioniert | `0x07/0x01`, `0x07/0x0B` (`WatchHealth`) |
| Puls & Hauttemperatur | Funktioniert | `0x07/0x0B` Sample-Typen `7` (HR), `9` (Skin Temp) |
| **SpO2** | **Funktioniert** (`98%`) | `0x07/0x0B` Sample-Typ `8`; Auto-SpO2-Kommando in `HuaweiExtendedFeatures.kt` auf `0x07/0x24` korrigiert (`defpackage.mtg.e`, `0x07/0x22` war `sendHeartRateRemindCmdDown`) |
| **Stress** | **Funktioniert** (`36`, 234 Werte) | GT 2 Pro liefert auf `0x20/0x01` nur `100003`; stattdessen `0x2C` (`WatchCommonFileTransfer`) `fileType = 16` (`rrisqi_data.bin`, Version 3: 48-Byte-Header + 66-Byte-Records gemäß `defpackage.nyx.c`/`d`/`a`), Abruf einzeln per `unitSize` (`972` B) |
| **Schlaf (TruSleep)** | **Funktioniert** (`624m`, Score `100`) | `0x07/0x0D` + `0x2C` `fileType = 14` (`sleep_state.bin`, `224` B) |
| **Trainings** | **Funktioniert** (`144` Trainings) | `0x17/0x07`, `0x17/0x08` + Status-Fallback |
| Watchfaces, Musik, P2P, Benachrichtigungen | Funktioniert | `0x27`, `0x25`, P2P, Notifications |
| **Wetter-Vorhersage (`0x0F/0x08`)** | **Offen (`115001`)** | `0x0F/0x01` liefert `100000`, alle `0x0F/0x08`-Varianten liefern `115001` (`PARAM_ERROR`) |

---

## 3. Verifizierte Live-Logs (`BeyondGlance Watch v1.7.12`, 2026-12-05)

### 3.1 Erfolgreicher Health-, SpO2- & Stress-Sync (`rrisqi_data.bin` + `sleep_state.bin`)
```text
12-05 12:36:24.063 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=7776 len=972 total=8748/15492
12-05 12:36:24.191 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=8748 len=972 total=9720/15492
12-05 12:36:24.354 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=9720 len=972 total=10692/15492
12-05 12:36:24.459 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=10692 len=972 total=11664/15492
12-05 12:36:24.550 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=11664 len=972 total=12636/15492
12-05 12:36:24.680 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=12636 len=972 total=13608/15492
12-05 12:36:24.803 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=13608 len=972 total=14580/15492
12-05 12:36:24.880 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=14580 len=912 total=15492/15492
12-05 12:36:24.990 20477  6687 I BeyondGlanceCLI: [INFO] TruSleep rrisqi_data.bin [15492B #0]: 0000000000003C5403FF00030E00000000000000000000000000000000000000000000000000000000000000000000006B0ABE766B0ABEAE00001F554C030001000040C0000040D5698643700000422236DA4281B01E443E00003F2EDE7341FF7AA143B5CB62425A963400000000000000006B0AC58B6B0A
12-05 12:36:24.991 20477  6687 I BeyondGlanceCLI: [INFO] Stress 0x2C/16 (rrisqi_data.bin): 15492 B -> 234 Werte
12-05 12:36:25.499 20477  6687 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x01 (sleep_state.bin) RX: 01=736C6565705F73746174652E62696E 02=0E 03=0E 04=000000E0 7F=000186A0
12-05 12:36:25.546 20477  6687 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x03 (sleep_state.bin) RX: 01=0E 02=1E 03=03D0 04=00001E80 05=01
12-05 12:36:25.683 20477  6527 I BeyondGlanceCLI: [INFO] TruSleep 0x2C/0x05 chunk off=0 len=224 total=224/224
12-05 12:36:25.726 20477  6687 I BeyondGlanceCLI: [SUCCESS] Health-Sync: 1142 Schritte, Puls 71 bpm, SpO2 98%, Stress 36, Schlaf 624m (Score 100), 5 Tage, 144 Trainings
```

### 3.2 `rrisqi_data.bin` (`0x2C/16`) Binärformat (verifiziert gegen `defpackage.nyx` & Live-Dump)
- **Header (`48` Bytes, Big-Endian)**:
  - `0..7`: `fileSize` (`0x0000000000003C54` = `15444` Datenbytes + `48` Header = `15492` B)
  - `8..9`: `bitmap` (`0x03FF`)
  - `10..11`: `version` (`0x0003` = Version `3`)
  - `12..47`: `36` Bytes reserved (`0E00...`)
- **Version-3-Records (`66` Bytes pro Eintrag, Big-Endian)**:
  - `0..3`: `startTimeSec` (`0x6B0ABE76`)
  - `4..7`: `endTimeSec` (`0x6B0ABEAE`)
  - `8..11`: `algorithmVer` (`0x00001F55`)
  - `12`: **`stressScore`** (`0x4C` = `76`)
  - `13`: `stressGrade` (`0x03`)
  - `14`: `calibFlag` (`0x00`)
  - `15`: `measureType` (`0x01`)
  - `16`: `accFlag` (`0x00`)
  - `17`: `ppgFlag` (`0x00`)
  - `18..65`: 12 × IEEE-754 `float` (je 4 B)
- **Wichtig für `0x2C/0x04` Streaming**: `maxApply` (`0x1E60` = `7776` B = 8 Chunks) auf einmal führt bei `rrisqi_data.bin` zu verlorenen BLE-Notifications (`Bad CRC` + `Bad magic byte`). In `HuaweiSession.kt` wird deshalb pro `0x2C/0x04`-Request genau `unitSize` (`0x03CC` = `972` B, 1 Chunk) angefordert (`pullCommonFile` + `handleUnsolicited`).

### 3.3 Wetter-Push TX/RX-Logs (`0x0F/0x01` & `0x0F/0x08`, ungelöst)
```text
12-05 12:36:21.243 20477  6529 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x01 RX: code=100000 tlv=7F=000186A0
12-05 12:36:21.245 20477  6529 I BeyondGlanceCLI: [SENT] Wetter-Vorhersage (24h / 7T) (623 B, 3 Teile)
12-05 12:36:21.285 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 RX: code=115001 tlv=7F=0001C139
12-05 12:36:21.288 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 ohne-Mondphase TX (319B): 818128820C03046B13FCC0040102050104820C03046B140AD0040102050104820C03046B1418E0040102050104820C03046B1426F0040102050103820C03046B143500040102050103820C03046B144310040102050103820C03046B145120040102050103820C03046B145F30040102050102820C03046B146D40040102050102820C03046B147B50040102050102820C03046B148960040102050102820C03046B149770040102050102908111911B12046B1345F013010214010515010216046B13BA3217046B142B2E911B12046B14977013010714010215010016046B150BFC17046B157C95911B12046B15E8F013011214010415010216046B165DC317046B16CE00911B12046B173A7013010714010615010316046B17AF8617046B181F6F911B12046B188BF013010714010915010416046B19014717046B1970E1
12-05 12:36:21.330 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 ohne-Mondphase RX: code=115001 tlv=7F=0001C139
12-05 12:36:21.331 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 nur-Tage TX (87B): 9055910F12046B1345F0130102140105150102910F12046B149770130107140102150100910F12046B15E8F0130112140104150102910F12046B173A70130107140106150103910F12046B188BF0130107140109150104
12-05 12:36:21.380 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 nur-Tage RX: code=115001 tlv=7F=0001C139
12-05 12:36:21.382 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 nur-Stunden TX (171B): 818128820C03046B13FCC0040102050104820C03046B140AD0040102050104820C03046B1418E0040102050104820C03046B1426F0040102050103820C03046B143500040102050103820C03046B144310040102050103820C03046B145120040102050103820C03046B145F30040102050102820C03046B146D40040102050102820C03046B147B50040102050102820C03046B148960040102050102820C03046B149770040102050102
12-05 12:36:21.426 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 nur-Stunden RX: code=115001 tlv=7F=0001C139
12-05 12:36:21.427 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 1-Tag-1-Stunde TX (35B): 810E820C03046B140AD00401010501049011910F12046B154030130101140102150100
12-05 12:36:21.459 20477  6560 I BeyondGlanceCLI: [INFO] Wetter 0x0F/0x08 1-Tag-1-Stunde RX: code=115001 tlv=7F=0001C139
```

---

## 4. Huawei Health Referenz-Messung (`DEVMGR_DevicesManagement`, 2026-12-05 12:19:23–12:19:58)

Beim Verbinden von Huawei Health (`17.0.10.300`) mit derselben GT 2 Pro wurden im `logcat` folgende `serviceId`/`commandId`-Aufrufe beobachtet:

- **Wetter (`serviceId: 15` = `0x0F`)**: `commandId: 1, 2, 5, 6, 8, 9, 10, 11` (je 1×).
  - Hinweis: Der Release-Build loggt `sendCommand command socketChannel: 0 serviceId: 15 commandId: 8`, aber **keine** TLV-Hexbytes (`LogUtil.d` ist deaktiviert), und BLE-Payloads sind ab dem Schlüsselaustausch verschlüsselt.
- **Stress (`serviceId: 32` = `0x20` & `0x2C`)**:
  - `BTSYNC_HwStressMgr` loggt: `Capability is null or don't support stress!` (`0x20/0x01` wird auf GT 2 Pro nicht genutzt).
  - Stattdessen ruft `BTSYNC_PeriodRri_HwDevicePeriodRriFileManager` per `0x2C` (`serviceId: 44`) `file type : 16` (`rrisqi_data.bin`, Version 3) ab (`12:19:32.585`–`12:19:33.106`).
  - Außerdem wird `serviceId: 32, commandId: 9` (`0x20/0x09`) einmal beim Connect gesendet.
- **CoreSleep (`0x2C`)**: `file type : 14` (`sleep_state.bin`) und `file type : 15` (`sleep_data.bin`).
- **Health / Settings (`serviceId: 7` = `0x07`)**: `commandId: 1, 2, 3, 7, 10, 11 (40x), 12 (2x), 13 (9x), 14, 22, 23, 24, 25, 29, 30, 31, 32, 33, 34, 35, 40, 41`.
- **Sonstige**: `serviceId: 1` (`4, 7, 8, 9, 16, 29, 33`), `2` (`1, 2, 4, 5`), `3` (`1, 2`), `9` (`12, 16`), `11` (`3`), `12` (`1`), `22` (`1, 4`), `23` (`7, 23`), `24` (`1, 4, 7`), `26` (`1`), `28` (`1..6`), `31` (`1, 2, 3`), `39` (`1, 2, 12`), `48` (`3`), `50` (`5`), `52` (`1`), `53` (`2`).

---

## 5. Nächster Schritt für Wetter (`0x0F/0x08`)

Da auch die minimale `35`-Byte-Probe (`1-Tag-1-Stunde`) `115001` liefert, ist statisches Raten an `WatchWeather.buildForecastTlv` (`HuaweiCompanionFeatures.kt`) ausgeschöpft. Zum Lösen von `0x0F/0x08` wird **ein einziges unverschlüsseltes Referenzpaket** von Huawei Health benötigt:

1. **Option A (gerootetes Zweit-Android-Gerät)**: Frida-Hook auf die `0x0F/0x08`-Paketbildung (`oel`/`oem` in `huawei.health_17.0.10.300.apk`) vor der Verschlüsselung.
2. **Option B (ohne Root)**: `huawei.health_17.0.10.300.apk` mit `frida-gadget` neu paketieren & signieren (erfordert Deinstallation/Ersatz des offiziellen Huawei Health auf dem Testgerät).
3. Danach: Referenzpaket 1:1 über `BeyondGlance Watch` replayen (nur Timestamps anpassen) und Feld für Feld gegen `WatchWeather.buildForecastTlv` bis zum Verschwinden von `115001` bisizieren.
