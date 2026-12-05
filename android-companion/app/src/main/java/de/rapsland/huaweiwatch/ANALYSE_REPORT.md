# Analyse-Report: Werteanzeige auf der GT 2 Pro

Stand: 30.11.2026 · Basis: Code-Stand `be62579`, [GLUCOSE_SOLAR_GLANCE.md](./GLUCOSE_SOLAR_GLANCE.md),
[HUAWEI_HEALTH_ALTERNATIVES.md](./HUAWEI_HEALTH_ALTERNATIVES.md)

Dieser Report prüft die Aussagen beider Dokumente gegen den Quellcode, ergänzt
fehlende Befunde und priorisiert die Vorschläge. Alle Aussagen beruhen auf
Code-Analyse; nichts davon wurde auf einer realen Uhr gemessen.

## 1. Zusammenfassung

- Das Ziel „Werte ablesen, ohne das Handy herauszunehmen“ ist mit der
  bestehenden Architektur grundsätzlich erreichbar.
- Der größte praktische Engpass ist nicht der 15-Minuten-Takt, sondern die
  **Verbindungsstabilität**. Nach einem BLE-Abbruch gibt es keinen
  automatischen Reconnect, und alle Refresh-Mechanismen hängen an einer
  bestehenden Verbindung.
- Ein bisher nicht dokumentierter Punkt ist der **Dauer-Ping alle 3 Sekunden**
  an die Uhr, solange die Verbindung besteht. Das ist ein wahrscheinlicher
  Akku-Verbraucher auf Uhr und Handy.
- Für den Konflikt mit WhatsApp und Huawei Health gibt es keine Lösung ohne
  Kompromiss. Die günstigste Reihenfolge ist: zuerst den Huawei-Health-Modus mit
  Kombi-Benachrichtigung testen, da er wenig Aufwand erfordert. Erst danach
  sollte eine eigene Benachrichtigungs-Bridge entwickelt werden.

## 2. Prüfung der bisherigen Befunde

### Bestätigt

| Aussage | Beleg im Code |
|---|---|
| 15-Min-Refresh läuft nur bei bestehender Verbindung | `startPeriodicSourceRefreshLoop` nutzt `while (session.isPaired)` |
| Push nach festen 8 s, ohne auf Antworten der Datenquellen zu warten | `delay(8_000L)` und danach `pushSnapshotToWatch` |
| Kein automatischer Reconnect nach BLE-Abbruch | `onConnectionStateChange` → `disconnectInternal`, kein Retry |
| `sendWatchNotification` existiert, wird aber nie aufgerufen | einzige Fundstelle ist die Definition in `HuaweiSession` |
| Kein `NotificationListenerService` vorhanden | nicht im Manifest deklariert |
| Kombi-Benachrichtigung nutzt `setOnlyAlertOnce(true)` | `BeyondGlanceApp.updateMirrorNotificationIfEnabled` |

### Zu korrigieren oder zu präzisieren

1. **Kombi-Benachrichtigung im Huawei-Health-Modus:** Die Dokumente legen nahe,
   dass sie ohne die 15-Minuten-Schleife nicht aktualisiert wird. Das stimmt nur
   teilweise. `ExternalDataReceiver` ruft `updateMirrorNotificationIfEnabled`
   bei **jedem** eingehenden Broadcast auf, unabhängig von der BLE-Verbindung.
   Ob die Werte aktuell bleiben, hängt also davon ab, ob LibreGlance und
   MarstekBeyond **von sich aus** regelmäßig senden. Das liegt außerhalb dieses
   Repos und muss dort geprüft werden.
2. **Doze und `delay()`:** Die These, der Timer laufe im Tiefschlaf nicht
   weiter, ist plausibel, aber unbelegt. Eine aktive BLE-Verbindung und
   eingehende Pakete wecken die CPU regelmäßig. Wichtiger ist ein anderer
   Punkt: Selbst wenn BeyondGlance pünktlich anfragt, müssen **LibreGlance und
   MarstekBeyond** dann Netzwerkzugriff erhalten. Für diese Apps gelten die
   Doze-Beschränkungen unabhängig vom Foreground-Service von BeyondGlance.
