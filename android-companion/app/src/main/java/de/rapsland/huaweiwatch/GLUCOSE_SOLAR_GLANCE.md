# Glukose- und Solarwerte auf einen Blick

Stand: 30.11.2026

## Ziel

Glukose- und Marstek-Energiewerte sollen am Handgelenk schnell ablesbar sein,
ohne dass der Nutzer zum Smartphone greifen muss. Die GT 2 Pro zeigt beide
Werte in der BeyondGlance-Watch-App gemeinsam an. Die App zeigt außerdem den
Zeitstempel beziehungsweise das Alter der empfangenen Glukosedaten an.

## Datenweg

```text
LibreGlance / MarstekBeyond
          │ Android-Broadcasts
          ▼
ExternalDataReceiver → HubStore → HuaweiBleManager
                                      │ BLE / P2P
                                      ▼
                                GT 2 Pro App
```

- `ExternalDataReceiver` nimmt Aktualisierungen von LibreGlance und
  MarstekBeyond entgegen. Glukose kann zusätzlich über xDrip aktualisiert
  werden.
- `HubStore` speichert den letzten bekannten Stand lokal auf dem Smartphone.
- Bei einer aktiven Verbindung zur Uhr sendet die Companion-App aktualisierte
  Werte per Wear Engine P2P. Die Watch-App speichert den letzten Payload und
  kann ihn beim Öffnen sofort aus dem Cache anzeigen.
- Beim Öffnen der Watch-App erkennt die Companion-App sie über regelmäßige
  P2P-Pings und sendet den aktuellen Snapshot. Das Smartphone muss dafür
  erreichbar und mit der Uhr verbunden sein.

## 15-Minuten-Aktualisierung

Seit Companion-Version **1.2.18** gibt es in `HuaweiBleManager` einen
Hintergrund-Refresh: Während die Watch-Sitzung gepairt ist, fordert die App
LibreGlance und MarstekBeyond alle 15 Minuten zur Aktualisierung auf. Die
Anfragen verwenden `forceNetwork = true`. Nach acht Sekunden wird der aktuelle
Snapshot an die Uhr gesendet; eingehende Datenaktualisierungen lösen ebenfalls
einen Push aus.

Das ist ein **best-effort Refresh**, keine Garantie, dass beide Apps exakt alle
15 Minuten neue Messwerte liefern:

- Die Schleife läuft nur, solange die Companion-App als gepairt mit der Uhr
  verbunden ist. Beim Trennen wird sie beendet.
- Der Push nach acht Sekunden wartet nicht auf eine bestätigte Antwort beider
  Datenquellen. Sind diese langsamer oder nicht verfügbar, kann der Snapshot
  noch ältere Werte enthalten.
- Android kann Hintergrundausführung und Netzwerkzugriff abhängig von
  Energiesparmodus, Herstellerregeln und App-Akkueinstellungen verzögern.
  `delay(15 Minuten)` ist daher kein präziser Wecker.
- Die Daten selbst können älter als 15 Minuten sein, wenn LibreGlance,
  MarstekBeyond oder deren jeweilige Quelle keine neueren Werte bereitstellen.

Die Watch-App zeigt den letzten gespeicherten Stand dennoch direkt an. Die
Altersanzeige hilft, Cache-Daten von frisch empfangenen Werten zu unterscheiden.
Ein manueller Sync in der Watch-App kann zusätzlich eine sofortige Abfrage
anstoßen, sofern die Verbindung verfügbar ist.

## Verbindungs- und Nutzungsgrenzen

- Die Companion-App benötigt eine aktive Bluetooth-Verbindung zur GT 2 Pro,
  damit sie neue Snapshots pushen kann. Bei einem Verbindungsabbruch ist im
  aktuellen Code kein automatischer Wiederverbindungsversuch aus dem
  BLE-Abbruchpfad erkennbar; erneutes Verbinden kann erforderlich sein.
- Der Live-Modus verwendet die Companion-App als BLE-Bridge. Die Verbindung
  muss für Huawei Health freigegeben werden, wenn die Uhr stattdessen mit
  Huawei Health verbunden werden soll. In diesem Modus ist die gepairte
  Companion-Sitzung beendet und damit auch deren 15-Minuten-Schleife.
- Die Kombi-Benachrichtigung kann Werte über die Benachrichtigungsweiterleitung
  von Huawei Health anzeigen. Das ist ein anderer Modus als die
  P2P-Watch-App und bietet nicht dieselbe App-Ansicht.
- Eine Darstellung auf dem Zifferblatt selbst ist nicht Bestandteil des
  aktuellen Datenwegs. Die Werte werden in der BeyondGlance-App auf der Uhr
  angezeigt.

## Sinnvolle nächste Schritte

1. **Refresh-Verhalten robuster machen:** Auf bestätigte Aktualisierungen der
   Datenquellen warten oder deren Zeitstempel prüfen, bevor der neue Stand an
   die Uhr gesendet wird. Bei fehlender Antwort den Snapshot ausdrücklich als
   unverändert/alt kennzeichnen.
2. **Hintergrundverhalten testen:** 15-Minuten-Aktualisierung mit gesperrtem
   Smartphone, Doze-Modus und den Akku-Einstellungen der relevanten Apps
   messen. Erst anhand dieser Tests entscheiden, ob ein anderer Scheduler
   erforderlich ist. Auch WorkManager ist nicht für minutengenaue Ausführung
   gedacht.
3. **BLE-Reconnect ergänzen und testen:** Nach einem Abbruch kontrolliert
   erneut verbinden, mit begrenzten Wiederholungen und sichtbarem Fehlerstatus.
4. **Schnellzugriff prüfen:** Die BeyondGlance-App als Watch-App leicht
   erreichbar machen (zum Beispiel über eine verfügbare App-Verknüpfung der
   Uhr) und die tatsächliche Öffnungszeit im Alltag testen.

## Relevante Implementierung

- [HuaweiBleManager.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt):
  Periodischer Refresh, P2P-Präsenzprüfung und Watch-Push.
- [ExternalDataReceiver.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/service/ExternalDataReceiver.kt):
  Empfang der Datenbroadcasts.
- [HubStore.kt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/data/HubStore.kt):
  Lokaler Snapshot und Watch-Payload.
- [main.js](../watch-app/entry/src/main/js/default/pages/main/main.js):
  Watch-Cache, Live-Payload und Altersanzeige.
