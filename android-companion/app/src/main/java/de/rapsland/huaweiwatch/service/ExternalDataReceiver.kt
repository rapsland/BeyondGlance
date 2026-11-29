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
                if (mgDl <= 0) return
                val rawDelta = intent.getIntExtra("deltaMgDl", Int.MIN_VALUE)
                val bars = intent.getStringExtra("barsCsv").orEmpty()
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }

                app.hubStore.updateLibre(
                    LibreSnapshot(
                        mgDl = mgDl,
                        trendCode = intent.getIntExtra("trendCode", 0),
                        trendSymbol = intent.getStringExtra("trendSymbol").orEmpty().ifBlank { "→" },
                        deltaMgDl = if (rawDelta == Int.MIN_VALUE) null else rawDelta,
                        timestampMs = intent.getLongExtra("timestampMs", nowMs),
                        patientName = intent.getStringExtra("patientName").orEmpty(),
                        lowMgDl = intent.getIntExtra("lowMgDl", 70),
                        highMgDl = intent.getIntExtra("highMgDl", 180),
                        veryLowMgDl = intent.getIntExtra("veryLowMgDl", 55),
                        veryHighMgDl = intent.getIntExtra("veryHighMgDl", 250),
                        bars = bars,
                        receivedAtMs = nowMs
                    )
                )
                app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
                app.updateMirrorNotificationIfEnabled()
            }

            ACTION_MARSTEK_UPDATE -> {
                val soc = intent.getFloatExtra("socPercent", -1f)
                if (soc < 0f) return
                val socBars = intent.getStringExtra("socBarsCsv").orEmpty()
                    .split(",")
                    .mapNotNull { it.trim().toIntOrNull() }

                app.hubStore.updateMarstek(
                    MarstekSnapshot(
                        deviceName = intent.getStringExtra("deviceName").orEmpty().ifBlank { "Marstek B2500" },
                        socPercent = soc,
                        pvPowerW = intent.getIntExtra("pvPowerW", 0),
                        pv1PowerW = intent.getIntExtra("pv1PowerW", 0),
                        pv2PowerW = intent.getIntExtra("pv2PowerW", 0),
                        outPowerW = intent.getIntExtra("outPowerW", 0),
                        smartMeterConnected = intent.getBooleanExtra("smartMeterConnected", false),
                        gridPowerW = intent.getIntExtra("gridPowerW", 0),
                        houseLoadW = intent.getIntExtra("houseLoadW", 0),
                        netBatteryW = intent.getIntExtra("netBatteryW", 0),
                        dailyPvWh = intent.getLongExtra("dailyPvWh", 0L),
                        statusLabel = intent.getStringExtra("statusLabel").orEmpty(),
                        modeLabel = intent.getStringExtra("modeLabel").orEmpty(),
                        updatedAtMs = intent.getLongExtra("updatedAtMs", nowMs),
                        socBars = socBars,
                        receivedAtMs = nowMs
                    )
                )
                app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
                app.updateMirrorNotificationIfEnabled()
            }

            ACTION_XDRIP_BG_ESTIMATE -> {
                val mgDlDouble = intent.getDoubleExtra("com.eveningoutpost.dexdrip.Extras.BgEstimate", 0.0)
                val mgDl = if (mgDlDouble > 0.0) mgDlDouble.roundToInt() else intent.getIntExtra("glucose", 0)
                if (mgDl <= 0) return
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
                app.bleManager.pushSnapshotToWatch(forceIfInactive = false)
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
