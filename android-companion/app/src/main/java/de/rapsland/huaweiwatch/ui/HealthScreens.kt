package de.rapsland.huaweiwatch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Bloodtype
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.SelfImprovement
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.MarketOverviewParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun HealthHomeTab(
    hub: HubState,
    ble: BleUiState,
    onOpen: (Screen) -> Unit
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val statusLine = if (ble.isPaired) tr("GT 2 Pro connected", "GT 2 Pro verbunden") else tr("Not connected", "Nicht verbunden")
    val syncFormat = remember { SimpleDateFormat("dd.MM. HH:mm", Locale.GERMANY) }
    fun syncTime(key: String) = hub.health.syncedAt[key]?.let { " · Sync ${syncFormat.format(Date(it))}" }.orEmpty()

    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(statusLine, fontSize = 12.sp, color = Color(0xFF9CA3AF))

        val distKm = hub.health.today("distance", hub.health.distanceMeters)?.let { String.format(Locale.GERMANY, "%.2f", it / 1000.0) } ?: "–"
        MetricCard(
            title = strings.activityTitle,
            value = if (hub.health.hasValue) "${hub.health.today("steps", hub.health.steps) ?: "–"} ${strings.stepsUnit}" else "-- ${strings.stepsUnit}",
            subtitle = if (hub.health.hasValue) "${hub.health.today("calories", hub.health.caloriesKcal) ?: "–"} kcal · $distKm km" else strings.syncFromWatch,
            accent = Color(0xFF34D399),
            icon = Icons.AutoMirrored.Filled.DirectionsWalk,
            onClick = { onOpen(Screen.ACTIVITY) }
        )

        val hrSubtitle = buildString {
            if (hub.health.heartRateTimestampSec > 0L) {
                append("${tr("Last reading", "Letzte Messung")} ${timeFmt.format(Date(hub.health.heartRateTimestampSec * 1000L))}")
            } else {
                append(tr("Current reading & daily timeline", "Aktuelle Messung & Tagesverlauf"))
            }
            if (hub.health.restingHrBpm > 0) {
                append(" · ${tr("Resting HR", "Ruhepuls")} ${hub.health.restingHrBpm} bpm")
            }
        }
        MetricCard(
            title = strings.heartRateTitle,
            value = if (hub.health.heartRateBpm > 0) "${hub.health.heartRateBpm} bpm" else "-- bpm",
            subtitle = hrSubtitle + syncTime("pulse"),
            accent = Color(0xFFF87171),
            icon = Icons.Default.Favorite,
            onClick = { onOpen(Screen.HEART) }
        )

        val sleepValue = if (hub.health.sleepScore > 0) {
            "${hub.health.formattedSleep()} · ${tr("Calculated score", "Berechneter Score")} ${hub.health.sleepScore}"
        } else {
            hub.health.formattedSleep()
        }
        MetricCard(
            title = strings.sleepTitle + syncTime("sleep"),
            value = sleepValue,
            subtitle = if (hub.health.deepSleepMinutes > 0 || hub.health.shallowSleepMinutes > 0 || hub.health.awakeSleepMinutes > 0) {
                val remPart = if (hub.health.remSleepMinutes > 0) " · ${tr("REM est.", "REM geschätzt")} ${hub.health.remSleepMinutes}m" else ""
                "${tr("Deep", "Tief")} ${hub.health.deepSleepMinutes}m · ${tr("Light", "Leicht")} ${hub.health.shallowSleepMinutes}m$remPart · ${tr("Awake", "Wach")} ${hub.health.awakeSleepMinutes}m"
            } else {
                strings.sleepTitle
            },
            accent = Color(0xFF818CF8),
            icon = Icons.Default.Bedtime,
            onClick = { onOpen(Screen.SLEEP) }
        )

        val spo2Value = if (hub.health.latestSpo2Pct > 0) "${hub.health.latestSpo2Pct}% SpO2" else "--% SpO2"
        val spo2Subtitle = buildString {
            if (hub.health.minSpo2Pct > 0) {
                append("Min ${hub.health.minSpo2Pct}%")
            } else {
                append(tr("Blood oxygen", "Blutsauerstoff"))
            }
            if (hub.health.skinTempC > 20f) {
                append(" · ${tr("Skin", "Haut")} ${String.format(Locale.GERMANY, "%.1f°C", hub.health.skinTempC)}")
            }
        }
        MetricCard(
            title = strings.spo2TempTitle,
            value = spo2Value,
            subtitle = spo2Subtitle + syncTime("spo2"),
            accent = Color(0xFF06B6D4),
            icon = Icons.Default.MonitorHeart,
            onClick = { onOpen(Screen.SPO2_TEMP) }
        )

        val stressValue = if (hub.health.latestStressScore > 0) {
            "${hub.health.latestStressScore} · ${stressLabelDe(hub.health.latestStressScore)}"
        } else {
            "--"
        }
        val stressSub = if (hub.health.avgStressScore > 0) {
            "Ø ${hub.health.avgStressScore}"
        } else {
            tr("Stress history & daily average", "Stressverlauf & Tagesdurchschnitt")
        }
        MetricCard(
            title = strings.stressTitle,
            value = stressValue,
            subtitle = stressSub + syncTime("stress"),
            accent = Color(0xFFA855F7),
            icon = Icons.Default.SelfImprovement,
            onClick = { onOpen(Screen.STRESS) }
        )

        val libreValue = if (hub.libre.hasValue) "${hub.libre.mgDl} mg/dL ${hub.libre.trendSymbol}" else "-- mg/dL"
        val libreSub = if (hub.libre.hasValue) {
            val delta = hub.libre.deltaMgDl?.let { if (it >= 0) "+$it" else "$it" } ?: "--"
            "${hub.libre.statusLabel()} ($delta) · ${hub.libre.formattedAgeDe()}"
        } else {
            strings.noLibreData
        }
        MetricCard(
            title = strings.libreTitle,
            value = libreValue,
            subtitle = libreSub,
            accent = glucoseColor(hub.libre.alertLevel()),
            icon = Icons.Default.Bloodtype,
            onClick = { onOpen(Screen.LIBRE) }
        )

        val marstekValue = if (hub.marstek.hasValue) {
            "${hub.marstek.socPercent.roundToInt().coerceIn(0, 100)}% SoC"
        } else {
            "--% SoC"
        }
        val marstekSub = if (hub.marstek.hasValue) {
            "PV ${hub.marstek.pvPowerW} W · Out ${hub.marstek.outPowerW} W"
        } else {
            strings.noMarstekData
        }
        MetricCard(
            title = strings.marstekTitle,
            value = marstekValue,
            subtitle = marstekSub,
            accent = Color(0xFF38BDF8),
            icon = Icons.Default.Bolt,
            onClick = { onOpen(Screen.MARSTEK) }
        )

        val marketSnap = hub.marketOverview
        val daxItem = marketSnap.items.firstOrNull { it.id == "dax" }
        val nasdaqItem = marketSnap.items.firstOrNull { it.id == "nasdaq" }
        val msciItem = marketSnap.items.firstOrNull { it.id == "msci_world" }
        val marketValue = if (marketSnap.hasValue) {
            listOfNotNull(
                daxItem?.let { "DAX ${MarketOverviewParser.formatChangeBp(it.changeBp)}" },
                nasdaqItem?.let { "NDX ${MarketOverviewParser.formatChangeBp(it.changeBp)}" }
            ).joinToString(" · ").ifBlank { "Stand geladen" }
        } else {
            "-- %"
        }
        val marketSub = if (marketSnap.hasValue) {
            val mw = msciItem?.let { "MSCI World ${MarketOverviewParser.formatChangeBp(it.changeBp)} · " }.orEmpty()
            "${mw}Slot ${marketSnap.slot.ifBlank { "–" }}"
        } else {
            "Tippen für Börsenübersicht & Sync"
        }
        MetricCard(
            title = "Börsenübersicht",
            value = marketValue,
            subtitle = marketSub,
            accent = Color(0xFF34D399),
            icon = Icons.AutoMirrored.Filled.ShowChart,
            onClick = { onOpen(Screen.MARKET) }
        )

        MetricCard(
            title = "Wetter",
            value = if (hub.weather.hasValue) "${hub.weather.city} · ${hub.weather.temperatureC}°C" else hub.weatherCity,
            subtitle = if (hub.weather.hasValue) {
                "Max ${hub.weather.highC}° / Min ${hub.weather.lowC}° · Open-Meteo"
            } else {
                "Tippen für Open-Meteo Wetter-Sync"
            },
            accent = Color(0xFFFBBF24),
            icon = Icons.Default.WbSunny,
            onClick = { onOpen(Screen.WEATHER) }
        )
    }
}

