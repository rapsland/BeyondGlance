# BeyondGlance – LibreGlance & MarstekBeyond für die Huawei Watch GT 2 Pro

Elegante All-in-One-Lösung für deine **Huawei Watch GT 2 Pro** (`454×454` AMOLED, LiteOS) mit direkter Android-Integration in **LibreGlance** (`v1.12.0`) und **MarstekBeyond** (`v1.10.0`).

---

## Architektur im Überblick

```text
[LibreGlance v1.12.0]  ──┐  Android Broadcasts (ACTION_LIBRE_UPDATE / ACTION_MARSTEK_UPDATE)
                         ├──► [BeyondGlance Watch (de.rapsland.huaweiwatch)]
[MarstekBeyond v1.10.0] ─┘             │  BLE (FE86 / HiChainLite) + Wear Engine P2P (0x34)
                                       ▼
                        [Huawei Watch GT 2 Pro App: BeyondGlance]
                          • Ansicht 1: Dual-Glance (Glukose + Marstek SoC/PV/Netz)
                          • Ansicht 2: LibreGlance 3-Std-Verlauf (10 Balken, mg/dL)
                          • Ansicht 3: MarstekBeyond Details (SoC %, PV W, Ausgang/Netz, kWh)
```

### Warum `BeyondGlance Watch` als eigene Android-BLE-Bridge?
Huawei sperrt beim offiziellen `com.huawei.hms:wearengine` Android-SDK den P2P-Datenaustausch für **persönliche (Individual) Huawei-Developer-Accounts** (`Scope unauthorized`).  
**BeyondGlance Watch** portiert das bewährte Protokoll aus `Reference/huawei-watch-sideload-ios` (inkl. **HiChain Lite** für die GT 2 Pro) direkt auf Android:
- Funktioniert mit einem **kostenlosen persönlichen Huawei Developer Account**.
- Liest die **Watch-UDID** der GT 2 Pro direkt aus.
- Installiert signierte `.bin`-Watch-Apps und `.hwt`-Watchfaces direkt vom Android-Handy.
- Antwortet auf `Sync`-Anfragen der Uhr in ~0,3 Sek. und triggert gleichzeitig frische Abfragen in `LibreGlance` und `MarstekBeyond`.
- Besitzt den Button **„Für Huawei Health freigeben“**, um jederzeit ohne Watch-Reset zu Huawei Health zurückzuwechseln (optional inkl. kombinierter Status-Benachrichtigung).

---

## Projektstruktur

- `watch-app/` – OpenHarmony Lite Wearable JS-App (`de.rapsland.beyondglance`, `454×454`, API 4/5)
- `tools/` – Windows-Build- & Signing-Pipeline für **DevEco Studio** / OpenHarmony SDK:
  - `make_watch_icons.py` – Erzeugt `icon.png` (`114×114`) und `icon_small.png` (`41×41`, Pflicht gegen Fehler `103`)
  - `setup_signing.py` – Erzeugt lokalen ECC-P256 Keystore (`.p12`) und CSR (`.csr`)
  - `build_watch_app.py` – Kompiliert (`ace-loader`), packt (`restool` + `haptobin`), signiert (`hap-sign-tool`) und kopiert das fertige `.bin` direkt in `android-companion/app/src/main/assets/`
  - `check_watch_bin.py` – Prüft das `.bin` vorab auf alle OpenHarmony-Installer-Regeln
- `android-companion/` – Native Android Jetpack Compose App (`de.rapsland.huaweiwatch`, `v1.7.0`) mit direkter LinkLayer-Bridge für BeyondGlance (`0x34`), WhatsApp & Benachrichtigungen inkl. Schnellantworten (`0x02`), Wetter inkl. GPS (`0x0F`), Zeit/DND/Gesten (`0x01`), Health/SpO2/Hauttemp./TruSleep (`0x07`/`0x2C`), Stress (`0x20`), Trainings (`0x17`), Wecker (`0x08`), Kontakte (`0x03`), Gerät suchen (`0x0B`), Musik (`0x25`/`0x28`) und Watchface-Manager (`0x27`) — Analyse belegt in [REA_HUAWEI_HEALTH_ANALYSIS.md](./REA_HUAWEI_HEALTH_ANALYSIS.md). Die Navigation folgt dem Huawei-Health-Aufbau (*Gesundheit* / *Training* / *Geräte* / *Ich*) ohne Konto und ohne Werbung.

---

## Schritt-für-Schritt-Einrichtung

### 1. Android-APKs auf dem Smartphone installieren
Baue oder installiere die drei Debug-APKs:
1. **LibreGlance**: `<LibreGlance>/app/build/outputs/apk/debug/LibreGlance_v*_debug.apk`
2. **MarstekBeyond**: `<MarstekBeyond>/app/build/outputs/apk/debug/app-debug.apk`
3. **BeyondGlance Watch**: `android-companion/app/build/outputs/apk/debug/BeyondGlanceWatch_v*_debug.apk`

