# Akkulaufzeit der Huawei Watch GT 2 Pro mit BeyondGlance

Stand 26.12.2026 · Commit `8bf0ece` · BeyondGlance 1.19.3 · Libre 1.0.1 · Marstek 1.3.6

**Der erste Test sollte die automatische Erkennung geöffneter Watch-Apps isolieren.** Das Telefon fragt die Uhr auch bei geschlossenen Apps alle paar Sekunden ab. Als zweiter Kandidat folgt der wiederholte Abruf mehrtägiger Gesundheitsdaten. Wie viel beide zur beobachteten kürzeren Laufzeit gegenüber Huawei Health beitragen, lässt sich ohne Vergleichsmessung auf derselben Uhr nicht beziffern.

## Was im Leerlauf passiert

| Vorgang | Verhalten bei bestehender Verbindung |
|---|---|
| Erkennung geöffneter Apps | Android prüft Marstek und Libre nacheinander und wartet danach drei Sekunden. Das gilt auch nachts, bei „Manuell“ und in allen Energiesparstufen. Während eines Uploads entfallen die Prüfungen. |
| Datenquellen auf dem Telefon | Die voreingestellten 20 Minuten für Libre und 30 Minuten für Marstek betreffen Anfragen an die Android-Quell-Apps. Die Übertragung an die Uhr hängt zusätzlich vom letzten App-Kontakt ab. |
| Geöffnete Watch-App | Beim Erkennen und danach frühestens alle 15 Sekunden fordert Android frische Daten an. Nach vier Sekunden ohne erfolgreichen Push kann es den vorhandenen Datenstand senden. |
| Gesundheitsdaten | Im Normalmodus und auf Stufe 1 plant Android alle 30 Minuten einen umfangreichen Abruf ein. Auf Stufe 2 sind es 120 Minuten. Auf Stufe 3 entfällt dieser periodische Abruf. Beim Verbinden und über die Oberfläche bleiben weitere Abrufe möglich. |

