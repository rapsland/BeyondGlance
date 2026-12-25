# BeyondGlance Watch – Companion & Watch-Apps für Huawei Watch GT 2 Pro

**BeyondGlance Watch** (`v1.19.3`) ist eine eigenständige Android-Companion-App mit eigenen LiteOS-Watch-Apps für die **Huawei Watch GT 2 Pro** (`454×454` AMOLED) — **ohne Huawei-Konto, ohne Werbung und ohne Cloud-Zwang**. Alle Daten bleiben lokal auf deinem Smartphone und deiner Uhr.

---

## Was kann BeyondGlance Watch?

### Auf der Smartwatch (2 getrennte Apps + Kombi-Option)
- **Libre** (`watch-app-libre/`, `de.rapsland.beyondglance.libre`):
  - Zeigt deinen aktuellen Blutzucker (`mg/dL`), Trendpfeil, Delta, Alter und Zielbereich-Balken.
  - **2. Seite (Wischen oder Tippen):** 3-Stunden-Kurve (12 Balken, `250 / 150 / 70 mg/dL`, `-3h` bis `0m`).
  - Synct **sofort**, sobald du die App auf der Uhr öffnest; im Hintergrund stromsparend alle **20 Min.** (einstellbar).
- **Marstek** (`watch-app-marstek/`, `de.rapsland.beyondglance.marstek`):
  - Zeigt Akku-SoC (`%`), PV-Leistung (`W`), Ausgang, Netz/Akku und Tages-Ertrag (`kWh`).
  - Synct im Hintergrund stromsparend alle **30 Min.** oder **nur manuell** (einstellbar).
- Beide Watch-Apps lassen sich im Menü **Gerät → Libre & Marstek Watch-Apps** einzeln aktivieren, deaktivieren, synchronisieren und auf die Uhr installieren.

### Auf dem Smartphone (Android Companion)
- **Direkte BLE/SPP-Kopplung** (HiChain Lite) mit **Sofort-Verbindung beim App-Start** und **Auto-Reconnect** (inkl. „Verbunden“-Benachrichtigung auf der Uhr).
- **Gesundheit & Training:** Schritte, Kalorien, Distanz, 24h-Puls & Ruhepuls, SpO2, Hauttemperatur, Stress (`rrisqi_data.bin`), TruSleep-Schlafphasen (`sleep_state.bin`) und Trainings (`0x17`) — mit stromsparendem Delta-Sync.
- **Animiertes Wetter (`0x0F`):** Aktuelles Wetter + 24h/8-Tage-Vorhersage via Open-Meteo (GPS oder Stadt, kostenlos & ohne Konto) mit animierten Wettersymbolen in der App.
- **Alltags-Funktionen:** App-Benachrichtigungen + Schnellantworten, Wecker, Kontakte, Nicht-stören & Gesten, Gerät suchen, Musiksteuerung & MP3-Upload, Watchface-Manager (`.hwt`).
- **7 Sprachen + Auto:** Automatisch (Android-Systemsprache), English, Deutsch, Français, Türkçe, Español, 中文.
- **Jederzeit zurück zu Huawei Health:** Über **„Für Huawei Health freigeben“** pausierst du BeyondGlance sauber ohne Watch-Reset.

---

## Schnelleinrichtung

1. **Android-APK installieren:** `BeyondGlanceWatch_v*_debug.apk` auf dem Smartphone installieren.
2. **Bluetooth verbinden:** *BeyondGlance Watch* öffnen → Berechtigungen erteilen → Uhr auswählen und koppeln. (Die Kopplung startet danach beim Öffnen der App automatisch.)
3. **Watch-Apps installieren:** In der App unter **Gerät → Libre & Marstek Watch-Apps** bei **Libre** und **Marstek** auf **„Auf Uhr installieren“** tippen.

---

## Unterstützte Huawei-Modelle

- **Getestet & verifiziert:** **Huawei Watch GT 2 Pro** (`454×454` AMOLED).
- **Technisch kompatibel (Huawei Link v2 + JS Wear Engine, ungetestet):**
  - **Basis-Funktionen** (Verbindung, Akku, Gesundheit, Wetter, Benachrichtigungen): **Watch GT 3 / GT 3 Pro, GT Runner, GT 4, GT 5, Watch Fit 2 / 3, Watch 3 / 3 Pro, Watch 4 / 4 Pro**.
  - **Watch-Apps (`Libre` & `Marstek`):** Alle Huawei-Uhren mit LiteOS/HarmonyOS-JS-App-Support (nicht unterstützt auf älteren Modellen/Trackern ohne App-Installation wie Watch GT 1 oder Band 4–9).
  - **Hinweis für andere Uhren:** Die mitgelieferten `.bin`-Watch-Apps sind per Debug-Profil (`.p7b`) an eine bestimmte Watch-UDID gebunden — für eine andere Uhr müssen die `.bin`-Pakete mit deren eigener UDID neu signiert werden (siehe unten).

---

## Eigene Watch-Apps signieren & bauen (Windows)

Private Schlüssel und Profile liegen lokal unter `signing/` und werden **nicht** in Git eingecheckt:
1. `python tools/setup_signing.py` ausführen → erzeugt Keystore & CSR unter `signing/`.
2. In **Huawei AppGallery Connect** (<https://developer.huawei.com>) mit deiner Watch-UDID (aus **Gerät → Verbindung & Kopplung**) die `.p7b`-Debug-Profile unter `signing/profiles/` ablegen (`de.rapsland.beyondglance.libre.p7b`, `de.rapsland.beyondglance.marstek.p7b`).
3. Signierte `.bin`-Pakete bauen:
   ```powershell
   python tools/build_watch_app.py --app watch-app-libre
   python tools/build_watch_app.py --app watch-app-marstek
   ```
4. Android-App bauen & testen:
   ```powershell
   cd android-companion
   .\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
   ```
