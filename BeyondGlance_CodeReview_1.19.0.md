# BeyondGlance Watch · Funktionsprüfung des Android-Companions 1.19.0

24. Dezember 2026 · Huawei Watch GT 2 Pro · Grundlage ist der hochgeladene Quellstand in android-companion-review.zip.

**Empfehlung für die nächste Version** — Zuerst die Empfängerwahl bei Schnellantworten und die Integrität der Synchronisation korrigieren. Beides kann ohne sichtbare Fehlermeldung zu einem falschen Ergebnis führen. Die bestehende Verbindungs- und Protokollimplementierung kann dabei erhalten bleiben.

## Prüfumfang und Grenzen

Das Archiv enthält 29 Kotlin-Dateien im Hauptquellbaum und drei Testdateien mit 30 Testmethoden. Die Version stammt aus android-companion/version.properties. Das ältere Handoff beschreibt 1.7.16, die beigefügten Lessons Learned nennen 1.16.2. Für die Befunde gilt der Code aus dem Archiv. Die Dateinamen unten beziehen sich auf android-companion/app/src/main/java/de/rapsland/huaweiwatch/ und dessen Unterordner.

Statische Prüfung der genannten Codepfade und separate Python-Nachbildung des Dateiempfangs. Kein SDK 35, keine lokale Gradle-Distribution und keine gekoppelte Uhr in der Prüfumgebung. Die Android-Tests wurden nicht ausgeführt. Die unter „Test“ genannten Fälle sind Abnahmekriterien, mit Ausnahme der ausdrücklich ausgewiesenen Modellversuche. Quellcode, Versionsnummer und Watch-Apps blieben unverändert.

## 1 · Vor der nächsten Freigabe

### 01 · Schnellantwort kann den falschen Chat erreichen

**Fundstellen** — service/WatchNotificationListenerService.kt 110, 160–175, 331–345 · ble/HuaweiBleManager.kt 1313–1323 und 2332–2334 · ui/DeviceExtraScreens.kt 589–624.

Eine Nachricht von A wird zwischengespeichert. Während der Nutzer die Antwort auswählt, kommt eine Nachricht von B. Der Listener fügt B an Position 0 ein. Sowohl die Schaltfläche auf dem Telefon als auch der P2P-Befehl verwenden beim Senden Position 0. Der übermittelte Index wählt die Textvorlage. Bei ungültigem Index wird sogar die erste Vorlage verwendet. Die Anzeige des Empfängers nach dem Senden kommt zu spät.

**Änderung** — Beim Auswählen die konkrete Benachrichtigung samt zugehöriger Antwortaktion und Revision festhalten. Vor dem Senden den Empfänger anzeigen und die Zuordnung erneut prüfen. Bei entfernter Nachricht, fehlender Zuordnung oder ungültiger Vorlage abbrechen. Solange die Uhr nur einen Vorlagenindex liefert, bei mehrdeutigem Ziel keine automatische Antwort versenden. Das ist zunächst allein im Companion möglich.

**Test** — Mit simulierten Antwortaktionen A auswählen, B eintreffen lassen und senden. Nur A darf angesprochen werden. Nach Entfernen von A darf keine Aktion ausgelöst werden. Auch einen ungültigen Vorlagenindex testen.

### 02 · Unvollständige oder verschobene Datei kann als abgeschlossen gelten

**Fundstellen** — protocol/HuaweiCompanionFeatures.kt 1004–1014 · ble/HuaweiSession.kt 216–243, 330–334 und 1714–1751 · protocol/HuaweiExtendedFeatures.kt 296–317.

Der Parser liest Offset und Paketnummer. Der Empfänger prüft beim Anhängen nur die Datei-ID. Die nächste Anfrage leitet er aus der Summe eingetroffener Bytes ab. Eine Länge größer oder gleich der Sollgröße reicht zum Abschließen. Zusätzlich beendet eine eingehende Gerätestatusmeldung im betreffenden Zweig den aktiven Abruf ohne Längen- oder Statusprüfung. Der Stressparser prüft Version 3, ignoriert aber das deklarierte Längenfeld und einen unvollständigen Rest.

**Korrektur zur Voranalyse** — Der Companion setzt die Datei bereits vor dem Parsen zusammen und nutzt die ausgehandelte Blockgröße. Geteilte Datensätze sind damit grundsätzlich abgedeckt. Es fehlt die Prüfung der tatsächlich empfangenen Bereiche.

