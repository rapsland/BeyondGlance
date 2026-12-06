package de.rapsland.huaweiwatch.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.data.LibreSnapshot
import de.rapsland.huaweiwatch.data.MarstekSnapshot
import kotlin.math.roundToInt

class ExternalDataReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? BeyondGlanceApp ?: return
        val action = intent?.action ?: return
        val nowMs = System.currentTimeMillis()

        when (action) {
            ACTION_LIBRE_UPDATE -> {
                val mgDl = intent.getIntExtra("mgDl", 0)
                if (mgDl !in 20..600) return
                val rawDelta = intent.getIntExtra("deltaMgDl", Int.MIN_VALUE)
                val bars = intent.getStringExtra("barsCsv").orEmpty()
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull()?.takeIf { v -> v in 20..600 } }
                    .takeLast(20)

                app.hubStore.updateLibre(
                    LibreSnapshot(
                        mgDl = mgDl,
                        trendCode = intent.getIntExtra("trendCode", 0).coerceIn(0, 10),
                        trendSymbol = intent.getStringExtra("trendSymbol").orEmpty().take(4).ifBlank { "→" },
                        deltaMgDl = if (rawDelta == Int.MIN_VALUE || rawDelta !in -200..200) null else rawDelta,
                        timestampMs = intent.getLongExtra("timestampMs", nowMs),
                        patientName = intent.getStringExtra("patientName").orEmpty().take(48),
                        lowMgDl = intent.getIntExtra("lowMgDl", 70).coerceIn(40, 150),
                        highMgDl = intent.getIntExtra("highMgDl", 180).coerceIn(100, 350),
                        veryLowMgDl = intent.getIntExtra("veryLowMgDl", 55).coerceIn(30, 100),
                        veryHighMgDl = intent.getIntExtra("veryHighMgDl", 250).coerceIn(150, 500),
                        bars = bars,
                        receivedAtMs = nowMs
                    )
                )
                val st = app.hubStore.state.value
                if (st.libreAppEnabled && (app.bleManager.isWatchAppRecentlyActive() || st.watchPushIntervalSeconds > 0)) {
                    app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
                }
                app.updateMirrorNotificationIfEnabled()
            }

            ACTION_MARSTEK_UPDATE -> {
                val soc = intent.getFloatExtra("socPercent", -1f)
                if (soc < 0f || soc > 100f) return
                val socBars = intent.getStringExtra("socBarsCsv").orEmpty()
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull()?.takeIf { v -> v in 0..100 } }
                    .takeLast(20)

                app.hubStore.updateMarstek(
                    MarstekSnapshot(
                        deviceName = intent.getStringExtra("deviceName").orEmpty().take(48).ifBlank { "Marstek B2500" },
                        socPercent = soc,
                        pvPowerW = intent.getIntExtra("pvPowerW", 0).coerceIn(0, 20_000),
                        pv1PowerW = intent.getIntExtra("pv1PowerW", 0).coerceIn(0, 20_000),
                        pv2PowerW = intent.getIntExtra("pv2PowerW", 0).coerceIn(0, 20_000),
                        outPowerW = intent.getIntExtra("outPowerW", 0).coerceIn(-20_000, 20_000),
                        smartMeterConnected = intent.getBooleanExtra("smartMeterConnected", false),
                        gridPowerW = intent.getIntExtra("gridPowerW", 0).coerceIn(-50_000, 50_000),
                        houseLoadW = intent.getIntExtra("houseLoadW", 0).coerceIn(0, 50_000),
                        netBatteryW = intent.getIntExtra("netBatteryW", 0).coerceIn(-20_000, 20_000),
                        dailyPvWh = intent.getLongExtra("dailyPvWh", 0L).coerceIn(0L, 500_000L),
                        statusLabel = intent.getStringExtra("statusLabel").orEmpty().take(64),
                        modeLabel = intent.getStringExtra("modeLabel").orEmpty().take(64),
                        updatedAtMs = intent.getLongExtra("updatedAtMs", nowMs),
                        socBars = socBars,
                        receivedAtMs = nowMs
                    )
                )
                val st = app.hubStore.state.value
                if (st.marstekAppEnabled && (app.bleManager.isWatchAppRecentlyActive() || st.watchPushIntervalSeconds > 0)) {
                    app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
                }
                app.updateMirrorNotificationIfEnabled()
            }

            ACTION_XDRIP_BG_ESTIMATE -> {
                val mgDlDouble = intent.getDoubleExtra("com.eveningoutpost.dexdrip.Extras.BgEstimate", 0.0)
                val mgDl = if (mgDlDouble > 0.0) mgDlDouble.roundToInt() else intent.getIntExtra("glucose", 0)
                if (mgDl !in 20..600) return
                val slopeName = intent.getStringExtra("com.eveningoutpost.dexdrip.Extras.BgSlopeName").orEmpty()
                val (code, symbol) = mapSlopeName(slopeName)
                val ts = intent.getLongExtra("com.eveningoutpost.dexdrip.Extras.Time", nowMs)
                val prev = app.hubStore.state.value.libre

                app.hubStore.updateLibre(
                    prev.copy(
                        mgDl = mgDl,
                        trendCode = code,
                        trendSymbol = symbol,
                        timestampMs = ts,
                        receivedAtMs = nowMs
                    )
                )
                val st = app.hubStore.state.value
                if (st.libreAppEnabled && (app.bleManager.isWatchAppRecentlyActive() || st.watchPushIntervalSeconds > 0)) {
                    app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
                }
                app.updateMirrorNotificationIfEnabled()
            }
        }
    }

    private fun mapSlopeName(slopeName: String): Pair<Int, String> = when (slopeName) {
        "DoubleUp" -> 5 to "↑↑"
        "FortyFiveUp" -> 4 to "↗"
        "Flat" -> 3 to "→"
        "FortyFiveDown" -> 2 to "↘"
        "DoubleDown" -> 1 to "↓↓"
        else -> 0 to "?"
    }

    companion object {
        const val ACTION_LIBRE_UPDATE = "de.rapsland.huaweiwatch.ACTION_LIBRE_UPDATE"
        const val ACTION_MARSTEK_UPDATE = "de.rapsland.huaweiwatch.ACTION_MARSTEK_UPDATE"
        const val ACTION_XDRIP_BG_ESTIMATE = "com.eveningoutpost.dexdrip.BgEstimate"
    }
}