Die [Erkennung in Android](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt#L1228) prüft bei Libre auch die Installationsliste. Für Marstek genügen der eingeschaltete Schalter und ein verfügbarer Fingerabdruck, den bereits das mitgelieferte Paket liefern kann. **Eine Deinstallation allein kann deshalb Marstek-Abfragen übrig lassen.** Beide Schalter sind [standardmäßig aktiv](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/data/HubStore.kt#L97).

Die [Drei-Sekunden-Schleife](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt#L1437) läuft auf dem Telefon. In den Hauptseiten von [Libre](../watch-app-libre/entry/src/main/js/default/pages/main/main.js#L145) und [Marstek](../watch-app-marstek/entry/src/main/js/default/pages/main/main.js#L109) ist kein entsprechender Dauertimer erkennbar. Sie laden gespeicherte Werte, registrieren einen Empfänger und versuchen beim Start einen Abgleich. Der Neun-Sekunden-Timer von Marstek begrenzt die Anzeige „Updating…“.

## Größenordnung der Abfragen

Die [früheren Tests am Gerät](GT2PRO_LESSONS_LEARNED.md#L35) dokumentieren für geschlossene Apps eine Antwort mit `0xCE` nach ungefähr 40 ms. Die App bleibt dabei geschlossen. Die Uhr muss dennoch die Anfrage verarbeiten und antworten. Wie lange dabei Funk und Prozessor aktiv bleiben, ist unbekannt.

Modell für 24 Stunden bei zwei aktivierten, erkennbaren und geschlossenen Apps, durchgehender Verbindung und ohne zusätzliche Wartezeiten

| Pause nach beiden Antworten | Prüfrunden pro Tag | Anfragen pro Tag, beide Apps zusammen |
|---|---:|---:|
| 3 s, aktueller Stand | ca. 28.052 | ca. 56.104 |
| 6 s | ca. 14.211 | ca. 28.421 |
| 30 s | ca. 2.872 | ca. 5.745 |
| Beide App-Schalter aus | 0 Runden mit Funkverkehr für diese Prüfung | 0 |

Rechenweg für den aktuellen Stand ist `86.400 / (3 + 2 × 0,040) × 2`. Hinzu kommt im Modell je eine Antwort. Android-Ruhezeiten, Timeouts und Verbindungsabbrüche können die tatsächliche Zahl deutlich senken. Die Rechnung zählt Protokollanfragen. Daraus folgen weder 56.104 separate Aufwachvorgänge noch ein bestimmter prozentualer Akkuverbrauch.

Die neun Nutzbytes `{"t":"p"}` werden zusammen mit Paketnamen und Fingerabdrücken [in eine Nachricht verpackt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/protocol/HuaweiFeatures.kt#L269). Mit den gebündelten Paketen ergeben sich vor Verschlüsselung und Transport 262 Byte für Libre und 266 Byte für Marstek. [Android wartet für jede Anfrage auf eine Antwort](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiSession.kt#L956).

## Weitere Ursachen getrennt prüfen

- **Gesundheitsverlauf.** [Der umfangreiche Abruf](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt#L1705) umfasst sieben Tage Messwerte und Status, sieben Tage Stress, 14 Tage Trainingsliste samt Details und bei aktiviertem TruSleep drei Tage Schlafdaten. [Die Zeitfenster werden erneut angefordert](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiSession.kt#L1361). Für Messwerte und Status gibt es jeweils eine Grenze von 128 Datenblöcken. Die reale Datenmenge hängt vom Bestand ab. Die Beschreibung als Delta-Sync im README trifft auf diesen Pfad nur eingeschränkt zu.
- **Sensoren und Display.** TruSleep, kontinuierlicher Puls, automatische SpO₂- und Stressmessung sowie Aktivierung durch Anheben sind [voreingestellt](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/data/HubStore.kt#L78). Android [sendet die Einstellungen nach dem Verbinden](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt#L2095). Für den Vergleich die tatsächlichen Einstellungen auf der Uhr abgleichen.
- **Wiederverbindungen.** Der [Verbindungsaufbau](../android-companion/app/src/main/java/de/rapsland/huaweiwatch/ble/HuaweiBleManager.kt#L864) stößt Uhrzeit, Gesundheitsdaten, je nach Einstellung Wetter, Zifferblattliste und weitere Abfragen an. Tagsüber kann die Uhr dabei vibrieren. Häufigkeit und Transportart im Protokoll erfassen. Der Manager versucht bei gekoppelten Geräten zuerst Bluetooth Classic SPP und kann auf BLE GATT zurückfallen.

## Vergleich ohne neue APK

1. Unter **Gerät → Libre & Marstek Watch-Apps** beide Intervalle für alle BeyondGlance-Durchläufe auf „Manuell“ stellen. Ursprüngliche Einstellungen vorher festhalten. Die Apps während der Messung geschlossen lassen.
2. **A** mit beiden App-Schaltern an messen. **B** mit beiden Schaltern aus messen, ohne die Apps zu deinstallieren. In B entfallen auch die Aktualisierungen der beiden Anzeigen über BeyondGlance. Wer die Libre-Anzeige benötigt, kann zuerst nur Marstek abschalten. Damit bleibt die Libre-Abfrage aktiv.
3. Möglichst je 24 Stunden mit vergleichbarem Ladestand, Zifferblatt, Display, Sensoren, Benachrichtigungen, Training und Telefonabstand vergleichen. Keine Zwischenladung. A und B möglichst in umgekehrter Reihenfolge wiederholen. Als Referenz Huawei Health separat über „Für Huawei Health freigeben“ verwenden und die Einstellungen erneut prüfen.
4. Pro Durchlauf Start- und Endstand der **Uhr**, Dauer und auffällige Wiederverbindungen notieren. Verbrauch in Prozentpunkten pro 24 Stunden berechnen mit `(Startwert − Endwert) × 24 / Stunden`. Danach die ursprünglichen Einstellungen wiederherstellen.

Liegt B wiederholt deutlich unter A, spricht das für einen relevanten Beitrag der App-Erkennung. Bleibt B deutlich über Huawei Health, als Nächstes Gesundheitsabrufe und Wiederverbindungen zählen. Ein Wechsel auf „Ultra“ ändert mehrere Einstellungen gleichzeitig und eignet sich dafür nur eingeschränkt.

## Empfohlene Änderungen nach dem Test

1. Pro App Anfragen, Antworten, Timeouts und offene Zeit zählen. Zusätzlich Umfang und Dauer der Gesundheitsabrufe sowie Wiederverbindungen aggregieren. Die stillen Prüfungen fehlen im normalen App-Log. Für diese Messung genügen Zähler ohne Nutzdaten.
2. Die Installation auch bei Marstek anhand der vorhandenen Paket- und Namensauflösung prüfen. Bei unklarem Status selten nachprüfen. Für die Erkennung einen eigenen Schalter und einen langsameren Ruhetakt anbieten. Nach einem Aktivitätssignal kurz auf drei Sekunden beschleunigen.
3. Die Öffnungserkennung auf der GT 2 Pro mitmessen. [Laut früheren Gerätetests](GT2PRO_LESSONS_LEARNED.md#L120) fehlt das Aktivitätssignal `0x09/0x0F` bei manchen Starts und die Gegenrichtung scheitert mit Fehler 2060. Eine starre Pause von 30 Sekunden kann kurze App-Aufrufe komplett verpassen. Kein automatisches `PING` verwenden, da es geschlossene Apps starten kann.
4. Beim regelmäßigen Gesundheitsabgleich nur neue Zeiträume mit kleiner Überlappung abrufen, fehlende Daten gezielt nachladen und den mehrtägigen Abgleich für Lücken oder manuelle Anforderung behalten.