3. **Latenz beim Öffnen der Watch-App:** Die genannten „0,5–3 s“ sind zu
   optimistisch. Die Erkennung erfolgt über einen Ping alle 3 s mit 2 s Timeout,
   also im ungünstigen Fall nach etwa 5 s. Der erste Push enthält den
   vorhandenen Snapshot; frische Quelldaten folgen erst, wenn die Quell-Apps
   antworten.
4. **README-Abweichungen:** Die README nennt „10 Balken“, `applyBars` in
   `main.js` zeigt aber 5 Balken (jeden zweiten Wert). Die „~0,3 s“
   Antwortzeit gilt nur für einen manuellen Sync-Tipp, nicht für das Öffnen
   der App.

### Nicht belegt – nicht als Fakten übernehmen

Im Gesprächsverlauf wurden Aussagen gemacht, die weder im Code noch in den
Dokumenten belegt sind. Die Dokumente haben sie zu Recht nicht übernommen:

- konkrete Huawei-Service-IDs für Wetter, Musik, Wecker oder „Telefon suchen“,
- eine Abdeckung von „80–90 %“ der Huawei-Health-Funktionen,
- die Belegung der unteren Uhr-Taste mit einer Drittanbieter-App,
- Telefonie über HFP ohne Huawei Health,
- die Freischaltung von Wear Engine über ein Enterprise-Konto.

Jeder dieser Punkte muss vor einer Entscheidung an der Uhr beziehungsweise bei
Huawei verifiziert werden.

## 3. Zusätzliche Befunde

### 3.1 Dauer-Ping alle 3 Sekunden (hohe Priorität)

`startWatchAppPresenceLoop` sendet bei bestehender Verbindung **alle 3 s** einen
verschlüsselten P2P-Ping an die Uhr. Das passiert unabhängig davon, ob die
Watch-App geöffnet ist. Das ergibt etwa 28.800 Pings pro Tag. Der Einfluss auf
die Akkulaufzeit wurde nicht gemessen, ist aber für eine Uhr mit einer
typischen Laufzeit von etwa zwei Wochen voraussichtlich relevant.

Dabei existiert bereits eine bessere Lösung, die nicht genutzt wird.
`handleWatchP2pMessage` reagiert auf `t: "hello"` mit einem sofortigen Push und
einem Quell-Refresh. Die Watch-App sendet beim Öffnen aber kein `hello`. Wenn
`main.js` nach `bridge.start(...)` ein `hello` sendet, würde

- die Latenz beim Öffnen sinken, weil die Uhr den Austausch selbst anstößt,
- der Ping-Takt deutlich verlängert oder ganz entfernt werden können.

### 3.2 Externer Datenempfang ohne Absenderprüfung

Der Receiver ist `exported` und hat keine Permission. Jede App auf dem Handy
kann gefälschte Glukose- oder Energiewerte einspeisen, die dann auf der Uhr
und in der Kombi-Benachrichtigung erscheinen. Bei Glukosewerten ist das ein
Sicherheitsthema, nicht nur ein technisches Detail.

### 3.3 Medizinischer Kontext

Die Uhr zeigt Glukosewerte mit Ampelfarbe, aber **ohne Alarm** bei kritischen
Werten. Außerdem können die Werte aus dem Cache stammen. Die Anzeige
`Cache HH:mm`/`vor Xm` ist daher essenziell. Das Projekt sollte klar als
Komfortanzeige gelten und nicht als Ersatz für die Alarme der CGM-App.

### 3.4 Ungenutzte Berechtigung

`WAKE_LOCK` ist im Manifest deklariert, wird im Code aber nirgends verwendet.
Das ist harmlos, deutet aber darauf hin, dass das Hintergrundverhalten nicht
gezielt ausgelegt wurde.

