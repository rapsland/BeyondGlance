# Huawei-Health-Funktionen und BeyondGlance

Stand: 30.11.2026

## Fragestellung

Kann eine eigene Companion-App Huawei Health ersetzen, damit BeyondGlance
Glukose- und Solarwerte auf der GT 2 Pro anzeigt, ohne WhatsApp und andere
Benachrichtigungen zu verlieren?

## Kurzantwort

Eine eigene Android-App kann voraussichtlich einen Teil der lokalen
Alltagsfunktionen ergänzen. Sie kann Huawei Health aber nicht vollständig
ersetzen oder dessen Cloud- und Konto-Funktionen übernehmen. Ein Großteil
der Huawei-Watch-Kommunikation ist proprietär und muss für die konkrete Uhr,
Firmware und Android-Version implementiert und praktisch getestet werden.

Die frühere Einschätzung, man könne einen bestimmten Prozentsatz der
Huawei-Health-Funktionen abdecken, ist nicht belastbar. Funktionsumfang und
Aufwand hängen von den benötigten Funktionen ab.

## Was im Projekt bereits vorhanden ist

- Die Android-App implementiert BLE-Verbindung und Huawei-Pairing für die
  GT 2 Pro.
- Die Companion-App kann die BeyondGlance-Watch-App über Wear Engine P2P mit
  Glukose- und Marstek-Daten versorgen.
- Es gibt Code zum Installieren von Watch-Apps und Watchfaces.
- Das Projekt enthält einen Watch-Benachrichtigungs-Payload-Builder und eine
  `sendWatchNotification`-Methode. Diese Methode wird derzeit nicht im
  Produktfluss aufgerufen. Das Vorhandensein des Codes allein belegt nicht,
  dass alle Benachrichtigungstypen, Symbole oder Interaktionen mit der GT 2 Pro
  korrekt funktionieren.

## Optionen, um WhatsApp und andere Benachrichtigungen zu behalten

### A. Eigene Companion-App als BLE-Verbindung und Benachrichtigungs-Bridge

Die Companion-App bleibt mit der Uhr verbunden und leitet Android-Mitteilungen
weiter. Dafür wären mindestens nötig:

1. Ein Android `NotificationListenerService`, den der Nutzer explizit in den
   Systemeinstellungen freigibt.
2. Filter für Apps, Mitteilungstypen und sensible Inhalte.
3. Eine Weiterleitung an die vorhandene Watch-Benachrichtigungsfunktion.
4. Tests auf der realen Uhr für WhatsApp, SMS, Gruppenmeldungen, Symbole,
   lange Texte, Antworten, Löschen und Duplikate.

Das ist ein plausibler Entwicklungsweg, aber kein bereits bestätigtes Feature.
Die Benachrichtigungsweiterleitung könnte sich anders verhalten als Huawei
Health. Insbesondere interaktive Antworten und herstellerspezifische
Anruf-/Nachrichtenfunktionen dürfen nicht ohne Tests als unterstützt gelten.

Wenn Huawei Health nicht mit der Uhr verbunden ist, können dessen
telefonseitige Funktionen und Cloud-Synchronisierung eingeschränkt sein. Ob
Anrufsignalisierung oder Telefonie unabhängig davon funktionieren, hängt auch
von der Bluetooth-Kopplung und den von der Uhr unterstützten Profilen ab und
muss am Gerät geprüft werden.

### B. Huawei Health bleibt verbunden; BeyondGlance-Werte als Mitteilungen

Huawei Health kann mit der Uhr verbunden bleiben, während BeyondGlance auf dem
Telefon aktualisierte Werte als Android-Benachrichtigung veröffentlicht.
Huawei Health kann diese dann wie andere Smartphone-Mitteilungen an die Uhr
weiterleiten.

Das erhält die bestehende Huawei-Health-Verbindung, stellt die Werte aber als
Benachrichtigung dar – nicht als interaktive BeyondGlance-App oder als
Zifferblatt-Komplikation. Wiederholte Zustellung aktualisierter Mitteilungen
und deren Vibration müssen mit der konkreten Huawei-Health-Konfiguration
getestet werden. Android-Hintergrundlimits können außerdem die gewünschte
15-Minuten-Aktualisierung verzögern. Details zum aktuellen Refresh-Verhalten
stehen in [GLUCOSE_SOLAR_GLANCE.md](./GLUCOSE_SOLAR_GLANCE.md).