**Modellversuch** — Synthetische v3-Datei mit 234 Datensätzen. Der Versuch bildet den Empfang vorgegebener Rückrufe und den Parserfilter nach. Er sagt nichts über die Häufigkeit auf der Uhr oder die Antwort auf eine veränderte Folgeanfrage aus.

| Eingabe | Gepufferte Bytes beim Abschluss | Akzeptierte Datensätze | Erwartetes Verhalten |
|---|---:|---:|---|
| Regulärer Verlauf | 15.492 | 234 | Übernehmen |
| Block bei Offset 1.944 durch Wiederholung von Offset 972 ersetzt | 15.492 | 219 | Lücke erkennen und fehlenden Block nachfordern |
| Zusätzliche Wiederholung von Offset 972 | 15.552 | 29 | Wiederholung ignorieren, danach 234 Einträge |
| Letzter Datensatz fehlt, Transportgröße angepasst, Header unverändert | 15.426 | 233 | Widerspruch melden |
| Ein zusätzliches Byte mit angepasstem Header | 15.493 | 234 | Ungültige Satzlänge melden |

**Änderung** — Pro Transfer die nächste erwartete Position führen. Für das dokumentierte Ein-Block-Verfahren nur lückenlos passende Daten übernehmen. Bei mehrteiligen Antworten die Bedeutung von Offset und Paketnummer anhand eines Mitschnitts prüfen. Identische Wiederholungen ignorieren, widersprüchliche Bereiche ablehnen, eine Lücke begrenzt nachfordern oder die Datei neu starten. Gerätestatus nur dem passenden Vorgang zuordnen. Erfolg setzt vollständige Abdeckung und exakte Länge voraus. Für das dokumentierte v3-Format muss die Nutzlänge im Header zur Dateigröße minus 48 passen und durch 66 teilbar sein. Bei Fehler den letzten gültigen Stand erhalten.

**Testhinweis** — Der vorhandene Test periodRriBinParsesVersion3StressRecords lässt das Längenfeld auf null. Bei Einführung der Prüfung den Testheader vervollständigen. Die früher gelieferten JSON-Beispiele vergleichen Startzeiten. WatchStress verwendet für timestampSec die Endzeit, im synthetischen Beispiel also Start plus 56 Sekunden.

### 03 · Parallele Abrufe können sich gegenseitig überschreiben

**Fundstellen** — ble/HuaweiBleManager.kt 1411–1414, 1627–1648, 2325–2329 · ble/HuaweiSession.kt 78–96, 186–192, 448–470, 1726–1747.

Manuelle Aktualisierung, Trainingsansicht und Zeitsteuerung können gleichzeitig einen vollständigen Abruf starten. Es gibt nur einen aktiven filePullState. Ein zweiter Abruf kann den ersten verdrängen. Bei gleichen Service- und Kommando-IDs erhält der erste passende wartende Aufruf die Antwort. Die Sperre beim Schreiben einzelner Frames schützt nicht den gesamten Vorgang.

**Änderung** — Gleichzeitige Health-Anforderungen auf einen laufenden Job zusammenführen. Dateiabrufe von der Anfrage bis zum Abschluss serialisieren. Wo keine eindeutige Antwort-ID existiert, nur eine gleichartige Anfrage gleichzeitig zulassen. Einen Verbindungswechsel erkennen und Ergebnisse des alten Jobs verwerfen. Coroutine-Abbruch weiterreichen.

**Test** — Zeitsteuerung, Trainingsabruf und manuelle Aktualisierung gleichzeitig starten. Nur ein vollständiger Abruf darf laufen. Verbindung nach dem zweiten Block trennen und neu aufbauen. Eine verspätete Antwort des alten Abrufs darf den neuen nicht abschließen.

## 2 · Datenqualität und Darstellung