@Composable
internal fun SleepDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val dateFmt = remember { SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY) }
    val latestWithWindow = hub.health.historyDays.firstOrNull { it.sleepStartSec > 0L && it.sleepEndSec > it.sleepStartSec }
    val orderedDays = remember(hub.health.historyDays) { hub.health.historyDays.take(7).reversed() }
    var selectedDayIndex by remember(orderedDays) { mutableStateOf((orderedDays.size - 1).coerceAtLeast(0)) }

    // Automatically refresh sleep/health data when opening the Sleep screen if stale (> 2 min)
    androidx.compose.runtime.LaunchedEffect(ble.isPaired) {
        if (ble.isPaired) {
            bleManager.refreshHealthIfStale(maxAgeMs = 2L * 60_000L)
        }
    }

    val todayDateLabel = remember(latestWithWindow) {
        when {
            latestWithWindow != null && latestWithWindow.sleepEndSec > 0L ->
                dateFmt.format(Date(latestWithWindow.sleepEndSec * 1000L))
            latestWithWindow != null && latestWithWindow.dateIso.length >= 10 -> {
                val p = latestWithWindow.dateIso.split("-")
                if (p.size == 3) "${p[2]}.${p[1]}.${p[0]}" else latestWithWindow.dateIso
            }
            else -> dateFmt.format(Date())
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Last sleep", "Letzter Schlaf"), color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                    Text(todayDateLabel, fontSize = 12.sp, color = Color(0xFF9CA3AF))
                }
                Text(
                    if (hub.health.sleepMinutes > 0) formatDurationHhMm(hub.health.sleepMinutes) else "--:--",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF9FAFB)
                )
                if (hub.health.sleepScore > 0 || hub.health.breathingScore > 0 || hub.health.sleepEfficiencyPct > 0) {
                    val parts = buildList {
                        if (hub.health.sleepScore > 0) add("${tr("Sleep score (calc.)", "Schlaf-Score (berechnet)")}: ${hub.health.sleepScore}/100")
                        if ("sleep" in hub.health.syncedAt && hub.health.breathingScore > 0) add("${tr("Breathing quality (est.)", "Atemqualität (geschätzt)")}: ${hub.health.breathingScore}/100")
                        if (hub.health.sleepEfficiencyPct > 0) add("${tr("Efficiency", "Effizienz")}: ${hub.health.sleepEfficiencyPct}%")
                    }
                    Text(parts.joinToString(" · "), fontSize = 13.sp, color = Color(0xFFA7F3D0))
                }
                if (latestWithWindow != null) {
                    val startStr = timeFmt.format(Date(latestWithWindow.sleepStartSec * 1000L))
                    val endStr = timeFmt.format(Date(latestWithWindow.sleepEndSec * 1000L))
                    Text("${tr("Night sleep", "Nachtschlaf")}: $startStr – $endStr", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                }
                if (hub.health.napMinutes > 0 || hub.health.naps.isNotEmpty()) {
                    val nightOnlyMin = (hub.health.sleepMinutes - hub.health.napMinutes).coerceAtLeast(0)
                    Text(
                        "${tr("Total incl. naps: Night", "Gesamt inkl. Nickerchen: Nacht")} ${formatDurationHhMm(nightOnlyMin)} + Nap ${formatDurationHhMm(hub.health.napMinutes)}",
                        fontSize = 12.sp,
                        color = Color(0xFF38BDF8),
                        fontWeight = FontWeight.Medium
                    )
                    hub.health.naps.forEach { nap ->
                        val ns = timeFmt.format(Date(nap.startTimeSec * 1000L))
                        val ne = timeFmt.format(Date(nap.endTimeSec * 1000L))
                        Text(
                            "• ${tr("Nap", "Nickerchen")}: $ns – $ne (${formatDurationHhMm(nap.durationMinutes)})",
                            fontSize = 12.sp,
                            color = Color(0xFF93C5FD)
                        )
                    }
                }
                SleepStagesBar(
                    deep = hub.health.deepSleepMinutes,
                    light = hub.health.shallowSleepMinutes,
                    rem = hub.health.remSleepMinutes,
                    awake = hub.health.awakeSleepMinutes
                )
            }
        }

        if (hub.health.sleepSegments.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    val chartTitle = if (hub.health.isRemEstimated) {
                        tr("Night timeline (phases · REM estimated)", "Nachtverlauf (Phasenverlauf · REM geschätzt)")
                    } else {
                        tr("Night timeline (from watch)", "Nachtverlauf laut Uhr")
                    }
                    Text(chartTitle, color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                    SleepHypnogramChart(hub.health.sleepSegments)
                }
            }
        }

        if (hub.health.sleepMinutes > 0) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("Phase analysis & target ranges", "Phasen-Analyse & Zielbereiche"), color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                    SleepPhaseAnalysisList(
                        deep = hub.health.deepSleepMinutes,
                        light = hub.health.shallowSleepMinutes,
                        rem = hub.health.remSleepMinutes,
                        awake = hub.health.awakeSleepMinutes
                    )
                }
            }
        }

        if (orderedDays.isNotEmpty()) {
            val safeIdx = selectedDayIndex.coerceIn(0, orderedDays.lastIndex)
            val selectedDay = orderedDays[safeIdx]
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(tr("7-day sleep history", "7-Tage-Schlafverlauf"), color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                    val maxMin = maxOf(600, orderedDays.maxOfOrNull { it.totalSleepMinutes } ?: 600)
                    BarChart(
                        values = orderedDays.map { it.totalSleepMinutes },
                        labels = orderedDays.map { shortDateLabel(it.dateIso) },
                        maxValue = maxMin,
                        barColor = { Color(0xFF818CF8) },
                        yTicks = listOf(240, 480, 600),
                        yTickFormatter = { "${it / 60}h" },
                        selectedIndex = safeIdx,
                        onBarClick = { selectedDayIndex = it }
                    )

                    val dayParts = selectedDay.dateIso.split("-")
                    val displayDayDate = if (dayParts.size == 3) "${dayParts[2]}.${dayParts[1]}.${dayParts[0]}" else selectedDay.dateIso
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF0B1220), androidx.compose.foundation.shape.RoundedCornerShape(12.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(displayDayDate, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF9FAFB))
                            Text(
                                if (selectedDay.totalSleepMinutes > 0) formatDurationHhMm(selectedDay.totalSleepMinutes) else "--:--",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF818CF8)
                            )
                        }
                        val meta = buildList {
                            if (selectedDay.sleepStartSec > 0L && selectedDay.sleepEndSec > selectedDay.sleepStartSec) {
                                add("${timeFmt.format(Date(selectedDay.sleepStartSec * 1000L))} – ${timeFmt.format(Date(selectedDay.sleepEndSec * 1000L))}")
                            }
                            if (selectedDay.napMinutes > 0) add("Nap ${formatDurationHhMm(selectedDay.napMinutes)}")
                            if (selectedDay.sleepScore > 0) add("Score ${selectedDay.sleepScore}/100")
                            if (selectedDay.sleepEfficiencyPct > 0) add("Eff. ${selectedDay.sleepEfficiencyPct}%")
                        }
                        if (meta.isNotEmpty()) {
                            Text(meta.joinToString(" · "), fontSize = 12.sp, color = Color(0xFFA7F3D0))
                        }
                        if (selectedDay.totalSleepMinutes > 0) {
                            SleepPhaseAnalysisList(
                                deep = selectedDay.deepSleepMinutes,
                                light = selectedDay.lightSleepMinutes,
                                rem = selectedDay.remSleepMinutes,
                                awake = selectedDay.awakeMinutes
                            )
                        } else {
                            Text(tr("No sleep data for this day", "Keine Schlafdaten für diesen Tag"), fontSize = 12.sp, color = Color(0xFF9CA3AF))
                        }
                    }
                }
            }
        }

        val noteText = tr(
            "Timeline shows sleep stages distributed over the recorded sleep window. REM is estimated. If detailed watch segments are missing, stages are synthesized from watch totals. Sleep score is calculated and breathing quality is estimated from nightly SpO₂ only.",
            "Der Verlauf zeigt Zeitabschnitte der Uhr. REM ist geschätzt. Bei fehlenden Phasen werden auch die Phasensummen geschätzt. Die App berechnet den Schlafscore und schätzt die Atemqualität nur mit nächtlichen SpO₂-Werten."
        )
        Text(
            noteText,
            fontSize = 12.sp,
            color = Color(0xFF9CA3AF)
        )
    }
}

