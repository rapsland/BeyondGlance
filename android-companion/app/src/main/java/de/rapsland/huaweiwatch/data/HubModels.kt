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
    val socBarsStartLabel: String = "",
    val socBarsMidLabel: String = "",
    val socBarsEndLabel: String = "",
    val receivedAtMs: Long = 0L
) {
    val hasValue: Boolean get() = socPercent >= 0f && updatedAtMs > 0L
}

@Serializable
data class WeatherForecastSnapshot(
    val timestampSec: Int = 0,
    val wmoCode: Int = 0,
    val highC: Int = 0,
    val lowC: Int = 0
)

@Serializable
data class WeatherSnapshot(
    val city: String = "Berlin",
    val temperatureC: Int = 0,
    val highC: Int = 0,
    val lowC: Int = 0,
    val wmoCode: Int = 0,
    val windKmh: Double = 0.0,
    val windDeg: Int = 0,
    val forecastDays: List<WeatherForecastSnapshot> = emptyList(),
    val updatedAtMs: Long = 0L
) {
    val hasValue: Boolean get() = updatedAtMs > 0L
}

@Serializable
data class WatchAlarmItem(
    val id: Long = System.currentTimeMillis(),
    val hour: Int = 7,
    val minute: Int = 0,
    val repeatMask: Int = 0x1F,
    val label: String = "Wecker",
    val enabled: Boolean = true
)

@Serializable
data class FavoriteContact(
    val name: String = "",
    val phoneNumber: String = "",
    val tag: String = "Mobil"
)

@Serializable
data class WorkoutSummaryRecord(
    val recordId: Int = 0,
    val workoutType: Int = 0,
    val typeNameDe: String = "Training",
    val startTimeSec: Long = 0L,
    val endTimeSec: Long = 0L,
    val durationSec: Int = 0,
    val distanceMeters: Int = 0,
    val caloriesKcal: Int = 0,
    val steps: Int = 0,
    val hrMin: Int = 0,
    val hrMax: Int = 0,
    val source: String = "0x17",
    val deviceAddress: String = ""
) {
    fun formattedDuration(): String {
        if (durationSec <= 0) return "--"
        val h = durationSec / 3600
        val m = (durationSec % 3600) / 60
        return if (h > 0) "${h}h ${m}m" else "${m} min"
    }
}

@Serializable
data class StressPointSnapshot(
    val timestampSec: Long = 0L,
    val score: Int = 0,
    val testType: Int = 0
)

@Serializable
data class DailyHealthRecord(
    val dateIso: String = "",
    val dayStartSec: Long = 0L,
    val steps: Int = 0,
    val caloriesKcal: Int = 0,
    val distanceMeters: Int = 0,
    val avgHeartRateBpm: Int = 0,
    val minHeartRateBpm: Int = 0,
    val maxHeartRateBpm: Int = 0,
    val restingHrBpm: Int = 0,
    val avgSpo2Pct: Int = 0,
    val minSpo2Pct: Int = 0,
    val skinTempC: Float = 0f,
    val avgStress: Int = 0,
    val deepSleepMinutes: Int = 0,
    val lightSleepMinutes: Int = 0,
    val remSleepMinutes: Int = 0,
    val awakeMinutes: Int = 0,
    val napMinutes: Int = 0,
    val naps: List<SleepNapSnapshot> = emptyList(),
    val totalSleepMinutes: Int = 0,
    val sleepEfficiencyPct: Int = 0,
    val sleepScore: Int = 0,
    val sleepStartSec: Long = 0L,
    val sleepEndSec: Long = 0L
) {
    fun formattedSleep(): String {
        if (totalSleepMinutes <= 0) return "--"
        val h = totalSleepMinutes / 60
        val m = totalSleepMinutes % 60
        return "${h}h ${m}m"
    }
}

@Serializable
data class SleepNapSnapshot(
    val startTimeSec: Long = 0L,
    val endTimeSec: Long = 0L,
    val durationMinutes: Int = 0
)

@Serializable
data class HeartRatePointSnapshot(
    val timestampSec: Long = 0L,
    val bpm: Int = 0
)

@Serializable
data class PowerSaverBackup(
    val coreSleepEnabled: Boolean = true,
    val continuousHrEnabled: Boolean = true,
    val spo2AutoEnabled: Boolean = true,
    val stressAutoEnabled: Boolean = true,
    val raiseToWakeEnabled: Boolean = true,
    val sedentaryReminderEnabled: Boolean = false,
    val btLostRemindEnabled: Boolean = false,
    val weatherEnabled: Boolean = true,
    val notificationBridgeEnabled: Boolean = true,
    val libreSyncIntervalMinutes: Int = 20,
    val marstekSyncIntervalMinutes: Int = 30
)

@Serializable
data class SleepSegmentSnapshot(
    val startTimeSec: Long = 0L,
    val endTimeSec: Long = 0L,
    val stage: Int = 3 // 1=Wach, 2=REM, 3=Leicht, 4=Tief
)