## 4. Bewertung der Vorschläge

| Vorschlag | Nutzen | Aufwand | Risiko | Bewertung |
|---|---|---|---|---|
| `hello` von der Uhr + Ping-Takt reduzieren | hoch (Akku, Latenz) | klein | gering | **zuerst umsetzen** |
| BLE-Reconnect mit Backoff | hoch | klein–mittel | gering | **zuerst umsetzen** |
| Receiver absichern (Permission/Signatur) | mittel–hoch | klein | gering | **zuerst umsetzen** |
| Kombi-Benachrichtigung im Huawei-Health-Modus testen | hoch für WhatsApp-Frage | klein (Test) | gering | **vor jeder Neuentwicklung** |
| Refresh auf Quell-Zeitstempel warten lassen | mittel | klein | gering | sinnvoll |
| Notification-Bridge (Option A) | hoch, falls Test B scheitert | mittel | mittel (Datenschutz, Firmware-Verhalten) | nach dem Test von B |
| AlarmManager/WorkManager für den Takt | unklar | mittel | mittel | erst nach Messung |
| Offizielles Wear Engine (Option C) | hoch | organisatorisch hoch | ungewiss | nur bei Huawei anfragen |
| Huawei Health nachbauen (Option D) | – | sehr hoch | hoch | **nicht empfohlen** |

Zur Notification-Bridge: Ein `NotificationListenerService` liest **alle**
Benachrichtigungen des Handys mit. Falls er umgesetzt wird, sollte er nur
Apps auf einer expliziten Allowlist weiterleiten und Inhalte weder loggen noch
speichern. Die aktuelle `appendLog`-Funktion schreibt Texte ins Android-Log und
dürfte dafür nicht verwendet werden.

## 5. Empfohlener Fahrplan

**Phase 1 – Stabilisieren (vor jeder neuen Funktion)**

1. Watch-App sendet beim Öffnen `{ t: "hello" }`; der Ping-Takt wird
   reduziert, zum Beispiel auf 30–60 s, oder entfernt.
2. Automatischer Reconnect nach `STATE_DISCONNECTED` mit begrenztem Backoff,
   aber nicht nach einer bewussten Freigabe für Huawei Health.
3. `ExternalDataReceiver` mit einer Signature-Permission absichern, die
   LibreGlance und MarstekBeyond beim Senden verwenden.

**Phase 2 – WhatsApp-Frage klären (Test, kein Code)**

4. Huawei Health verbunden lassen, Kombi-Benachrichtigung aktivieren und einen
   Tag lang beobachten:
   - Kommen aktualisierte Werte auf der Uhr an, oder nur die erste Meldung?
   - Senden LibreGlance und MarstekBeyond selbstständig, und wie oft?
   - Wie störend ist die Vibration pro Update?
5. Ergebnis:
   - Funktioniert es, bei Bedarf nur `setOnlyAlertOnce` oder
     Repost-Logik anpassen. Damit ist das Ziel mit minimalem Aufwand erreicht.
   - Funktioniert es nicht, Phase 3.

**Phase 3 – Nur bei Bedarf**

6. Prototyp der Notification-Bridge für nur WhatsApp, mit Allowlist, ohne
   Logging, getestet auf der GT 2 Pro.

**Begleitend messen**

- Akkuverbrauch von Uhr und Handy über 24 h, vor und nach Phase 1.
- Tatsächliche Abstände der Quell-Updates bei gesperrtem Handy.

## 6. Offene Fragen

- Welche Funktionen von Huawei Health fallen weg, solange BeyondGlance die
  Verbindung hält? Das muss an der Uhr geprüft werden, nicht theoretisch.
- Kann die GT 2 Pro mit der aktuellen Firmware die Watch-App per Taste oder
  Verknüpfung starten?
- Ist ein anderes Zifferblatt- oder Uhrenmodell langfristig eine Option? Echte
  Datenfelder direkt auf dem Zifferblatt bietet LiteOS für Drittanbieter
  nicht.