@Composable
private fun SleepPhaseAnalysisList(
    deep: Int,
    light: Int,
    rem: Int,
    awake: Int
) {
    val total = (deep + light + rem + awake).coerceAtLeast(1)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SleepPhaseBarRow(tr("Deep sleep", "Tiefschlaf"), tr("Target 15–25%", "Ziel 15–25%"), deep, (deep * 100) / total, Color(0xFF6366F1))
        SleepPhaseBarRow(tr("Light sleep", "Leichtschlaf"), null, light, (light * 100) / total, Color(0xFF38BDF8))
        if (rem > 0) {
            SleepPhaseBarRow(tr("REM (estimated)", "REM (geschätzt)"), tr("Target 20–25%", "Ziel 20–25%"), rem, (rem * 100) / total, Color(0xFFA855F7))
        }
        SleepPhaseBarRow(tr("Awake", "Wachphasen"), tr("Target <10%", "Ziel <10%"), awake, (awake * 100) / total, Color(0xFFFBBF24))
    }
}

@Composable
private fun SleepPhaseBarRow(
    label: String,
    target: String?,
    minutes: Int,
    percent: Int,
    color: Color
) {
    val clampedPct = percent.coerceIn(0, 100)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(color, androidx.compose.foundation.shape.CircleShape)
                )
                Text(label, fontSize = 13.sp, color = Color(0xFFF9FAFB), fontWeight = FontWeight.Medium)
                if (!target.isNullOrBlank()) {
                    Text("($target)", fontSize = 11.sp, color = Color(0xFF9CA3AF))
                }
            }
            Text(
                "$clampedPct% · ${formatDurationHhMm(minutes)}",
                fontSize = 12.sp,
                color = color,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .background(Color(0xFF1F2937), androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
        ) {
            if (clampedPct > 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clampedPct / 100f)
                        .height(8.dp)
                        .background(color, androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                )
            }
        }
    }
}