### 2. GT 2 Pro verbinden & UDID auslesen
1. Falls **Huawei Health** aktiv mit der GT 2 Pro verbunden ist, kurz in den Android-App-Einstellungen **Stopp erzwingen** (oder Bluetooth-Zugriff pausieren), damit die Uhr frei wird.
2. **BeyondGlance Watch** öffnen → Tab **GT 2 Pro** → Bluetooth-Berechtigungen erteilen → **GT 2 Pro suchen** (oder aus *Gekoppelte* wählen) → **Verbinden**.
3. Auf der Uhr die Pairing-Anfrage bestätigen.
4. Sobald verbunden, erscheint die 64-stellige **Watch UDID** → auf **Kopieren** tippen.

### 3. Einmalig Watch-App signieren (Huawei Developer Account)
1. Im Projekt-Root ausführen:
   ```powershell
   python tools/setup_signing.py
   ```
   Dadurch entstehen `signing/beyondglance.p12`, `signing/beyondglance.csr` und `signing/signing.env`.
2. In **Huawei AppGallery Connect** (<https://developer.huawei.com>):
   - **Certificates → New → Debug**: `signing/beyondglance.csr` hochladen → herunterladen nach `signing/beyondglance-debug.cer`.
   - **Devices → Add → Sports watch**: Die kopierte 64-stellige **UDID** einfügen.
   - **My projects → Create project → Add app**: *HarmonyOS app*, Gerät *Sports watch*, Package Name **`de.rapsland.beyondglance`** (keine speziellen Capabilities nötig).
   - **Profiles → Add → Debug**: App + Debug-Zertifikat + GT 2 Pro auswählen → speichern als `signing/profiles/de.rapsland.beyondglance.p7b`.
3. Signiertes Watch-Paket bauen (kopiert sich automatisch in die Android-Assets):
   ```powershell
   python tools/build_watch_app.py
   ```
   Ergebnis: `dist/BeyondGlance.bin` (und `android-companion/app/src/main/assets/BeyondGlance.bin`).

### 4. Watch-App auf der GT 2 Pro installieren
- Entweder `dist/BeyondGlance.bin` aufs Handy kopieren und in **BeyondGlance Watch → Installer → `.bin wählen…` → Auf GT 2 Pro installieren** tippen,
- oder die Android-App einmal neu bauen (`.\gradlew.bat assembleDebug`), dann ist `BeyondGlance.bin` direkt mit im APK gebündelt.

---

## Wechsel zwischen Live-App & Huawei Health
- **Standalone-Companion-Modus (Standard ab v1.7.0):** *BeyondGlance Watch* hält die BLE-Verbindung mit automatischem Reconnect, sendet Uhrzeit (`0x01/0x05`), GPS-/Stadt-Wetter (`0x0F/0x01` + 7-Tage-Vorhersage `0x0F/0x08` via Open-Meteo), leitet WhatsApp, SMS, Signal, Telegram & E-Mails über den `WatchNotificationListenerService` (`0x02/0x01` + `0x02/0x06`, inkl. Quick-Reply) weiter und synchronisiert Schritte, Puls/Ruhepuls, SpO2, Hauttemperatur, Stress (`0x20`), Trainings (`0x17`), TruSleep (`0x07`/`0x2C`), Wecker (`0x08`), Kontakte (`0x03`), DND/Gesten, Gerät-Suchen (`0x0B`), Musik (`0x25`/`0x28`) und Watchfaces (`0x27`). Öffnest du *BeyondGlance* auf der GT 2 Pro, fordert die Watch-App sofort per `sync` frische Glukose- und Marstek-Werte an.
- **Huawei Health Modus:** Im Tab **GT 2 Pro** auf **„Für Huawei Health freigeben“** tippen (pausiert Auto-Reconnect sauber) und danach Huawei Health öffnen (z. B. für Firmware-Updates oder Cloud-Backup). Aktivierst du im Tab **Übersicht** den Schalter **„Kombi-Benachrichtigung (Huawei Health)“**, zeigt dir die GT 2 Pro weiterhin beide Werte gemeinsam als kompakte Push-Karte über Huawei Health an.

---

## Lokale Build- & Testbefehle (Windows)

```powershell
# 1. Watch-App prüfen (unsigniert ohne AppGallery-Profil)
python tools/build_watch_app.py --skip-sign

# 2. Android-Projekte mit Android Studio JDK bauen & testen
$env:JAVA_HOME = "<Pfad-zu-Android-Studio>\jbr"
$env:ANDROID_HOME = "<Pfad-zum-Android-Sdk>"

cd ..\LibreGlance
.\gradlew.bat testDebugUnitTest assembleDebug

cd ..\MarstekBeyond
.\gradlew.bat testDebugUnitTest assembleDebug

cd ..\Huawei_Watch\android-companion
.\gradlew.bat testDebugUnitTest assembleDebug
```