### C. Offizielle Huawei-Wear-Engine-Integration

Eine offizielle P2P-Integration könnte eine saubere Kopplung zwischen
Smartphone-App und Watch-App ermöglichen. Die Projekt-README berichtet von
Einschränkungen für persönliche Huawei-Entwicklerkonten. Ob ein
Unternehmenszugang die nötigen Berechtigungen für dieses Projekt tatsächlich
freischaltet, muss direkt mit Huawei geklärt werden; ein Enterprise-Konto ist
keine garantierte Lösung.

### D. Huawei Health vollständig nachbauen

Das ist kein realistischer erster Schritt. Selbst wenn lokale Befehle und
Datenübertragung nachimplementiert werden, bleiben proprietäre Funktionen,
Firmware-/Kontoberechtigungen und Cloud-Synchronisierung außerhalb der eigenen
App. Gesundheitsdaten wie Schlaf, Herzfrequenz oder Trainingshistorie würden
zusätzliche Parser, Speicherung, Datenexporte und umfangreiche Tests erfordern.

## Was nicht als zugesichert gelten sollte

- Synchronisierung mit der Huawei-Health-Cloud oder Huawei-ID.
- Zugriff auf den offiziellen Watchface-Store, Käufe oder DRM-Inhalte.
- Offizielle Firmware-Updates über Huawei Health.
- Vollständige Gleichwertigkeit bei Wetter, Musik, Fitness, Schlaf,
  Anrufsteuerung oder Nachrichtenantworten.
- Exakte 15-Minuten-Aktualisierung unter Android-Hintergrund- und
  Energiesparbedingungen.

## Empfehlung

Zuerst sollte entschieden werden, was unbedingt erhalten bleiben muss:

- **Volle BeyondGlance-App mit Messwerten plus WhatsApp-Mitteilungen:**
  Option A als begrenzten Prototyp umsetzen. Zunächst nur ausgewählte
  Benachrichtigungen weiterleiten und auf einer GT 2 Pro praktisch testen.
  Vor Entwicklungsbeginn klären, welche Huawei-Health-Funktionen während der
  eigenen BLE-Verbindung tatsächlich fehlen.
- **Huawei Health, Telefon- und Fitnessfunktionen priorisieren:**
  Option B zuerst testen. BeyondGlance veröffentlicht aktualisierte
  Kombi-Mitteilungen; Huawei Health bleibt mit der Uhr gekoppelt. Das ist
  einfacher, bietet aber keine eigene Watch-App-Ansicht.
- **Cloud-Sync und alle Huawei-Health-Funktionen unverzichtbar:**
  Huawei Health als primäre Verbindung beibehalten. Eine vollständige
  unabhängige Ersatz-App ist dafür nicht zu empfehlen.

## Vor einem Prototyp zu verifizieren

1. Kann die GT 2 Pro während einer Verbindung mit BeyondGlance parallel die
   gewünschten Android-Benachrichtigungen empfangen?
2. Welche Typen von Watch-Mitteilungen akzeptiert die konkrete Firmware, und
   wie werden App-ID, Symbole, Vibration und lange Texte dargestellt?
3. Welche Bluetooth-Profile und Funktionen funktionieren, wenn Huawei Health
   getrennt ist?
4. Wie verhalten sich Sensoraufzeichnung, lokaler Speicher und Synchronisierung,
   wenn die Uhr mehrere Tage nicht mit Huawei Health verbunden ist?
5. Ist die Benachrichtigungsweiterleitung datenschutzgerecht konfiguriert?
   Android gewährt einem Notification Listener weitreichenden Zugriff auf
   Mitteilungsinhalte.

## Relevante Implementierung

- [HuaweiSession.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiSession.kt):
  Watch-Pairing, P2P und derzeit nicht produktiv angebundene
  `sendWatchNotification`-Methode.
- [HuaweiAuth.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/protocol/HuaweiAuth.kt):
  Watch-Benachrichtigungs-Payload-Builder.
- [HuaweiBleManager.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt):
  BLE-Verbindung, P2P-Push und Verbindungstrennung zur Freigabe für Huawei
  Health.
- [AndroidManifest.xml](../android-companion/app/src/main/AndroidManifest.xml):
  Android-Komponenten und Berechtigungen; ein `NotificationListenerService`
  ist derzeit nicht deklariert.