@Composable
internal fun ActivityDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val orderedDays = remember(hub.health.historyDays) { hub.health.historyDays.take(7).reversed() }
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Heute", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                val distKm = hub.health.today("distance", hub.health.distanceMeters)?.let { String.format(Locale.GERMANY, "%.2f", it / 1000.0) } ?: "–"
                Text("${hub.health.today("steps", hub.health.steps) ?: "–"} Schritte", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Color(0xFF34D399))
                Text("${hub.health.today("calories", hub.health.caloriesKcal) ?: "–"} kcal · $distKm km", fontSize = 14.sp, color = Color(0xFFD1D5DB))
            }
        }

        if (orderedDays.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("7-Tage-Schritte", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                    val maxSteps = maxOf(10_000, orderedDays.maxOfOrNull { it.steps } ?: 10_000)
                    BarChart(
                        values = orderedDays.map { it.steps },
                        labels = orderedDays.map { shortDateLabel(it.dateIso) },
                        maxValue = maxSteps,
                        barColor = { Color(0xFF34D399) },
                        yTicks = listOf(5000, 10000)
                    )
                    hub.health.historyDays.take(7).forEach { day ->
                        val dayKm = String.format(Locale.GERMANY, "%.1f", day.distanceMeters / 1000.0)
                        Text(
                            "${day.dateIso}: ${day.steps} Schritte · $dayKm km · ${day.caloriesKcal} kcal",
                            fontSize = 12.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
            }
        }

        Button(
            onClick = { bleManager.refreshHealthFromWatch() },
            enabled = ble.isPaired,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(tr("Sync from watch", "Von Uhr synchronisieren"))
        }
    }
}

