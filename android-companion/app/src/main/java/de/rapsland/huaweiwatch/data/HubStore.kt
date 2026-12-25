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
        val weather = prefs.getString(KEY_WEATHER, null)?.let {
            runCatching { json.decodeFromString<WeatherSnapshot>(it) }.getOrNull()
        } ?: WeatherSnapshot()
        val health = prefs.getString(KEY_HEALTH, null)?.let {
            runCatching { json.decodeFromString<HealthSummarySnapshot>(it) }.getOrNull()
        } ?: HealthSummarySnapshot()
        val workouts = prefs.getString(KEY_WORKOUTS, null)?.let {
            runCatching { json.decodeFromString<List<WorkoutSummaryRecord>>(it) }.getOrNull()
        } ?: emptyList()
        val alarms = prefs.getString(KEY_ALARMS, null)?.let {
            runCatching { json.decodeFromString<List<WatchAlarmItem>>(it) }.getOrNull()
        } ?: emptyList()
        val contacts = prefs.getString(KEY_CONTACTS, null)?.let {
            runCatching { json.decodeFromString<List<FavoriteContact>>(it) }.getOrNull()
        } ?: emptyList()
        val quickReplies = prefs.getString(KEY_QUICK_REPLIES, null)?.let {
            runCatching { json.decodeFromString<List<String>>(it) }.getOrNull()
        } ?: HubState.DEFAULT_QUICK_REPLIES
        val appOverrides = prefs.getString(KEY_NOTIFY_APP_OVERRIDES, null)?.let {
            runCatching { json.decodeFromString<Map<String, Boolean>>(it) }.getOrNull()
        } ?: emptyMap()
        val seenPkgs = prefs.getStringSet(KEY_SEEN_NOTIFY_PKGS, null)?.toSet() ?: emptySet()
        return HubState(
            libre = libre,
            marstek = marstek,
            weather = weather,
            health = health,
            workouts = workouts.map { record ->
                if (record.deviceAddress.isBlank()) record.copy(deviceAddress = prefs.getString(KEY_LAST_WATCH_ADDR, "").orEmpty())
                else record
            },
            alarms = alarms,
            contacts = contacts,
            quickReplies = quickReplies,
            lastWatchPushMs = prefs.getLong(KEY_LAST_PUSH, 0L),
            mirrorNotificationEnabled = prefs.getBoolean(KEY_MIRROR_NOTIFY, false),
            weatherEnabled = prefs.getBoolean(KEY_WEATHER_ENABLED, true),
            weatherCity = prefs.getString(KEY_WEATHER_CITY, "Berlin").orEmpty().ifBlank { "Berlin" },
            weatherUseGps = prefs.getBoolean(KEY_WEATHER_USE_GPS, false),
            weatherLat = prefs.getFloat(KEY_WEATHER_LAT, 0f).toDouble(),
            weatherLon = prefs.getFloat(KEY_WEATHER_LON, 0f).toDouble(),
            notificationBridgeEnabled = prefs.getBoolean(KEY_NOTIFY_BRIDGE_ENABLED, true),
            notificationAllowlistOnly = prefs.getBoolean(KEY_NOTIFY_ALLOWLIST_ONLY, true),
            notificationAppOverrides = appOverrides,
            seenNotificationPackages = seenPkgs,
            coreSleepEnabled = prefs.getBoolean(KEY_CORE_SLEEP_ENABLED, true),
            continuousHrEnabled = prefs.getBoolean(KEY_CONTINUOUS_HR_ENABLED, true),
            spo2AutoEnabled = prefs.getBoolean(KEY_SPO2_AUTO_ENABLED, true),
            stressAutoEnabled = prefs.getBoolean(KEY_STRESS_AUTO_ENABLED, true),
            dndEnabled = prefs.getBoolean(KEY_DND_ENABLED, false),
            dndAllDay = prefs.getBoolean(KEY_DND_ALL_DAY, false),
            dndStartHour = prefs.getInt(KEY_DND_START_HOUR, 22),
            dndStartMin = prefs.getInt(KEY_DND_START_MIN, 0),
            dndEndHour = prefs.getInt(KEY_DND_END_HOUR, 7),
            dndEndMin = prefs.getInt(KEY_DND_END_MIN, 0),
            dndSyncFromPhone = prefs.getBoolean(KEY_DND_SYNC_PHONE, false),
            raiseToWakeEnabled = prefs.getBoolean(KEY_RAISE_TO_WAKE, true),
            sedentaryReminderEnabled = prefs.getBoolean(KEY_SEDENTARY_REMINDER, false),
            btLostRemindEnabled = prefs.getBoolean(KEY_BT_LOST_REMIND, false),
            notificationsForwardedCount = prefs.getInt(KEY_NOTIFY_FORWARDED_COUNT, 0),
            watchPushIntervalSeconds = prefs.getInt(KEY_WATCH_PUSH_INTERVAL_SEC, 0).coerceAtLeast(0),
            appLanguage = prefs.getString(KEY_APP_LANGUAGE, "auto").orEmpty().ifBlank { "auto" },
            autoReconnectEnabled = prefs.getBoolean(KEY_AUTO_RECONNECT, true),
            connectedNotificationEnabled = prefs.getBoolean(KEY_CONNECTED_NOTIFICATION, true),
            libreAppEnabled = prefs.getBoolean(KEY_LIBRE_APP_ENABLED, true),
            marstekAppEnabled = prefs.getBoolean(KEY_MARSTEK_APP_ENABLED, true),
            libreSyncIntervalMinutes = prefs.getInt(KEY_LIBRE_SYNC_MIN, 20).coerceAtLeast(0),
            marstekSyncIntervalMinutes = prefs.getInt(KEY_MARSTEK_SYNC_MIN, 30).coerceAtLeast(0),
            lastWatchAddress = prefs.getString(KEY_LAST_WATCH_ADDR, "").orEmpty(),
            lastWatchName = prefs.getString(KEY_LAST_WATCH_NAME, "").orEmpty(),
            powerSaverLevel = prefs.getInt(KEY_POWER_SAVER_LEVEL, 0).coerceIn(0, 3),
            lastFullChargeMs = prefs.getLong(KEY_LAST_FULL_CHARGE_MS, 0L)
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

    fun updateWeather(snapshot: WeatherSnapshot) {
        prefs.edit().putString(KEY_WEATHER, json.encodeToString(snapshot)).apply()
        _state.value = _state.value.copy(weather = snapshot)
    }

    fun updateHealth(snapshot: HealthSummarySnapshot) {
        prefs.edit().putString(KEY_HEALTH, json.encodeToString(snapshot)).apply()
        _state.value = _state.value.copy(health = snapshot)
    }

    fun recordWatchPush(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_PUSH, nowMs).apply()
        _state.value = _state.value.copy(lastWatchPushMs = nowMs)
    }

    fun setMirrorNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MIRROR_NOTIFY, enabled).apply()
        _state.value = _state.value.copy(mirrorNotificationEnabled = enabled)
    }

    fun setWeatherEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEATHER_ENABLED, enabled).apply()
        _state.value = _state.value.copy(weatherEnabled = enabled)
    }

    fun setWeatherCity(city: String) {
        val clean = city.trim().ifBlank { "Berlin" }
        prefs.edit().putString(KEY_WEATHER_CITY, clean).apply()
        _state.value = _state.value.copy(weatherCity = clean)
    }

    fun setWeatherUseGps(useGps: Boolean) {
        prefs.edit().putBoolean(KEY_WEATHER_USE_GPS, useGps).apply()
        _state.value = _state.value.copy(weatherUseGps = useGps)
    }

    fun updateWeatherCoords(lat: Double, lon: Double) {
        prefs.edit()
            .putFloat(KEY_WEATHER_LAT, lat.toFloat())
            .putFloat(KEY_WEATHER_LON, lon.toFloat())
            .apply()
        _state.value = _state.value.copy(weatherLat = lat, weatherLon = lon)
    }

    fun updateWorkouts(records: List<WorkoutSummaryRecord>) {
        val merged = (_state.value.workouts + records)
            .filter { it.startTimeSec > 0 && it.durationSec > 0 }
            .associateBy { listOf(it.deviceAddress, it.source, it.recordId, it.startTimeSec) }
            .values
            .sortedByDescending { it.startTimeSec }
        prefs.edit().putString(KEY_WORKOUTS, json.encodeToString(merged)).apply()
        _state.value = _state.value.copy(workouts = merged)
    }

    fun updateAlarms(items: List<WatchAlarmItem>) {
        val capped = items.take(5)
        prefs.edit().putString(KEY_ALARMS, json.encodeToString(capped)).apply()
        _state.value = _state.value.copy(alarms = capped)
    }

    fun updateContacts(items: List<FavoriteContact>) {
        val capped = items.take(10)
        prefs.edit().putString(KEY_CONTACTS, json.encodeToString(capped)).apply()
        _state.value = _state.value.copy(contacts = capped)
    }

    fun updateQuickReplies(replies: List<String>) {
        val clean = replies.map { it.trim() }.filter { it.isNotEmpty() }.take(10)
        prefs.edit().putString(KEY_QUICK_REPLIES, json.encodeToString(clean)).apply()
        _state.value = _state.value.copy(quickReplies = clean)
    }

    fun setSpo2AutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPO2_AUTO_ENABLED, enabled).apply()
        _state.value = _state.value.copy(spo2AutoEnabled = enabled)
    }

    fun setStressAutoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_STRESS_AUTO_ENABLED, enabled).apply()
        _state.value = _state.value.copy(stressAutoEnabled = enabled)
    }

    fun updateDndSettings(
        enabled: Boolean,
        allDay: Boolean,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        syncFromPhone: Boolean
    ) {
        prefs.edit()
            .putBoolean(KEY_DND_ENABLED, enabled)
            .putBoolean(KEY_DND_ALL_DAY, allDay)
            .putInt(KEY_DND_START_HOUR, startHour.coerceIn(0, 23))
            .putInt(KEY_DND_START_MIN, startMin.coerceIn(0, 59))
            .putInt(KEY_DND_END_HOUR, endHour.coerceIn(0, 23))
            .putInt(KEY_DND_END_MIN, endMin.coerceIn(0, 59))
            .putBoolean(KEY_DND_SYNC_PHONE, syncFromPhone)
            .apply()
        _state.value = _state.value.copy(
            dndEnabled = enabled,
            dndAllDay = allDay,
            dndStartHour = startHour.coerceIn(0, 23),
            dndStartMin = startMin.coerceIn(0, 59),
            dndEndHour = endHour.coerceIn(0, 23),
            dndEndMin = endMin.coerceIn(0, 59),
            dndSyncFromPhone = syncFromPhone
        )
    }

    fun setRaiseToWakeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_RAISE_TO_WAKE, enabled).apply()
        _state.value = _state.value.copy(raiseToWakeEnabled = enabled)
    }

    fun setSedentaryReminderEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SEDENTARY_REMINDER, enabled).apply()
        _state.value = _state.value.copy(sedentaryReminderEnabled = enabled)
    }

    fun setBtLostRemindEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_BT_LOST_REMIND, enabled).apply()
        _state.value = _state.value.copy(btLostRemindEnabled = enabled)
    }

    fun setPhoneRinging(ringing: Boolean) {
        _state.value = _state.value.copy(isPhoneRinging = ringing)
    }

    fun setNotificationBridgeEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFY_BRIDGE_ENABLED, enabled).apply()
        _state.value = _state.value.copy(notificationBridgeEnabled = enabled)
    }

    fun setNotificationAllowlistOnly(allowlistOnly: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFY_ALLOWLIST_ONLY, allowlistOnly).apply()
        _state.value = _state.value.copy(notificationAllowlistOnly = allowlistOnly)
    }

    fun setAppNotificationEnabled(pkg: String, enabled: Boolean) {
        if (pkg.isBlank()) return
        val updated = _state.value.notificationAppOverrides + (pkg to enabled)
        prefs.edit().putString(KEY_NOTIFY_APP_OVERRIDES, json.encodeToString(updated)).apply()
        _state.value = _state.value.copy(notificationAppOverrides = updated)
    }

    fun setAppNotificationsEnabled(pkgs: Collection<String>, enabled: Boolean) {
        val clean = pkgs.filter { it.isNotBlank() }
        if (clean.isEmpty()) return
        val updated = _state.value.notificationAppOverrides.toMutableMap()
        for (pkg in clean) {
            updated[pkg] = enabled
        }
        val immutable = updated.toMap()
        prefs.edit().putString(KEY_NOTIFY_APP_OVERRIDES, json.encodeToString(immutable)).apply()
        _state.value = _state.value.copy(notificationAppOverrides = immutable)
    }

    fun recordSeenNotificationPackage(pkg: String) {
        if (pkg.isBlank()) return
        val current = _state.value.seenNotificationPackages
        if (pkg in current) return
        val next = LinkedHashSet<String>(current.size + 1)
        next.addAll(current)
        next.add(pkg)
        while (next.size > 200) {
            val first = next.firstOrNull() ?: break
            next.remove(first)
        }
        val immutable = next.toSet()
        prefs.edit().putStringSet(KEY_SEEN_NOTIFY_PKGS, immutable).apply()
        _state.value = _state.value.copy(seenNotificationPackages = immutable)
    }

    fun setCoreSleepEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CORE_SLEEP_ENABLED, enabled).apply()
        _state.value = _state.value.copy(coreSleepEnabled = enabled)
    }

    fun setContinuousHrEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONTINUOUS_HR_ENABLED, enabled).apply()
        _state.value = _state.value.copy(continuousHrEnabled = enabled)
    }

    fun setWatchPushIntervalSeconds(seconds: Int) {
        val clean = seconds.coerceAtLeast(0)
        prefs.edit().putInt(KEY_WATCH_PUSH_INTERVAL_SEC, clean).apply()
        _state.value = _state.value.copy(watchPushIntervalSeconds = clean)
    }

    fun setAppLanguage(code: String) {
        val clean = code.trim().lowercase(Locale.ROOT).ifBlank { "auto" }
        prefs.edit().putString(KEY_APP_LANGUAGE, clean).apply()
        _state.value = _state.value.copy(appLanguage = clean)
    }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_RECONNECT, enabled).apply()
        _state.value = _state.value.copy(autoReconnectEnabled = enabled)
    }

    fun setConnectedNotificationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_CONNECTED_NOTIFICATION, enabled).apply()
        _state.value = _state.value.copy(connectedNotificationEnabled = enabled)
    }

    fun setLibreAppEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LIBRE_APP_ENABLED, enabled).apply()
        _state.value = _state.value.copy(libreAppEnabled = enabled)
    }

    fun setMarstekAppEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_MARSTEK_APP_ENABLED, enabled).apply()
        _state.value = _state.value.copy(marstekAppEnabled = enabled)
    }

    fun setLibreSyncIntervalMinutes(minutes: Int) {
        val clean = minutes.coerceAtLeast(0)
        prefs.edit().putInt(KEY_LIBRE_SYNC_MIN, clean).apply()
        _state.value = _state.value.copy(libreSyncIntervalMinutes = clean)
    }

    fun setMarstekSyncIntervalMinutes(minutes: Int) {
        val clean = minutes.coerceAtLeast(0)
        prefs.edit().putInt(KEY_MARSTEK_SYNC_MIN, clean).apply()
        _state.value = _state.value.copy(marstekSyncIntervalMinutes = clean)
    }

    fun incrementNotificationsForwarded() {
        val next = _state.value.notificationsForwardedCount + 1
        prefs.edit().putInt(KEY_NOTIFY_FORWARDED_COUNT, next).apply()
        _state.value = _state.value.copy(notificationsForwardedCount = next)
    }

    fun saveLastWatch(address: String, name: String) {
        prefs.edit()
            .putString(KEY_LAST_WATCH_ADDR, address)
            .putString(KEY_LAST_WATCH_NAME, name)
            .apply()
        _state.value = _state.value.copy(lastWatchAddress = address, lastWatchName = name)
    }

    fun recordFullCharge(nowMs: Long = System.currentTimeMillis()) {
        prefs.edit().putLong(KEY_LAST_FULL_CHARGE_MS, nowMs).apply()
        _state.value = _state.value.copy(lastFullChargeMs = nowMs)
    }

    fun applyPowerSaverLevel(level: Int) {
        val target = level.coerceIn(0, 3)
        val cur = _state.value
        val editor = prefs.edit()

        if (target == cur.powerSaverLevel) return
        val backupForBase = if (cur.powerSaverLevel == 0) {
            PowerSaverBackup(
                coreSleepEnabled = cur.coreSleepEnabled,
                continuousHrEnabled = cur.continuousHrEnabled,
                spo2AutoEnabled = cur.spo2AutoEnabled,
                stressAutoEnabled = cur.stressAutoEnabled,
                raiseToWakeEnabled = cur.raiseToWakeEnabled,
                sedentaryReminderEnabled = cur.sedentaryReminderEnabled,
                btLostRemindEnabled = cur.btLostRemindEnabled,
                weatherEnabled = cur.weatherEnabled,
                notificationBridgeEnabled = cur.notificationBridgeEnabled,
                libreSyncIntervalMinutes = cur.libreSyncIntervalMinutes,
                marstekSyncIntervalMinutes = cur.marstekSyncIntervalMinutes
            )
        } else {
            prefs.getString(KEY_POWER_SAVER_BACKUP, null)?.let {
                runCatching { json.decodeFromString<PowerSaverBackup>(it) }.getOrNull()
            }
        }
        if (target == 0) editor.remove(KEY_POWER_SAVER_BACKUP)
        else if (cur.powerSaverLevel == 0 && backupForBase != null) {
            editor.putString(KEY_POWER_SAVER_BACKUP, json.encodeToString(backupForBase))
        }
        val base = backupForBase?.let { backup -> cur.copy(
            coreSleepEnabled = backup.coreSleepEnabled,
            continuousHrEnabled = backup.continuousHrEnabled,
            spo2AutoEnabled = backup.spo2AutoEnabled,
            stressAutoEnabled = backup.stressAutoEnabled,
            raiseToWakeEnabled = backup.raiseToWakeEnabled,
            sedentaryReminderEnabled = backup.sedentaryReminderEnabled,
            btLostRemindEnabled = backup.btLostRemindEnabled,
            weatherEnabled = backup.weatherEnabled,
            notificationBridgeEnabled = backup.notificationBridgeEnabled,
            libreSyncIntervalMinutes = backup.libreSyncIntervalMinutes,
            marstekSyncIntervalMinutes = backup.marstekSyncIntervalMinutes
        ) } ?: cur

        val updated = when (target) {
            0 -> base.copy(powerSaverLevel = 0)
            1 -> base.copy(
                powerSaverLevel = 1,
                spo2AutoEnabled = false,
                stressAutoEnabled = false,
                sedentaryReminderEnabled = false,
                btLostRemindEnabled = false
            )
            2 -> base.copy(
                powerSaverLevel = 2,
                coreSleepEnabled = false,
                spo2AutoEnabled = false,
                stressAutoEnabled = false,
                raiseToWakeEnabled = false,
                sedentaryReminderEnabled = false,
                btLostRemindEnabled = false,
                weatherEnabled = false,
                libreSyncIntervalMinutes = 0,
                marstekSyncIntervalMinutes = 0
            )
            else -> base.copy(
                powerSaverLevel = 3,
                coreSleepEnabled = false,
                continuousHrEnabled = false,
                spo2AutoEnabled = false,
                stressAutoEnabled = false,
                raiseToWakeEnabled = false,
                sedentaryReminderEnabled = false,
                btLostRemindEnabled = false,
                weatherEnabled = false,
                notificationBridgeEnabled = false,
                libreSyncIntervalMinutes = 0,
                marstekSyncIntervalMinutes = 0
            )
        }

        editor
            .putInt(KEY_POWER_SAVER_LEVEL, updated.powerSaverLevel)
            .putBoolean(KEY_CORE_SLEEP_ENABLED, updated.coreSleepEnabled)
            .putBoolean(KEY_CONTINUOUS_HR_ENABLED, updated.continuousHrEnabled)
            .putBoolean(KEY_SPO2_AUTO_ENABLED, updated.spo2AutoEnabled)
            .putBoolean(KEY_STRESS_AUTO_ENABLED, updated.stressAutoEnabled)
            .putBoolean(KEY_RAISE_TO_WAKE, updated.raiseToWakeEnabled)
            .putBoolean(KEY_SEDENTARY_REMINDER, updated.sedentaryReminderEnabled)
            .putBoolean(KEY_BT_LOST_REMIND, updated.btLostRemindEnabled)
            .putBoolean(KEY_WEATHER_ENABLED, updated.weatherEnabled)
            .putBoolean(KEY_NOTIFY_BRIDGE_ENABLED, updated.notificationBridgeEnabled)
            .putInt(KEY_LIBRE_SYNC_MIN, updated.libreSyncIntervalMinutes)
            .putInt(KEY_MARSTEK_SYNC_MIN, updated.marstekSyncIntervalMinutes)
            .apply()

        _state.value = updated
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
        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todaySec = nowMs / 1000L
        val demoDays = (0..6).map { offset ->
            val dayMs = nowMs - offset * 86_400_000L
            val deep = 95 + (offset % 3) * 12
            val light = 270 + (offset % 4) * 15
            val awake = 18 + (offset % 2) * 8
            val total = deep + light
            DailyHealthRecord(
                dateIso = dayFmt.format(Date(dayMs)),
                dayStartSec = dayMs / 1000L,
                steps = 6400 + ((6 - offset) * 750),
                caloriesKcal = 280 + ((6 - offset) * 35),
                distanceMeters = 4500 + ((6 - offset) * 520),
                avgHeartRateBpm = 66 + (offset % 5),
                minHeartRateBpm = 52,
                maxHeartRateBpm = 132,
                restingHrBpm = 56,
                avgSpo2Pct = 97,
                minSpo2Pct = 94,
                skinTempC = 33.8f,
                avgStress = 34 + (offset % 4) * 5,
                deepSleepMinutes = deep,
                lightSleepMinutes = light,
                remSleepMinutes = ((total - deep) * 0.28).toInt(),
                awakeMinutes = awake,
                totalSleepMinutes = total,
                sleepEfficiencyPct = 93,
                sleepScore = 84,
                sleepStartSec = (dayMs / 1000L) - 7 * 3600L,
                sleepEndSec = dayMs / 1000L
            )
        }
        updateHealth(
            HealthSummarySnapshot(
                syncedAt = listOf("steps", "distance", "calories", "sleep", "pulse", "spo2", "stress").associateWith { nowMs },
                steps = 8420,
                caloriesKcal = 395,
                distanceMeters = 6120,
                sleepMinutes = 435,
                shallowSleepMinutes = 320,
                deepSleepMinutes = 115,
                remSleepMinutes = 90,
                awakeSleepMinutes = 22,
                sleepEfficiencyPct = 95,
                sleepScore = 86,
                breathingScore = 92,
                isRemEstimated = true,
                heartRateBpm = 68,
                heartRateTimestampSec = todaySec - 180,
                restingHrBpm = 56,
                latestSpo2Pct = 98,
                minSpo2Pct = 95,
                skinTempC = 33.9f,
                latestStressScore = 36,
                avgStressScore = 38,
                stressPoints = listOf(
                    StressPointSnapshot(todaySec - 14400, 32),
                    StressPointSnapshot(todaySec - 10800, 44),
                    StressPointSnapshot(todaySec - 7200, 39),
                    StressPointSnapshot(todaySec - 3600, 36)
                ),
                historyDays = demoDays,
                updatedAtMs = nowMs
            )
        )
        updateWorkouts(
            listOf(
                WorkoutSummaryRecord(
                    recordId = 1,
                    workoutType = 258,
                    typeNameDe = "Laufen (Outdoor)",
                    startTimeSec = todaySec - 18_000L,
                    endTimeSec = todaySec - 15_900L,
                    durationSec = 2100,
                    distanceMeters = 5240,
                    caloriesKcal = 365,
                    steps = 5890,
                    hrMin = 112,
                    hrMax = 164,
                    source = "Demo"
                )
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
        l.bars.takeLast(12).forEach { barsArr.put(it) }

        val socBarsArr = JSONArray()
        m.socBars.takeLast(8).forEach { socBarsArr.put(it.coerceIn(0, 100)) }

        val dailyKwh = String.format(Locale.US, "%.1f", m.dailyPvWh / 1000.0)
        val marstekTimeText = if (m.hasValue && m.updatedAtMs > 0L) {
            SimpleDateFormat("HH:mm", Locale.GERMANY).format(Date(m.updatedAtMs))
        } else {
            "--:--"
        }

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
            put("mtm", marstekTimeText)
            put("mts", if (m.hasValue) m.updatedAtMs else 0L)
            if (socBarsArr.length() > 0) {
                put("sbars", socBarsArr)
            }
            if (m.socBarsStartLabel.isNotBlank()) put("st0", m.socBarsStartLabel)
            if (m.socBarsMidLabel.isNotBlank()) put("st1", m.socBarsMidLabel)
            if (m.socBarsEndLabel.isNotBlank()) put("st2", m.socBarsEndLabel)
            if (current.health.hasValue) {
                put("steps", current.health.steps)
                if (current.health.heartRateBpm > 0) put("hr", current.health.heartRateBpm)
            }
            if (current.weather.hasValue) {
                put("wTemp", current.weather.temperatureC)
            }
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
        private const val KEY_WEATHER = "weather_snapshot_json"
        private const val KEY_HEALTH = "health_snapshot_json"
        private const val KEY_LAST_PUSH = "last_watch_push_ms"
        private const val KEY_MIRROR_NOTIFY = "mirror_notification_enabled"
        private const val KEY_WEATHER_ENABLED = "weather_enabled"
        private const val KEY_WEATHER_CITY = "weather_city"
        private const val KEY_WEATHER_USE_GPS = "weather_use_gps"
        private const val KEY_WEATHER_LAT = "weather_lat"
        private const val KEY_WEATHER_LON = "weather_lon"
        private const val KEY_WORKOUTS = "workouts_json"
        private const val KEY_ALARMS = "alarms_json"
        private const val KEY_CONTACTS = "contacts_json"
        private const val KEY_QUICK_REPLIES = "quick_replies_json"
        private const val KEY_SPO2_AUTO_ENABLED = "spo2_auto_enabled"
        private const val KEY_STRESS_AUTO_ENABLED = "stress_auto_enabled"
        private const val KEY_DND_ENABLED = "dnd_enabled"
        private const val KEY_DND_ALL_DAY = "dnd_all_day"
        private const val KEY_DND_START_HOUR = "dnd_start_hour"
        private const val KEY_DND_START_MIN = "dnd_start_min"
        private const val KEY_DND_END_HOUR = "dnd_end_hour"
        private const val KEY_DND_END_MIN = "dnd_end_min"
        private const val KEY_DND_SYNC_PHONE = "dnd_sync_phone"
        private const val KEY_RAISE_TO_WAKE = "raise_to_wake_enabled"
        private const val KEY_SEDENTARY_REMINDER = "sedentary_reminder_enabled"
        private const val KEY_BT_LOST_REMIND = "bt_lost_remind_enabled"
        private const val KEY_NOTIFY_BRIDGE_ENABLED = "notify_bridge_enabled"
        private const val KEY_NOTIFY_ALLOWLIST_ONLY = "notify_allowlist_only"
        private const val KEY_NOTIFY_APP_OVERRIDES = "notify_app_overrides_json"
        private const val KEY_SEEN_NOTIFY_PKGS = "seen_notify_pkgs"
        private const val KEY_CORE_SLEEP_ENABLED = "core_sleep_enabled"
        private const val KEY_CONTINUOUS_HR_ENABLED = "continuous_hr_enabled"
        private const val KEY_NOTIFY_FORWARDED_COUNT = "notify_forwarded_count"
        private const val KEY_WATCH_PUSH_INTERVAL_SEC = "watch_push_interval_sec"
        private const val KEY_APP_LANGUAGE = "app_language"
        private const val KEY_AUTO_RECONNECT = "auto_reconnect_enabled"
        private const val KEY_CONNECTED_NOTIFICATION = "connected_notification_enabled"
        private const val KEY_LIBRE_APP_ENABLED = "libre_app_enabled"
        private const val KEY_MARSTEK_APP_ENABLED = "marstek_app_enabled"
        private const val KEY_LIBRE_SYNC_MIN = "libre_sync_interval_min"
        private const val KEY_MARSTEK_SYNC_MIN = "marstek_sync_interval_min"
        private const val KEY_LAST_WATCH_ADDR = "last_watch_addr"
        private const val KEY_LAST_WATCH_NAME = "last_watch_name"
        private const val KEY_POWER_SAVER_LEVEL = "power_saver_level"
        private const val KEY_POWER_SAVER_BACKUP = "power_saver_backup_json"
        private const val KEY_LAST_FULL_CHARGE_MS = "last_full_charge_ms"
    }
}
