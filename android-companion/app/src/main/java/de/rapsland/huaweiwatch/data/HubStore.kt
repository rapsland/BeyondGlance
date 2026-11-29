package de.rapsland.huaweiwatch.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

class HubStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("beyondglance_hub", Context.MODE_PRIVATE)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _state = MutableStateFlow(loadInitial())
    val state: StateFlow<HubState> = _state.asStateFlow()

    private fun loadInitial(): HubState {
        val libre = prefs.getString(KEY_LIBRE, null)?.let {
            runCatching { json.decodeFromString<LibreSnapshot>(it) }.getOrNull()
        } ?: LibreSnapshot()
        val marstek = prefs.getString(KEY_MARSTEK, null)?.let {
            runCatching { json.decodeFromString<MarstekSnapshot>(it) }.getOrNull()
        } ?: MarstekSnapshot()
        return HubState(
            libre = libre,
            marstek = marstek,
            lastWatchPushMs = prefs.getLong(KEY_LAST_PUSH, 0L),
            mirrorNotificationEnabled = prefs.getBoolean(KEY_MIRROR_NOTIFY, false),
            lastWatchAddress = prefs.getString(KEY_LAST_WATCH_ADDR, "").orEmpty(),
            lastWatchName = prefs.getString(KEY_LAST_WATCH_NAME, "").orEmpty()
        )
    }

    fun updateLibre(snapshot: LibreSnapshot) {
        prefs.edit().putString(KEY_LIBRE, json.encodeToString(snapshot)).apply()
        _state.value = _state.value.copy(libre = snapshot)
    }

    fun updateMarstek(snapshot: MarstekSnapshot) {
        prefs.edit().putString(KEY_MARSTEK, json.encodeToString(snapshot)).apply()
        _state.value = _state.value.copy(marstek = snapshot)
    }

    fun recordWatchPush(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_PUSH, nowMs).apply()
        _state.value = _state.value.copy(lastWatchPushMs = nowMs)
    }

    fun setMirrorNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MIRROR_NOTIFY, enabled).apply()
        _state.value = _state.value.copy(mirrorNotificationEnabled = enabled)
    }

    fun saveLastWatch(address: String, name: String) {
        prefs.edit()
            .putString(KEY_LAST_WATCH_ADDR, address)
            .putString(KEY_LAST_WATCH_NAME, name)
            .apply()
        _state.value = _state.value.copy(lastWatchAddress = address, lastWatchName = name)
    }

    fun loadDemoData(nowMs: Long = System.currentTimeMillis()) {
        updateLibre(
            LibreSnapshot(
                mgDl = 118,
                trendCode = 4,
                trendSymbol = "↗",
                deltaMgDl = 4,
                timestampMs = nowMs - 120_000L,
                patientName = "Demo",
                lowMgDl = 70,
                highMgDl = 180,
                veryLowMgDl = 55,
                veryHighMgDl = 250,
                bars = listOf(102, 106, 108, 104, 109, 111, 110, 113, 115, 118),
                receivedAtMs = nowMs
            )
        )
        updateMarstek(
            MarstekSnapshot(
                deviceName = "Marstek B2500 (Demo)",
                socPercent = 78f,
                pvPowerW = 640,
                pv1PowerW = 330,
                pv2PowerW = 310,
                outPowerW = 250,
                smartMeterConnected = true,
                gridPowerW = 45,
                houseLoadW = 295,
                netBatteryW = 390,
                dailyPvWh = 2890L,
                statusLabel = "Lädt (+390 W)",
                modeLabel = "Smart-Meter (Auto)",
                updatedAtMs = nowMs - 60_000L,
                socBars = listOf(58, 61, 64, 67, 70, 72, 74, 76, 77, 78),
                receivedAtMs = nowMs
            )
        )
    }

    /** Builds a compact (< 700 bytes) JSON payload for the GT 2 Pro Wear Engine P2P channel. */
    fun buildWatchPayloadJson(nowMs: Long = System.currentTimeMillis()): JSONObject {
        val current = _state.value
        val l = current.libre
        val m = current.marstek
        val timeText = SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(nowMs))

        val deltaText = when {
            !l.hasValue || l.deltaMgDl == null -> "--"
            l.deltaMgDl >= 0 -> "+${l.deltaMgDl}"
            else -> "${l.deltaMgDl}"
        }

        val watchTrend = when (l.trendCode) {
            1 -> "vv"
            2 -> "↘"
            3 -> "→"
            4 -> "↗"
            5 -> "^^"
            else -> l.trendSymbol.ifBlank { "→" }
        }

        val barsArr = JSONArray()
        l.bars.takeLast(10).forEach { barsArr.put(it) }

        val dailyKwh = String.format(Locale.US, "%.1f", m.dailyPvWh / 1000.0)

        return JSONObject().apply {
            put("t", "d")
            put("bg", l.mgDl)
            put("tr", watchTrend)
            put("dt", deltaText)
            put("age", l.formattedAgeDe(nowMs))
            put("st", l.statusLabel())
            put("lvl", l.alertLevel())
            put("rng", "${l.lowMgDl}-${l.highMgDl}")
            put("bars", barsArr)
            put("soc", if (m.hasValue) m.socPercent.roundToInt().coerceIn(0, 100) else -1)
            put("pv", m.pvPowerW)
            put("out", m.outPowerW)
            put("grid", m.gridPowerW)
            put("sm", if (m.smartMeterConnected) 1 else 0)
            put("house", m.houseLoadW)
            put("bat", m.netBatteryW)
            put("kwh", dailyKwh)
            put("tm", timeText)
        }
    }

    fun buildMirrorSummaryText(nowMs: Long = System.currentTimeMillis()): Pair<String, String> {
        val current = _state.value
        val l = current.libre
        val m = current.marstek
        val bgPart = if (l.hasValue) {
            val d = l.deltaMgDl?.let { if (it >= 0) "+$it" else "$it" } ?: "--"
            "${l.mgDl} ${l.trendSymbol} ($d)"
        } else {
            "Libre --"
        }
        val mPart = if (m.hasValue) {
            "${m.socPercent.roundToInt()}% · PV ${m.pvPowerW}W · Out ${m.outPowerW}W"
        } else {
            "Marstek --"
        }
        val gridPart = if (m.hasValue && m.smartMeterConnected) {
            if (m.gridPowerW < 0) "Einsp. ${-m.gridPowerW}W" else "Netz +${m.gridPowerW}W"
        } else {
            ""
        }
        val title = "$bgPart | ${if (m.hasValue) "${m.socPercent.roundToInt()}%" else "--%"}"
        val body = listOfNotNull(
            if (l.hasValue) "Glukose: $bgPart mg/dL (${l.formattedAgeDe(nowMs)})" else null,
            if (m.hasValue) "Marstek: $mPart" + (if (gridPart.isNotEmpty()) " · $gridPart" else "") else null
        ).joinToString("\n").ifBlank { "Noch keine Daten empfangen" }
        return title to body
    }

    companion object {
        private const val KEY_LIBRE = "libre_snapshot_json"
        private const val KEY_MARSTEK = "marstek_snapshot_json"
        private const val KEY_LAST_PUSH = "last_watch_push_ms"
        private const val KEY_MIRROR_NOTIFY = "mirror_notification_enabled"
        private const val KEY_LAST_WATCH_ADDR = "last_watch_addr"
        private const val KEY_LAST_WATCH_NAME = "last_watch_name"
    }
}