@Composable
internal fun HeartRateDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    LaunchedEffect(ble.isPaired) {
        if (ble.isPaired) {
            bleManager.refreshHealthIfStale(maxAgeMs = 2L * 60_000L)
        }
    }

    val todayPts = hub.health.heartRatePoints
    val todayMin = remember(todayPts) { todayPts.minOfOrNull { it.bpm } ?: 0 }
    val todayMax = remember(todayPts) { todayPts.maxOfOrNull { it.bpm } ?: 0 }
    val todayAvg = remember(todayPts) { if (todayPts.isNotEmpty()) todayPts.map { it.bpm }.average().toInt() else 0 }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aktuelle Herzfrequenz", color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                Text(
                    if (hub.health.heartRateBpm > 0) "${hub.health.heartRateBpm} bpm" else "-- bpm",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF87171)
                )
                if (hub.health.heartRateTimestampSec > 0L) {
                    Text(
                        "Messzeitpunkt: ${timeFmt.format(Date(hub.health.heartRateTimestampSec * 1000L))}",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                }
                if (hub.health.restingHrBpm > 0) {
                    Text(
                        "Ruhepuls: ${hub.health.restingHrBpm} bpm",
                        fontSize = 13.sp,
                        color = Color(0xFFA7F3D0)
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(tr("Daily timeline (today)", "Tagesverlauf (Heute)"), color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                    if (todayPts.isNotEmpty()) {
                        Text(
                            "Min $todayMin · Ø $todayAvg · Max $todayMax",
                            fontSize = 11.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
                if (todayPts.isNotEmpty()) {
                    HeartRateTimelineChart(points = todayPts)
                } else {
                    Text(
                        tr("No heart rate timeline points synced for today yet.", "Noch keine Puls-Verlaufspunkte für heute synchronisiert."),
                        fontSize = 13.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tr("7-day overview", "7-Tage-Übersicht"), color = Color(0xFFF87171), fontWeight = FontWeight.Bold)
                val hrDays = hub.health.historyDays.take(7).filter { it.avgHeartRateBpm > 0 || it.minHeartRateBpm > 0 || it.maxHeartRateBpm > 0 }
                if (hrDays.isEmpty()) {
                    Text(tr("No daily heart rate values available yet.", "Noch keine Tageswerte zur Herzfrequenz vorhanden."), fontSize = 13.sp, color = Color(0xFF9CA3AF))
                } else {
                    hrDays.forEach { day ->
                        val rest = if (day.restingHrBpm > 0) " · Ruhe ${day.restingHrBpm}" else ""
                        Text(
                            "${day.dateIso}: Ø ${day.avgHeartRateBpm} bpm · Min ${day.minHeartRateBpm} · Max ${day.maxHeartRateBpm}$rest",
                            fontSize = 13.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
            }
        }

        Button(
            onClick = { bleManager.refreshHealthFromWatch() },
            enabled = ble.isPaired,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(tr("Sync from watch", "Von Uhr synchronisieren"))
        }
    }
}

@Composable
internal fun Spo2TempDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val orderedDays = remember(hub.health.historyDays) { hub.health.historyDays.take(7).reversed() }
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Blutsauerstoff (SpO2)", color = Color(0xFF06B6D4), fontWeight = FontWeight.Bold)
                Text(
                    if (hub.health.latestSpo2Pct > 0) "${hub.health.latestSpo2Pct}%" else "--%",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF06B6D4)
                )
                if (hub.health.minSpo2Pct > 0) {
                    Text("Minimum im Zeitraum: ${hub.health.minSpo2Pct}%", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                }
                if (hub.health.skinTempC > 20f) {
                    Text(
                        "Hauttemperatur (GT 2 Pro): ${String.format(Locale.GERMANY, "%.1f °C", hub.health.skinTempC)}",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFBBF24)
                    )
                }
                if (hub.health.latestSpo2Pct <= 0) {
                    Text(
                        "Noch keine SpO2-Werte empfangen. Aktiviere Auto-SpO2 (Geräte → Gesundheitsüberwachung) oder starte eine manuelle SpO2-Messung auf der Uhr.",
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        }

        val spo2Days = orderedDays.filter { it.avgSpo2Pct > 0 }
        if (spo2Days.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(tr("7-day SpO2 history", "7-Tage-SpO2-Verlauf"), color = Color(0xFF06B6D4), fontWeight = FontWeight.Bold)
                    BarChart(
                        values = spo2Days.map { it.avgSpo2Pct },
                        labels = spo2Days.map { shortDateLabel(it.dateIso) },
                        maxValue = 100,
                        barColor = { v -> if (v < 92) Color(0xFFF87171) else Color(0xFF06B6D4) },
                        yTicks = listOf(85, 90, 95, 100),
                        yTickFormatter = { "$it%" }
                    )
                    hub.health.historyDays.take(7).filter { it.avgSpo2Pct > 0 || it.skinTempC > 20f }.forEach { day ->
                        val tempPart = if (day.skinTempC > 20f) " · Haut ${String.format(Locale.GERMANY, "%.1f°C", day.skinTempC)}" else ""
                        Text(
                            "${day.dateIso}: Ø ${day.avgSpo2Pct}% (Min ${day.minSpo2Pct}%)$tempPart",
                            fontSize = 12.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
            }
        }

        Button(
            onClick = { bleManager.refreshHealthFromWatch() },
            enabled = ble.isPaired,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(tr("Sync from watch", "Von Uhr synchronisieren"))
        }
    }
}

@Composable
internal fun StressDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val recentPoints = remember(hub.health.stressPoints) { hub.health.stressPoints.takeLast(12) }
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Stressniveau (0x20)", color = Color(0xFFA855F7), fontWeight = FontWeight.Bold)
                Text(
                    if (hub.health.latestStressScore > 0) "${hub.health.latestStressScore} · ${stressLabelDe(hub.health.latestStressScore)}" else "--",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFA855F7)
                )
                if (hub.health.avgStressScore > 0) {
                    Text(
                        "Durchschnitt: ${hub.health.avgStressScore} (${stressLabelDe(hub.health.avgStressScore)})",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                }
                Text(
                    "Skala: 1–29 Entspannt · 30–59 Normal · 60–79 Mittel · 80–99 Hoch",
                    fontSize = 11.sp,
                    color = Color(0xFF9CA3AF)
                )
                if (hub.health.latestStressScore <= 0) {
                    Text(
                        "Noch keine Stressdaten auf der Uhr vorhanden. Auto-Stress (0x20/0x06) ist aktiv — erste Werte erscheinen nach etwas Tragezeit oder einem Stresstest auf der Uhr.",
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        }

        if (recentPoints.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Aktuelle Messpunkte", color = Color(0xFFA855F7), fontWeight = FontWeight.Bold)
                    BarChart(
                        values = recentPoints.map { it.score },
                        labels = recentPoints.mapIndexed { idx, p ->
                            if (idx == 0 || idx == recentPoints.lastIndex || recentPoints.size <= 6) {
                                timeFmt.format(Date(p.timestampSec * 1000L))
                            } else ""
                        },
                        maxValue = 100,
                        barColor = { v ->
                            when {
                                v >= 80 -> Color(0xFFF87171)
                                v >= 60 -> Color(0xFFFBBF24)
                                v >= 30 -> Color(0xFFA855F7)
                                else -> Color(0xFF34D399)
                            }
                        },
                        yTicks = listOf(30, 60, 80)
                    )
                }
            }
        }

        val stressDays = hub.health.historyDays.take(7).filter { it.avgStress > 0 }
        if (stressDays.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Daily average", "Tagesdurchschnitt"), color = Color(0xFFA855F7), fontWeight = FontWeight.Bold)
                    stressDays.forEach { day ->
                        Text(
                            "${day.dateIso}: Ø ${day.avgStress} (${stressLabelDe(day.avgStress)})",
                            fontSize = 13.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
            }
        }

        Button(
            onClick = { bleManager.refreshHealthFromWatch() },
            enabled = ble.isPaired,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(tr("Sync from watch", "Von Uhr synchronisieren"))
        }
    }
}

private fun stressLabelDe(score: Int): String = when {
    score <= 0 -> "--"
    score < 30 -> "Entspannt"
    score < 60 -> "Normal"
    score < 80 -> "Mittel"
    else -> "Hoch"
}

@Composable
internal fun LibreDetailScreen(
    hub: HubState,
    bleManager: HuaweiBleManager
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("LibreGlance", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                if (hub.libre.hasValue) {
                    val delta = hub.libre.deltaMgDl?.let { if (it >= 0) "+$it" else "$it" } ?: "--"
                    Text(
                        "${hub.libre.mgDl} mg/dL ${hub.libre.trendSymbol}",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        color = glucoseColor(hub.libre.alertLevel())
                    )
                    Text(
                        "Delta $delta · ${hub.libre.formattedAgeDe()} · ${hub.libre.statusLabel()}",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                } else {
                    Text("Noch keine LibreGlance-Daten empfangen.", fontSize = 13.sp, color = Color(0xFF9CA3AF))
                }
                Text(tr("Target range", "Zielbereich") + " ${hub.libre.lowMgDl}–${hub.libre.highMgDl} mg/dL", fontSize = 12.sp, color = Color(0xFF9CA3AF))
            }
        }

        if (hub.libre.bars.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("History (mg/dL)", "Verlauf (mg/dL)"), color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                    BarChart(
                        values = hub.libre.bars,
                        labels = emptyList(),
                        maxValue = maxOf(250, hub.libre.bars.maxOrNull() ?: 250),
                        barColor = { v ->
                            when {
                                v <= hub.libre.veryLowMgDl || v >= hub.libre.veryHighMgDl -> Color(0xFFF87171)
                                v in hub.libre.lowMgDl..hub.libre.highMgDl -> Color(0xFF34D399)
                                else -> Color(0xFFFBBF24)
                            }
                        },
                        yTicks = listOf(50, 100, 150, 200)
                    )
                }
            }
        }

        Button(
            onClick = { bleManager.requestSourceAppRefresh(forceNetwork = true) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Apps abfragen")
        }
    }
}

@Composable
internal fun MarstekDetailScreen(
    hub: HubState,
    bleManager: HuaweiBleManager
) {
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(hub.marstek.deviceName.ifBlank { "MarstekBeyond" }, color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                if (hub.marstek.hasValue) {
                    val socInt = hub.marstek.socPercent.roundToInt().coerceIn(0, 100)
                    Text("$socInt% SoC", fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Color(0xFF34D399))
                    Text(
                        "PV ${hub.marstek.pvPowerW} W (PV1 ${hub.marstek.pv1PowerW} W · PV2 ${hub.marstek.pv2PowerW} W)",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                    Text("Ausgang ${hub.marstek.outPowerW} W", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                    val gridText = if (hub.marstek.smartMeterConnected) {
                        if (hub.marstek.gridPowerW < 0) "Einspeisung ${-hub.marstek.gridPowerW} W" else "Netzbezug +${hub.marstek.gridPowerW} W"
                    } else {
                        "Akku Netto ${if (hub.marstek.netBatteryW >= 0) "+" else ""}${hub.marstek.netBatteryW} W"
                    }
                    Text(
                        "$gridText · Haus ${hub.marstek.houseLoadW} W",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                    Text(
                        tr("Today PV", "Heute PV") + " ${String.format(Locale.GERMANY, "%.1f", hub.marstek.dailyPvWh / 1000.0)} kWh",
                        fontSize = 13.sp,
                        color = Color(0xFFA7F3D0)
                    )
                    val statusParts = listOf(hub.marstek.statusLabel, hub.marstek.modeLabel).filter { it.isNotBlank() }
                    if (statusParts.isNotEmpty()) {
                        Text(statusParts.joinToString(" · "), fontSize = 12.sp, color = Color(0xFF9CA3AF))
                    }
                } else {
                    Text("Noch keine MarstekBeyond-Daten empfangen.", fontSize = 13.sp, color = Color(0xFF9CA3AF))
                }
            }
        }

        if (hub.marstek.socBars.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                val strings = LocalStrings.current
    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(tr("SoC history (%)", "SoC-Verlauf (%)"), color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                    BarChart(
                        values = hub.marstek.socBars,
                        labels = emptyList(),
                        maxValue = 100,
                        barColor = { Color(0xFF38BDF8) },
                        yTicks = listOf(25, 50, 75),
                        yTickFormatter = { "$it%" }
                    )
                }
            }
        }

        Button(
            onClick = { bleManager.requestSourceAppRefresh(forceNetwork = true) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Apps abfragen")
        }
    }
}

@Composable
internal fun MarketDetailScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Börsenübersicht (MarketWatch Pro)", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                MarketOverviewPreviewSection(hub.marketOverview)
            }
        }

        Button(
            onClick = { bleManager.manualSyncMarketToWatch() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (ble.isPaired) "Jetzt synchronisieren (MarketWatch → Uhr)" else "Daten von MarketWatch Pro abrufen")
        }
    }
}