| Nr. | Befund und Quellstelle | Änderung und Abnahmetest |
|---|---|---|
| 04 | **Gestern erscheint als heute.** HuaweiBleManager.kt 1830–1856 sucht bei null Schritten, Kalorien oder Distanz den ersten positiven Wert der mehrtägigen Liste. | Gültige Nullwerte erhalten. Ersatz nur aus dem Eintrag für das heutige lokale Datum. Gestern 8.400 Schritte, heute 0 muss heute 0 ergeben. Fehlende Daten separat anzeigen. |
| 05 | **Ein fehlgeschlagener Abruf kann als frisch gelten.** HuaweiBleManager.kt 1646–1675, 1785–1792 und 1924–1959 setzt den Zeitstempel des vollständigen Abrufs bereits vor der Auswertung. Bei weiterhin bestehender Verbindung kann ein leerer Abruf einen neuen Snapshot mit aktueller Zeit, Nullwerten und Erfolgsmeldung erzeugen. HubStore.kt 120–123 speichert ihn vollständig. | Erfolgszeit pro Bereich erst nach dem Speichern aktualisieren. Bei Ausfall aller Antworten den alten Stand erhalten. Bei erfolgreichem Schritt-, aber fehlgeschlagenem Stressabruf nur Schritte aktualisieren. |
| 06 | **Stressersatz hängt von der ersten Antwort ab.** HuaweiSession.kt 1591–1606 und 1623–1631 beendet den Abruf bei Timeout oder fehlendem TLV vor dem Dateiabruf. Bei einer gültigen Antwort ohne Werte wird Datei 16 dagegen genutzt. | Bei bestehender Verbindung und bekanntem GT-2-Pro-Profil Datei 16 direkt nutzen oder auch bei ausbleibender Indexantwort versuchen. Bei echter Trennung abbrechen. Beide Fälle getrennt testen. |
| 07 | **Trainings können aus dem Verlauf verschwinden.** HuaweiSession.kt 1634–1660 lädt höchstens 25 Detaildatensätze. HuaweiBleManager.kt 1761–1783 kombiniert sie mit Statussegmenten und unterdrückt Ersatzwerte innerhalb von 180 Sekunden. HubStore.kt 159–162 ersetzt die gesamte Liste bereits bei einem einzigen Ergebnis. | Gültige Einträge anhand Gerätebezug, ID und Startzeit aktualisieren. Fehlende Detailantworten offenhalten. Mit 30 IDs und fünf Timeouts prüfen, dass alte Details erhalten bleiben und später ergänzt werden. |
| 08 | **Aktivitätssegmente zählen als Training.** HuaweiExtendedFeatures.kt 432–460 erzeugt bereits ab fünf Minuten Gehen, Laufen, Radfahren oder Steigen einen Ersatzdatensatz. WorkoutScreens.kt 196–201 zeigt die Quelle im Detail an. | Aufgezeichnete Trainings und erkannte Aktivitäten getrennt zählen. Die im älteren Protokoll genannten 144 Einträge belegen keine 144 aufgezeichneten Trainings. Zwei kurze Wege und ein gestartetes Workout müssen getrennt erkennbar sein. |
| 09 | **Atemqualität trotz fehlender Messung.** HuaweiExtendedFeatures.kt 592–642 verwendet bei fehlendem SpO₂-Minimum 88 als Ausgangswert. HuaweiBleManager.kt 1855–1864 kann sogar ein Minimum eines anderen Tages einsetzen. HealthScreens.kt 263–266 zeigt die Zahl an. | Fehlt das nächtliche Messfenster, keinen Zahlenwert ausgeben. Eigene Berechnungen klar kennzeichnen. Bei vorhandenem Schlaf, fehlendem SpO₂ und null Wachminuten darf kein Wert 88/100 erscheinen. |
| 10 | **Erfundener zeitlicher Schlafverlauf.** HuaweiBleManager.kt 1866–1892 und 1970–1993 verteilt Summen ohne echte Segmente auf vier Zyklen. HealthScreens.kt 303–307 und 392–398 zeigt die Kurve mit einem allgemeinen Hinweis. Die vorhandene Funktion für Datei 15 in HuaweiSession.kt 1670 wird nicht aufgerufen. | Ohne Zeitsegmente ausschließlich Summen zeigen. REM, Schlafscore und Phasen je nach Herkunft kennzeichnen. Datei 15 erst nach Vergleich derselben Nacht mit der Uhr und Huawei Health ergänzen. |
| 11 | **Wettererfolg trotz fehlender Vorhersage.** HuaweiSession.kt 1278–1343 protokolliert GPS- und Vorhersageantworten, bewertet für den Rückgabewert allein das aktuelle Wetter. HuaweiBleManager.kt 1606–1624 meldet anschließend auch die Stunden- und Tageszahl als gesendet. | Ergebnisse für Download, aktuelle Bedingungen, Standort und Vorhersage getrennt führen. Bei erfolgreichem aktuellen Wetter und Vorhersage-Timeout nur Teilerfolg melden. Die bestätigte Befehlsfolge beibehalten. |

