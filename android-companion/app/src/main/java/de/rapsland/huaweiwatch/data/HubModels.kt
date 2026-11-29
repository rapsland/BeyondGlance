package de.rapsland.huaweiwatch.data

import kotlinx.serialization.Serializable

@Serializable
data class LibreSnapshot(
    val mgDl: Int = 0,
    val trendCode: Int = 0,
    val trendSymbol: String = "→",
    val deltaMgDl: Int? = null,
    val timestampMs: Long = 0L,
    val patientName: String = "",
    val lowMgDl: Int = 70,
    val highMgDl: Int = 180,
    val veryLowMgDl: Int = 55,
    val veryHighMgDl: Int = 250,
    val bars: List<Int> = emptyList(),
    val receivedAtMs: Long = 0L
) {
    val hasValue: Boolean get() = mgDl > 0 && timestampMs > 0L

    fun formattedAgeDe(nowMs: Long = System.currentTimeMillis()): String {
        if (timestampMs <= 0L) return "--"
        val min = ((nowMs - timestampMs).coerceAtLeast(0L)) / 60_000L
        return when {
            min <= 0L -> "jetzt"
            min < 60L -> "vor ${min}m"
            else -> "vor ${min / 60}h"
        }
    }

    fun statusLabel(): String = when {
        mgDl <= 0 -> "Warte auf Wert"
        mgDl <= veryLowMgDl -> "SEHR NIEDRIG"
        mgDl <= lowMgDl -> "NIEDRIG"
        mgDl >= veryHighMgDl -> "SEHR HOCH"
        mgDl >= highMgDl -> "HOCH"
        else -> "Im Ziel"
    }

    fun alertLevel(): Int = when {
        mgDl <= 0 -> 0
        mgDl <= veryLowMgDl || mgDl >= veryHighMgDl -> 2
        mgDl <= lowMgDl || mgDl >= highMgDl -> 1
        else -> 0
    }
}

@Serializable
data class MarstekSnapshot(
    val deviceName: String = "Marstek B2500",
    val socPercent: Float = -1f,
    val pvPowerW: Int = 0,
    val pv1PowerW: Int = 0,
    val pv2PowerW: Int = 0,
    val outPowerW: Int = 0,
    val smartMeterConnected: Boolean = false,
    val gridPowerW: Int = 0,
    val houseLoadW: Int = 0,
    val netBatteryW: Int = 0,
    val dailyPvWh: Long = 0L,
    val statusLabel: String = "",
    val modeLabel: String = "",
    val updatedAtMs: Long = 0L,
    val socBars: List<Int> = emptyList(),
    val receivedAtMs: Long = 0L
) {
    val hasValue: Boolean get() = socPercent >= 0f && updatedAtMs > 0L
}

data class HubState(
    val libre: LibreSnapshot = LibreSnapshot(),
    val marstek: MarstekSnapshot = MarstekSnapshot(),
    val lastWatchPushMs: Long = 0L,
    val mirrorNotificationEnabled: Boolean = false,
    val lastWatchAddress: String = "",
    val lastWatchName: String = ""
)