@Serializable
data class HealthSummarySnapshot(
    val deviceAddress: String = "",
    val nightStart: Long = 0L,
    val nightEnd: Long = 0L,
    val syncedAt: Map<String, Long> = emptyMap(),
    val steps: Int = 0,
    val caloriesKcal: Int = 0,
    val distanceMeters: Int = 0,
    val sleepMinutes: Int = 0,
    val shallowSleepMinutes: Int = 0,
    val deepSleepMinutes: Int = 0,
    val remSleepMinutes: Int = 0,
    val awakeSleepMinutes: Int = 0,
    val napMinutes: Int = 0,
    val naps: List<SleepNapSnapshot> = emptyList(),
    val sleepEfficiencyPct: Int = 0,
    val sleepScore: Int = 0,
    val breathingScore: Int = 0,
    val isRemEstimated: Boolean = true,
    val heartRateBpm: Int = 0,
    val heartRateTimestampSec: Long = 0L,
    val restingHrBpm: Int = 0,
    val heartRatePoints: List<HeartRatePointSnapshot> = emptyList(),
    val latestSpo2Pct: Int = 0,
    val minSpo2Pct: Int = 0,
    val skinTempC: Float = 0f,
    val latestStressScore: Int = 0,
    val avgStressScore: Int = 0,
    val stressPoints: List<StressPointSnapshot> = emptyList(),
    val truSleepStateBytes: Int = 0,
    val truSleepDataBytes: Int = 0,
    val sleepSegments: List<SleepSegmentSnapshot> = emptyList(),
    val historyDays: List<DailyHealthRecord> = emptyList(),
    val updatedAtMs: Long = 0L
) {
    val hasValue: Boolean get() = updatedAtMs > 0L

    fun today(metric: String, value: Int): Int? {
        val time = syncedAt[metric] ?: return null
        val date = java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        return value.takeIf { date == java.time.LocalDate.now() }
    }

    fun formattedSleep(): String {
        if (sleepMinutes <= 0) return "--"
        val h = sleepMinutes / 60
        val m = sleepMinutes % 60
        return "${h}h ${m}m"
    }
}

data class HubState(
    val libre: LibreSnapshot = LibreSnapshot(),
    val marstek: MarstekSnapshot = MarstekSnapshot(),
    val marketOverview: MarketOverviewSnapshot = MarketOverviewSnapshot(),
    val marketOverviewEnabled: Boolean = true,
    val marketLastPushedSlot: String = "",
    val weather: WeatherSnapshot = WeatherSnapshot(),
    val health: HealthSummarySnapshot = HealthSummarySnapshot(),
    val workouts: List<WorkoutSummaryRecord> = emptyList(),
    val alarms: List<WatchAlarmItem> = emptyList(),
    val contacts: List<FavoriteContact> = emptyList(),
    val quickReplies: List<String> = DEFAULT_QUICK_REPLIES,
    val lastWatchPushMs: Long = 0L,
    val mirrorNotificationEnabled: Boolean = false,
    val weatherEnabled: Boolean = true,
    val weatherCity: String = "Berlin",
    val weatherUseGps: Boolean = false,
    val weatherLat: Double = 0.0,
    val weatherLon: Double = 0.0,
    val notificationBridgeEnabled: Boolean = true,
    val notificationAllowlistOnly: Boolean = true,
    val notificationAppOverrides: Map<String, Boolean> = emptyMap(),
    val seenNotificationPackages: Set<String> = emptySet(),
    val coreSleepEnabled: Boolean = true,
    val continuousHrEnabled: Boolean = true,
    val spo2AutoEnabled: Boolean = true,
    val stressAutoEnabled: Boolean = true,
    val dndEnabled: Boolean = false,
    val dndAllDay: Boolean = false,
    val dndStartHour: Int = 22,
    val dndStartMin: Int = 0,
    val dndEndHour: Int = 7,
    val dndEndMin: Int = 0,
    val dndSyncFromPhone: Boolean = false,
    val raiseToWakeEnabled: Boolean = true,
    val sedentaryReminderEnabled: Boolean = false,
    val btLostRemindEnabled: Boolean = false,
    val isPhoneRinging: Boolean = false,
    val notificationsForwardedCount: Int = 0,
    val watchPushIntervalSeconds: Int = 0,
    val appLanguage: String = "auto",
    val autoReconnectEnabled: Boolean = true,
    val connectedNotificationEnabled: Boolean = true,
    val libreAppEnabled: Boolean = true,
    val marstekAppEnabled: Boolean = true,
    val sleepAppEnabled: Boolean = true,
    val libreSyncIntervalMinutes: Int = 20,
    val marstekSyncIntervalMinutes: Int = 30,
    /** 0 = once in the morning as soon as awake, 1 = fixed morning time (default 10:00), 2 = manual only. */
    val sleepSyncMode: Int = 1,
    val sleepSyncHour: Int = 10,
    val sleepSyncMinute: Int = 0,
    val sleepLastPushedDateIso: String = "",
    val lastWatchAddress: String = "",
    val lastWatchName: String = "",
    val powerSaverLevel: Int = 0,
    val lastFullChargeMs: Long = 0L
) {
    fun isAppNotificationEnabled(pkg: String): Boolean =
        NotificationDefaults.isEnabled(pkg, notificationAppOverrides)

    companion object {
        val DEFAULT_QUICK_REPLIES = listOf("Bin unterwegs", "Rufe gleich zurück", "OK", "Alles klar!")
    }
}