## 3 · Energie und Benachrichtigungen

### 12 · Wechsel der Sparstufe ist vom vorherigen Modus abhängig

**HubStore.kt 358–437, DeviceScreens.kt 1141–1166, HuaweiBleManager.kt 2011–2033.** Die Einstellungen werden beim Eintritt gesichert, aber nur bei Stufe 0 wiederhergestellt. Stufe 2 übernimmt nach Stufe 3 den abgeschalteten Dauerpuls und die deaktivierten Benachrichtigungen. Stufe 1 kann das deaktivierte Wetter aus Stufe 2 behalten. Das widerspricht der Beschreibung in der Oberfläche.

Jede Stufe aus den gesicherten persönlichen Normalwerten ableiten. Dann nur die Einschränkungen der Zielstufe anwenden. Alle Übergänge prüfen. Bei identischen Normalwerten müssen 0 → 2 und 0 → 3 → 2 dieselben Einstellungen ergeben. Persönlich deaktivierte Funktionen dürfen dabei nicht aktiviert werden.

### 13 · Batterieabfrage wiederholt sich zu häufig

**HuaweiBleManager.kt 1366–1421 und 1425–1435.** Der Fünf-Minuten-Takt prüft im Sparmodus nach 30 Minuten die Batterie. Der Zweig aktualisiert den dafür verwendeten Zeitstempel nicht. Auf Stufe 3 bleibt die Bedingung danach dauerhaft erfüllt. Auf Stufe 2 setzt erst der nächste volle Abruf den Zeitstempel zurück. Zusätzlich läuft bei aktivierten Apps die separate Erkennung geöffneter Watch-Apps weiter.

Eine eigene monotone Zeit für Batterieabfragen führen. Bei simulierten 120 Minuten auf Stufe 3 ohne Unterbrechung entstehen beim idealisierten Takt 19 statt vier Abfragen. Den tatsächlichen Stromverbrauch auf dem Gerät messen. Die stille DATA-Abfrage für das Öffnen der App erhalten und ihre Häufigkeit getrennt bewerten. Keine Weckbenachrichtigungen und kein Hintergrund-PING einführen.

### 14 · Eine bereits entfernte Nachricht kann auf der Uhr verbleiben

**WatchNotificationListenerService.kt 110–132, HuaweiBleManager.kt 1546–1559.** Die Zuordnung zur Uhr wird erst im asynchronen Rückruf gespeichert. Entfernt Android die Nachricht vorher, findet die Löschfunktion keinen Eintrag. Der spätere Rückruf trägt die inzwischen entfernte Nachricht wieder ein.

Vor dem Senden einen ausstehenden Eintrag mit Revision anlegen. Bei zwischenzeitlicher Entfernung nach dem Rückruf sofort die passende Uhrenmeldung löschen. Mit künstlich verzögertem Rückruf und erneuter Nachricht unter demselben Schlüssel testen.

## 4 · Reihenfolge für die Umsetzung

1. **Kommunikation und Dateiintegrität** — Befunde 01–03 und 14. Empfängerbindung, vollständige Übertragung und genau ein laufender Abruf.
2. **Verlässliche Historie** — Befunde 04–08. Tagesgrenzen, Teilerfolg, Stressersatz und dauerhafte Trainingszuordnung.
3. **Aussagekräftige Anzeige** — Befunde 09–11. Schätzungen und fehlende Werte sichtbar machen. Wetterbestätigung nach Teilvorgang.
4. **Energiesparmodi** — Befunde 12–13. Zustandsübergänge und Zeitsteuerung mit simulierter Uhr prüfen.

Nach Änderungen die Companion-Version gemäß Projektvorgabe erhöhen und die vorhandenen Tests sowie den Debug-Build ausführen. Für die Geräteabnahme je einen wiederholten Sync, eine Unterbrechung, einen Tageswechsel und zwei parallele Chatverläufe mit Testkontakten protokollieren. Den vorhandenen Auto-Reconnect mit gestaffelten Wartezeiten (HuaweiBleManager.kt 635–669) beibehalten und mit dem neuen Abbruchverhalten prüfen.
