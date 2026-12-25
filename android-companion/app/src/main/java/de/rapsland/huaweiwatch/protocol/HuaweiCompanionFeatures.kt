package de.rapsland.huaweiwatch.protocol

import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Huawei LinkLayer Time & Timezone sync (`ServiceID = 0x01`, `CommandID = 0x05`).
 * Reconstructed from `HandleIntentService.a` and `defpackage.cvu.c` in Huawei Health 17.0.10.300.
 */
object WatchTimeSync {
    const val SERVICE_ID = 0x01
    const val COMMAND_ID = 0x05

    fun buildTlv(
        nowMs: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): HuaweiTLV {
        var epochSec = (nowMs / 1000L).toInt()
        if ((nowMs % 1000L) >= 500L) {
            epochSec += 1
        }
        val offsetMs = timeZone.getOffset(nowMs)
        val offsetHours = offsetMs / 3_600_000
        val absHours = abs(offsetHours) + if (offsetMs < 0) 128 else 0
        val absMinutes = (abs(offsetMs % 3_600_000) * 60) / 3_600_000
        val tzPacked = ((absHours and 0xFF) shl 8) or (absMinutes and 0xFF)

        return HuaweiTLV()
            .with(0x01, intToBigEndian32(epochSec))
            .with(0x02, intToBigEndian16(tzPacked))
    }
}

/**
 * Huawei LinkLayer Weather push (`ServiceID = 0x0F`) and Location request (`0x18/0x06`).
 * Reconstructed from `defpackage.oem`, `defpackage.oel`, and `defpackage.oeq`.
 */
object WatchWeather {
    const val SERVICE_ID = 0x0F
    const val CMD_CURRENT = 0x01
    const val CMD_WATCH_TEMP_FLAG = 0x02
    const val CMD_WATCH_PRESSURE_REQ = 0x03
    const val CMD_WATCH_WEATHER_REQ = 0x04
    const val CMD_UNIT_REQ = 0x05
    const val CMD_WATCH_FORECAST_REQ = 0x06
    const val CMD_ERROR = 0x07
    const val CMD_FORECAST = 0x08
    const val CMD_ALTITUDE_REQ = 0x0A
    const val CMD_ERROR_EXPAND = 0x0C

    const val LOCATION_SERVICE_ID = 0x18
    const val CMD_LOCATION_REQ = 0x06
    const val CMD_CURRENT_GPS = 0x07

    data class WeatherConstraint(
        val weatherSupport: Boolean = true,
        val windSupport: Boolean = true,
        val pm25Support: Boolean = false,
        val temperatureSupport: Boolean = true,
        val locationNameSupport: Boolean = true,
        val temperatureCurrentSupport: Boolean = true,
        val unitSupport: Boolean = true,
        val aqiSupport: Boolean = false,
        val timeSupport: Boolean = false,
        val sourceSupport: Boolean = false,
        val sunriseSunsetSupport: Boolean = false,
        val moonPhaseSupport: Boolean = false,
        val uvIndexSupport: Boolean = false
    )

    data class CurrentWeatherPayload(
        val cityName: String,
        val currentTempC: Int,
        val highTempC: Int,
        val lowTempC: Int,
        val weatherIcon: Int,
        val windDirection: Int = 0,
        val windLevel: Int = 1,
        val airQualityIndexLevel: Int = 1,
        val pm25: Int = 10,
        val aqi: Int = 25,
        val uvIndex: Int = 1,
        val pressureHpa: Double = 1013.25,
        val temperatureUnit: Int = 0,
        val observationTimeSec: Int = (System.currentTimeMillis() / 1000L).toInt(),
        val weatherSource: String = "Open-Meteo"
    )

    data class HourlyForecastItem(
        val timestampSec: Int,
        val weatherIcon: Int,
        val tempC: Int
    )

    data class DailyForecastItem(
        val timestampSec: Int,
        val weatherIcon: Int,
        val highTempC: Int,
        val lowTempC: Int,
        val sunriseSec: Int = 0,
        val sunsetSec: Int = 0
    )

    fun mapWmoToHuaweiIcon(wmoCode: Int): Int = when (wmoCode) {
        0 -> 0
        1, 2 -> 1
        3 -> 2
        45, 48 -> 18
        51, 53, 55, 56, 57, 61 -> 7
        63 -> 8
        65, 66, 67 -> 9
        71, 73, 75, 77, 85, 86 -> 14
        80, 81, 82 -> 3
        95, 96, 99 -> 4
        else -> 99
    }

    fun windKmhToBeaufort(kmh: Double): Int = when {
        kmh < 1.0 -> 0
        kmh < 6.0 -> 1
        kmh < 12.0 -> 2
        kmh < 20.0 -> 3
        kmh < 29.0 -> 4
        kmh < 39.0 -> 5
        kmh < 50.0 -> 6
        kmh < 62.0 -> 7
        kmh < 75.0 -> 8
        kmh < 89.0 -> 9
        kmh < 103.0 -> 10
        kmh < 118.0 -> 11
        else -> 12
    }

    fun windDegreesToHuaweiDirection(degrees: Int): Int {
        val norm = ((degrees % 360) + 360) % 360
        return ((norm + 22.5) / 45.0).roundToInt() % 8
    }

    fun queryConstraintTlv(): HuaweiTLV = HuaweiTLV().with(0x01)

    /** `0x0F / 0x09` (`oel.a(DeviceInfo)`): notify watch of phone weather capabilities (`0x03` = future + sun/moon). */
    fun notifyCapabilityTlv(flags: Int = 0x03): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf((flags and 0xFF).toByte()))

    /**
     * `0x18 / 0x07` (`GpsAndTime.CurrentGPSRequest`): current timestamp + phone coordinates
     * sent between `0x0F/0x01` and `0x0F/0x08` by both Huawei Health and Gadgetbridge.
     */
    fun buildCurrentGpsTlv(
        timestampSec: Int,
        latitude: Double,
        longitude: Double
    ): HuaweiTLV {
        val lonBytes = java.nio.ByteBuffer.allocate(8)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putDouble(longitude)
            .array()
        val latBytes = java.nio.ByteBuffer.allocate(8)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putDouble(latitude)
            .array()
        return HuaweiTLV()
            .with(0x01, intToBigEndian32(timestampSec))
            .with(0x02, lonBytes)
            .with(0x03, latBytes)
    }

    fun weatherUnitTlv(unit: Int = 0): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(unit.coerceIn(0, 1).toByte()))

    fun weatherStatusSuccessTlv(): HuaweiTLV {
        val inner = HuaweiTLV()
            .with(0x02, byteArrayOf(0x00))
            .serialize()
        return HuaweiTLV().with(0x81, inner)
    }

    fun weatherLegacyStatusSuccessTlv(): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(0x00))

    fun buildAtmosphereTlv(pressureHpa: Double = 1013.25): HuaweiTLV {
        val safe = pressureHpa.coerceIn(850.0, 1100.0)
        val intPart = safe.toInt()
        val decPart = ((safe - intPart) * 100.0).roundToInt().coerceIn(0, 99)
        return HuaweiTLV()
            .with(0x02, intToBigEndian16(intPart))
            .with(0x03, byteArrayOf(0x00))
            .with(0x04, intToBigEndian16(decPart))
    }

    fun parseWeatherConstraint(
        baseByte: Int?,
        expandBytes: ByteArray? = null,
        futureByte: Int? = null
    ): WeatherConstraint {
        if (baseByte == null || baseByte == 0) return WeatherConstraint()
        val b = baseByte and 0xFF
        val lowExpand = if (expandBytes != null && expandBytes.size >= 2) expandBytes[1].toInt() and 0xFF else 0
        val f = (futureByte ?: 0) and 0xFF
        return WeatherConstraint(
            weatherSupport = (b and 0x01) != 0,
            windSupport = (b and 0x02) != 0,
            pm25Support = (b and 0x04) != 0,
            temperatureSupport = (b and 0x08) != 0,
            locationNameSupport = (b and 0x10) != 0,
            temperatureCurrentSupport = (b and 0x20) != 0,
            unitSupport = (b and 0x40) != 0,
            aqiSupport = (b and 0x80) != 0,
            timeSupport = (lowExpand and 0x01) != 0,
            sourceSupport = (lowExpand and 0x02) != 0,
            sunriseSunsetSupport = (f and 0x01) != 0,
            moonPhaseSupport = (f and 0x02) != 0
        )
    }

    /** Computes Huawei 1..8 moon phase code from Unix seconds. */
    fun computeMoonPhase(timestampSec: Int): Int {
        val synodicSec = 2_551_443.0 // 29.53059 days
        val phase = (((timestampSec.toLong() - 947_182_440L) % 2_551_443L + 2_551_443L) % 2_551_443L) / synodicSec
        return ((phase * 8.0).roundToInt() % 8) + 1
    }

    /**
     * Exact `0x0F / 0x01` encoder matching `defpackage.oem.c(mlb, oeo)` + `oem.d(mlb, oeo)`:
     * - `0x81`: `0x02` (`weatherIcon`), `0x03` (`windDirection`, `windLevel`)
     * - `0x04` (2B): `pm25` (only if `pm25Support` & `pm25 >= 0`)
     * - `0x85`: `0x06` (`highTempC`), `0x07` (`lowTempC`) (`oem.a` -> `SPORT_TYPE_VOLLEYBALL = 133 = 0x85`)
     * - `0x08`: `cityName` (UTF-8)
     * - `0x09` (1B signed): `currentTempC`
     * - `0x0A` (1B): `temperatureUnit` (`0` = Celsius, `1` = Fahrenheit)
     * - `0x0B` (2B): `aqi` (only if `aqiSupport` & `aqi >= 0`)
     * - `0x0C` (4B): `observationTimeSec` (only if `timeSupport`)
     * - `0x0E`: `weatherSource` (only if `sourceSupport`)
     * - `0x0F` (1B): `uvIndex` (only if `uvIndexSupport` & `uvIndex >= 0`, `oem.d` -> `oes.m()`)
     */
    fun buildCurrentWeatherTlv(
        weather: CurrentWeatherPayload,
        constraint: WeatherConstraint = WeatherConstraint()
    ): HuaweiTLV {
        var tlv = HuaweiTLV()

        var iconWind = HuaweiTLV()
        if (constraint.weatherSupport) {
            iconWind = iconWind.with(0x02, byteArrayOf(weather.weatherIcon.coerceIn(0, 255).toByte()))
        }
        if (constraint.windSupport) {
            iconWind = iconWind.with(
                0x03,
                byteArrayOf(
                    weather.windDirection.coerceIn(0, 255).toByte(),
                    weather.windLevel.coerceIn(0, 12).toByte()
                )
            )
        }
        val iconWindBytes = iconWind.serialize()
        if (iconWindBytes.isNotEmpty()) {
            tlv = tlv.with(0x81, iconWindBytes)
        }

        if (constraint.pm25Support && weather.pm25 >= 0) {
            tlv = tlv.with(0x04, intToBigEndian16(weather.pm25.coerceIn(0, 999)))
        }

        if (constraint.temperatureSupport) {
            // Verified against defpackage.oem.a (mlb.r()=lowestTemp, mlb.p()=highestTemp) and Gadgetbridge Weather.java:
            // 0x06 = lowTempC, 0x07 = highTempC inside container 0x85.
            val lowHigh = HuaweiTLV()
                .with(0x06, byteArrayOf(weather.lowTempC.coerceIn(-128, 127).toByte()))
                .with(0x07, byteArrayOf(weather.highTempC.coerceIn(-128, 127).toByte()))
                .serialize()
            tlv = tlv.with(0x85, lowHigh)
        }

        if (constraint.locationNameSupport) {
            val cityBytes = weather.cityName.ifBlank { "Berlin" }.take(64).toByteArray(Charsets.UTF_8)
            tlv = tlv.with(0x08, cityBytes)
        }

        if (constraint.temperatureCurrentSupport) {
            tlv = tlv.with(0x09, byteArrayOf(weather.currentTempC.coerceIn(-128, 127).toByte()))
        }

        if (constraint.unitSupport) {
            tlv = tlv.with(0x0A, byteArrayOf(weather.temperatureUnit.coerceIn(0, 1).toByte()))
        }

        if (constraint.aqiSupport && weather.aqi >= 0) {
            tlv = tlv.with(0x0B, intToBigEndian16(weather.aqi.coerceIn(0, 500)))
        }

        if (constraint.timeSupport) {
            tlv = tlv.with(0x0C, intToBigEndian32(weather.observationTimeSec))
        }

        if (constraint.sourceSupport && weather.weatherSource.isNotBlank()) {
            tlv = tlv.with(0x0E, weather.weatherSource.take(32).toByteArray(Charsets.UTF_8))
        }

        if (constraint.uvIndexSupport && weather.uvIndex >= 0) {
            tlv = tlv.with(0x0F, byteArrayOf(weather.uvIndex.coerceIn(0, 15).toByte()))
        }

        return tlv
    }

    /**
     * Exact `0x0F / 0x08` encoder matching `defpackage.oel.c` (`0x81` hourly + `0x90` daily).
     */
    fun buildForecastTlv(
        days: List<DailyForecastItem>,
        hours: List<HourlyForecastItem> = emptyList(),
        includeSunriseSunset: Boolean = false,
        includeMoonRiseSet: Boolean = false,
        includeMoonPhase: Boolean = false
    ): HuaweiTLV {
        var root = HuaweiTLV()
        if (hours.isNotEmpty()) {
            var hoursTlv = HuaweiTLV()
            for (h in hours.take(24)) {
                val item = HuaweiTLV()
                    .with(0x03, intToBigEndian32(h.timestampSec))
                    .with(0x04, byteArrayOf(h.weatherIcon.coerceIn(0, 255).toByte()))
                    .with(0x05, byteArrayOf(h.tempC.coerceIn(-128, 127).toByte()))
                    .serialize()
                hoursTlv = hoursTlv.with(0x82, item)
            }
            root = root.with(0x81, hoursTlv.serialize())
        }

        if (days.isNotEmpty()) {
            var daysTlv = HuaweiTLV()
            for (day in days.take(8)) {
                var item = HuaweiTLV()
                    .with(0x12, intToBigEndian32(day.timestampSec))
                    .with(0x13, byteArrayOf(day.weatherIcon.coerceIn(0, 255).toByte()))
                    .with(0x14, byteArrayOf(day.highTempC.coerceIn(-128, 127).toByte()))
                    .with(0x15, byteArrayOf(day.lowTempC.coerceIn(-128, 127).toByte()))
                if (includeSunriseSunset && day.sunriseSec > 0 && day.sunsetSec > 0) {
                    item = item
                        .with(0x16, intToBigEndian32(day.sunriseSec))
                        .with(0x17, intToBigEndian32(day.sunsetSec))
                }
                if (includeMoonRiseSet && day.sunriseSec > 0 && day.sunsetSec > 0) {
                    item = item
                        .with(0x1A, intToBigEndian32(day.sunsetSec))
                        .with(0x1B, intToBigEndian32(day.sunriseSec))
                }
                if (includeMoonPhase && day.timestampSec > 0) {
                    item = item.with(0x1E, byteArrayOf(computeMoonPhase(day.timestampSec).toByte()))
                }
                daysTlv = daysTlv.with(0x91, item.serialize())
            }
            root = root.with(0x90, daysTlv.serialize())
        }
        return root
    }
}

/**
 * Huawei LinkLayer Fitness, Heart Rate, and Sleep sync (`ServiceID = 0x07`).
 * Reconstructed from `defpackage.mtg`, `defpackage.mtd`, `defpackage.mtl`, and `defpackage.nyh`.
 */
object WatchHealth {
    const val SERVICE_ID = 0x07
    const val CMD_TODAY_TOTAL = 0x03
    const val CMD_SAMPLE_COUNT = 0x0A
    const val CMD_SAMPLE_FRAME = 0x0B
    const val CMD_STATUS_COUNT = 0x0C
    const val CMD_STATUS_FRAME = 0x0D
    const val CMD_CORE_SLEEP_SWITCH = 0x16
    const val CMD_SLEEP_STATE = 0x18
    const val CMD_CONTINUOUS_HR_SWITCH = 0x1C

    const val MOTION_DEEP_SLEEP = 6
    const val MOTION_SHALLOW_SLEEP = 7

    // Sample point types (defpackage.msr.c -> HiHealthData)
    const val SAMPLE_STEPS = 1
    const val SAMPLE_CALORIES = 2
    const val SAMPLE_DISTANCE = 3
    const val SAMPLE_ALTITUDE = 4
    const val SAMPLE_FLOORS = 5
    const val SAMPLE_RESTING_HR = 6
    const val SAMPLE_HEART_RATE = 7
    const val SAMPLE_SPO2 = 8
    const val SAMPLE_SKIN_TEMP = 9

    // Status segment types (defpackage.msr.b -> HiHealthData)
    const val STATUS_WALK = 1
    const val STATUS_RUN = 2
    const val STATUS_CYCLE = 3
    const val STATUS_CLIMB = 4
    const val STATUS_DEEP_SLEEP = 6
    const val STATUS_LIGHT_SLEEP = 7
    const val STATUS_NAP = 8
    const val STATUS_AWAKE_OR_STAND = 9

    data class SamplePoint(
        val timestampSec: Long,
        val type: Int,
        val value: Int,
        val durationSec: Int = 60,
        val intensity: Int = 0
    )

    data class StatusSegment(
        val startTimeSec: Long,
        val endTimeSec: Long,
        val durationSec: Int,
        val type: Int,
        val extraValue: Int = 0
    )

    data class DailyHealthSummary(
        val dateIso: String,
        val dayStartSec: Long,
        val steps: Int = 0,
        val caloriesKcal: Int = 0,
        val distanceMeters: Int = 0,
        val avgHeartRateBpm: Int = 0,
        val minHeartRateBpm: Int = 0,
        val maxHeartRateBpm: Int = 0,
        val restingHeartRateBpm: Int = 0,
        val avgSpo2Pct: Int = 0,
        val minSpo2Pct: Int = 0,
        val skinTempC: Float = 0f,
        val deepSleepMinutes: Int = 0,
        val lightSleepMinutes: Int = 0,
        val awakeMinutes: Int = 0,
        val napMinutes: Int = 0,
        val naps: List<Pair<Long, Long>> = emptyList(),
        val totalSleepMinutes: Int = 0,
        val sleepEfficiencyPct: Int = 0,
        val sleepStartSec: Long = 0L,
        val sleepEndSec: Long = 0L
    )

    data class WatchHealthSnapshot(
        val reported: Set<Int> = emptySet(),
        val steps: Int = 0,
        val caloriesKcal: Int = 0,
        val distanceMeters: Int = 0,
        val sleepMinutes: Int = 0,
        val shallowSleepMinutes: Int = 0,
        val deepSleepMinutes: Int = 0,
        val awakeSleepMinutes: Int = 0,
        val sleepEfficiencyPct: Int = 0,
        val heartRateBpm: Int = 0,
        val heartRateTimestampSec: Long = 0L,
        val restingHeartRateBpm: Int = 0,
        val latestSpo2Pct: Int = 0,
        val minSpo2Pct: Int = 0,
        val skinTempC: Float = 0f,
        val truSleepStateBytes: Int = 0,
        val truSleepDataBytes: Int = 0,
        val historyDays: List<DailyHealthSummary> = emptyList(),
        val updatedAtMs: Long = 0L
    )

    fun todayTotalsRequest(): HuaweiTLV = HuaweiTLV().with(0x01)

    fun coreSleepSwitchTlv(enabled: Boolean): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(if (enabled) 0x01 else 0x00))

    fun continuousHrSwitchTlv(enabled: Boolean): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(if (enabled) 0x01 else 0x00))

    fun sampleFrameCountRequest(startSec: Int, endSec: Int): HuaweiTLV {
        var inner = HuaweiTLV()
        if (startSec > 0) {
            inner = inner.with(0x03, intToBigEndian32(startSec))
            if (endSec > 0) {
                inner = inner.with(0x04, intToBigEndian32(endSec))
            }
        }
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun statusFrameCountRequest(startSec: Int, endSec: Int): HuaweiTLV =
        sampleFrameCountRequest(startSec, endSec)

    fun frameIndexRequest(index: Int): HuaweiTLV {
        val indexBytes = byteArrayOf(((index ushr 8) and 0xFF).toByte(), (index and 0xFF).toByte())
        val inner = HuaweiTLV().with(0x02, indexBytes)
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun parseFrameCount(tlv: HuaweiTLV): Int {
        var count = 0
        fun walk(node: HuaweiTLV) {
            node.intValue(0x02)?.let { if (it > count) count = it }
            for (item in node.items) {
                if (item.tag >= 0x80 && item.value.isNotEmpty()) {
                    runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                }
            }
        }
        walk(tlv)
        return count
    }

    /**
     * Parses `0x07 / 0x0B` sample frame (`defpackage.mtk.d(byte[])`).
     */
    fun parseSampleFrame(tlv: HuaweiTLV): List<SamplePoint> {
        val result = mutableListOf<SamplePoint>()
        // Bitmap bit -> (byteLength, mappedSampleType) from defpackage.mtk.e() & mtk.d()
        val bitmapSpec = listOf(
            Triple(0, 2, SAMPLE_ALTITUDE),
            Triple(1, 2, SAMPLE_STEPS),
            Triple(2, 2, SAMPLE_CALORIES),
            Triple(3, 2, SAMPLE_DISTANCE),
            Triple(4, 2, SAMPLE_FLOORS),
            Triple(5, 1, SAMPLE_RESTING_HR),
            Triple(6, 1, SAMPLE_HEART_RATE),
            Triple(8, 1, SAMPLE_SPO2),
            Triple(9, 1, SAMPLE_SKIN_TEMP)
        )

        fun decodePackedTag6(bytes: ByteArray, baseTimestampSec: Long, durationSec: Int, intensity: Int) {
            if (bytes.isEmpty()) return
            var headerLen = 0
            while (headerLen < bytes.size) {
                val b = bytes[headerLen].toInt() and 0xFF
                headerLen++
                if ((b and 0x80) == 0) break
            }
            if (headerLen >= bytes.size) return
            val bitmap = bytes.copyOfRange(0, headerLen)
            var offset = headerLen
            for ((bitIndex, byteLen, sampleType) in bitmapSpec) {
                val byteIdx = bitIndex / 8
                val bitInByte = bitIndex % 8
                if (byteIdx >= bitmap.size) continue
                val bitSet = ((bitmap[byteIdx].toInt() ushr bitInByte) and 0x01) != 0
                if (!bitSet) continue
                if (offset + byteLen > bytes.size) break
                var value = 0
                for (k in 0 until byteLen) {
                    value = (value shl 8) or (bytes[offset + k].toInt() and 0xFF)
                }
                offset += byteLen
                if (value > 0 || sampleType in SAMPLE_STEPS..SAMPLE_DISTANCE) {
                    result.add(
                        SamplePoint(
                            timestampSec = baseTimestampSec,
                            type = sampleType,
                            value = value,
                            durationSec = durationSec,
                            intensity = intensity
                        )
                    )
                }
            }
        }

        val outerNodes = tlv.items.filter { it.tag >= 0x80 && it.value.isNotEmpty() }
        val frameParents = if (outerNodes.isNotEmpty()) outerNodes.mapNotNull { runCatching { HuaweiTLV.parse(it.value) }.getOrNull() } else listOf(tlv)
        for (parent in frameParents) {
            // GT 2 Pro sends 0x81 { 0x02(idx), 0x03(startSec), 0x84(point)... } directly without an intermediate 0x82 wrapper.
            val frameList = if (parent.value(0x03) != null) {
                listOf(parent)
            } else {
                val frames = parent.items.filter { it.tag >= 0x80 && it.value.isNotEmpty() }
                if (frames.isNotEmpty()) frames.mapNotNull { runCatching { HuaweiTLV.parse(it.value) }.getOrNull() } else listOf(parent)
            }
            for (frame in frameList) {
                val frameStartSec = frame.intValue(0x03)?.toLong()?.and(0xFFFFFFFFL) ?: 0L
                val pointContainers = frame.items.filter { it.tag >= 0x80 && it.value.isNotEmpty() }
                for (pc in pointContainers) {
                    val pointParent = runCatching { HuaweiTLV.parse(pc.value) }.getOrNull() ?: continue
                    val subPoints = pointParent.items.filter { it.tag >= 0x80 && it.value.isNotEmpty() }
                    val pointNodes = if (subPoints.isNotEmpty()) {
                        subPoints.mapNotNull { runCatching { HuaweiTLV.parse(it.value) }.getOrNull() }
                    } else {
                        listOf(pointParent)
                    }
                    for (pt in pointNodes) {
                        val offsetMinutes = pt.intValue(0x05) ?: 0
                        val durationSec = pt.intValue(0x08) ?: 60
                        val intensity = pt.intValue(0x09) ?: 0
                        val tsSec = frameStartSec + offsetMinutes * 60L
                        for (field in pt.items) {
                            when (field.tag) {
                                0x05, 0x08, 0x09 -> Unit
                                0x06 -> decodePackedTag6(field.value, tsSec, durationSec, intensity)
                                else -> {
                                    if (field.tag < 0x80 && field.value.isNotEmpty()) {
                                        val v = pt.intValue(field.tag) ?: 0
                                        if (v > 0) {
                                            result.add(SamplePoint(tsSec, field.tag, v, durationSec, intensity))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return result
    }

    /**
     * Parses `0x07 / 0x0D` status frame (`defpackage.mth.c` & `defpackage.mth.e`).
     * Tag `0x04` = status type, Tag `0x05` = 4-byte startSec + 2-byte durationMinutes, Tag `0x06` = extra.
     */
    fun parseStatusFrame(tlv: HuaweiTLV): List<StatusSegment> {
        val result = mutableListOf<StatusSegment>()

        fun parseSegmentNode(seg: HuaweiTLV) {
            val type = seg.intValue(0x04) ?: return
            val durBytes = seg.value(0x05) ?: return
            if (durBytes.size < 6) return
            val startSec = ((durBytes[0].toLong() and 0xFFL) shl 24) or
                ((durBytes[1].toLong() and 0xFFL) shl 16) or
                ((durBytes[2].toLong() and 0xFFL) shl 8) or
                (durBytes[3].toLong() and 0xFFL)
            val durationMinutes = ((durBytes[4].toInt() and 0xFF) shl 8) or (durBytes[5].toInt() and 0xFF)
            val durationSec = durationMinutes * 60
            val extra = seg.intValue(0x06) ?: 0
            if (startSec > 0L && durationSec > 0) {
                result.add(
                    StatusSegment(
                        startTimeSec = startSec,
                        endTimeSec = startSec + durationSec,
                        durationSec = durationSec,
                        type = type,
                        extraValue = extra
                    )
                )
            }
        }

        fun walk(node: HuaweiTLV) {
            if (node.value(0x04) != null && node.value(0x05) != null) {
                parseSegmentNode(node)
            }
            for (item in node.items) {
                if (item.tag >= 0x80 && item.value.isNotEmpty()) {
                    runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                }
            }
        }

        walk(tlv)
        return result
    }

    /**
     * Aggregates multi-day [samples] (`0x07/0x0B`) and [statuses] (`0x07/0x0D`) into per-day summaries,
     * sorted newest day first.
     */
    fun aggregateHistory(
        samples: List<SamplePoint>,
        statuses: List<StatusSegment>,
        zoneOffsetSeconds: Int = java.util.TimeZone.getDefault().rawOffset / 1000
    ): List<DailyHealthSummary> {
        data class DayBucket(
            val dayStartSec: Long,
            var steps: Int = 0,
            var caloriesRaw: Int = 0,
            var distanceMeters: Int = 0,
            val hrValues: MutableList<Int> = mutableListOf(),
            val restingHrValues: MutableList<Int> = mutableListOf(),
            val spo2Values: MutableList<Int> = mutableListOf(),
            val skinTempValues: MutableList<Float> = mutableListOf(),
            var deepSleepSec: Int = 0,
            var lightSleepSec: Int = 0,
            var awakeSec: Int = 0,
            var sleepStartSec: Long = Long.MAX_VALUE,
            var sleepEndSec: Long = 0L
        )

        val buckets = linkedMapOf<Long, DayBucket>()
        fun bucketFor(tsSec: Long): DayBucket {
            val localSec = tsSec + zoneOffsetSeconds
            val dayIndex = Math.floorDiv(localSec, 86_400L)
            val dayStartUtc = dayIndex * 86_400L - zoneOffsetSeconds
            return buckets.getOrPut(dayIndex) { DayBucket(dayStartUtc) }
        }

        for (s in samples) {
            if (s.timestampSec <= 0L) continue
            val b = bucketFor(s.timestampSec)
            when (s.type) {
                SAMPLE_STEPS -> b.steps += s.value
                SAMPLE_CALORIES -> b.caloriesRaw += s.value
                SAMPLE_DISTANCE -> b.distanceMeters += s.value
                SAMPLE_RESTING_HR -> if (s.value in 30..150) b.restingHrValues.add(s.value)
                SAMPLE_HEART_RATE -> if (s.value in 25..240) b.hrValues.add(s.value)
                SAMPLE_SPO2 -> if (s.value in 70..100) b.spo2Values.add(s.value)
                SAMPLE_SKIN_TEMP -> {
                    val tempC = when {
                        s.value in 200..450 -> s.value / 10f
                        s.value in 25..45 -> s.value.toFloat()
                        else -> 0f
                    }
                    if (tempC > 0f) b.skinTempValues.add(tempC)
                }
            }
        }

        // Pass 1: group sleep segments per day into contiguous clusters (gap <= 45 min)
        // Longest cluster = main night sleep; additional clusters or STATUS_NAP (>= 10 min) = naps
        val sleepSegsByDay = mutableMapOf<Long, MutableList<StatusSegment>>()
        for (seg in statuses) {
            if (seg.startTimeSec <= 0L || seg.durationSec <= 0) continue
            if (seg.type == STATUS_DEEP_SLEEP || seg.type == STATUS_LIGHT_SLEEP || seg.type == STATUS_NAP) {
                val dayIdx = Math.floorDiv(seg.endTimeSec + zoneOffsetSeconds, 86_400L)
                sleepSegsByDay.getOrPut(dayIdx) { mutableListOf() }.add(seg)
            }
        }
        val napsByDay = mutableMapOf<Long, MutableList<Pair<Long, Long>>>()
        val napSecByDay = mutableMapOf<Long, Int>()
        for ((dayIdx, segs) in sleepSegsByDay) {
            val b = buckets.getOrPut(dayIdx) { DayBucket(dayIdx * 86_400L - zoneOffsetSeconds) }
            val sorted = segs.sortedBy { it.startTimeSec }
            val explicitNaps = sorted.filter { it.type == STATUS_NAP }
            val regularSleep = sorted.filter { it.type != STATUS_NAP }

            // Cluster regular sleep segments by 45-minute gap
            val clusters = mutableListOf<MutableList<StatusSegment>>()
            for (seg in regularSleep) {
                val last = clusters.lastOrNull()
                if (last == null || seg.startTimeSec - last.last().endTimeSec > 45L * 60L) {
                    clusters.add(mutableListOf(seg))
                } else {
                    last.add(seg)
                }
            }

            val mainCluster = clusters.maxByOrNull { c -> c.sumOf { it.durationSec } }
            val dayNaps = mutableListOf<Pair<Long, Long>>()
            var dayNapSec = 0

            if (mainCluster != null) {
                for (seg in mainCluster) {
                    when (seg.type) {
                        STATUS_DEEP_SLEEP -> b.deepSleepSec += seg.durationSec
                        STATUS_LIGHT_SLEEP -> b.lightSleepSec += seg.durationSec
                    }
                    if (seg.startTimeSec < b.sleepStartSec) b.sleepStartSec = seg.startTimeSec
                    if (seg.endTimeSec > b.sleepEndSec) b.sleepEndSec = seg.endTimeSec
                }
                for (cluster in clusters) {
                    if (cluster === mainCluster) continue
                    val durSec = cluster.sumOf { it.durationSec }
                    if (durSec >= 10 * 60) {
                        dayNapSec += durSec
                        dayNaps.add(cluster.first().startTimeSec to cluster.last().endTimeSec)
                    }
                }
            }

            // Cluster explicit STATUS_NAP segments (type 8)
            val napClusters = mutableListOf<MutableList<StatusSegment>>()
            for (seg in explicitNaps) {
                val last = napClusters.lastOrNull()
                if (last == null || seg.startTimeSec - last.last().endTimeSec > 20L * 60L) {
                    napClusters.add(mutableListOf(seg))
                } else {
                    last.add(seg)
                }
            }
            for (nc in napClusters) {
                val durSec = nc.sumOf { it.durationSec }
                if (durSec >= 5 * 60) {
                    dayNapSec += durSec
                    dayNaps.add(nc.first().startTimeSec to nc.last().endTimeSec)
                }
            }

            if (dayNaps.isNotEmpty()) {
                napsByDay[dayIdx] = dayNaps.sortedBy { it.first }.toMutableList()
                napSecByDay[dayIdx] = dayNapSec
            }
        }
        // Pass 2: attribute awake segments falling inside a sleep window
        for (seg in statuses) {
            if (seg.startTimeSec <= 0L || seg.durationSec <= 0) continue
            if (seg.type == STATUS_AWAKE_OR_STAND) {
                val b = bucketFor(seg.endTimeSec)
                if (b.sleepEndSec > 0L && seg.startTimeSec in b.sleepStartSec..b.sleepEndSec) {
                    b.awakeSec += seg.durationSec
                }
            }
        }

        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            timeZone = java.util.TimeZone.getTimeZone("UTC")
        }

        return buckets.entries
            .sortedByDescending { it.key }
            .map { (dayIndex, b) ->
                val calKcal = if (b.caloriesRaw >= 10_000) b.caloriesRaw / 1000 else b.caloriesRaw
                val deepMin = b.deepSleepSec / 60
                val lightMin = b.lightSleepSec / 60
                val awakeMin = b.awakeSec / 60
                val napMin = (napSecByDay[dayIndex] ?: 0) / 60
                val totalSleepMin = deepMin + lightMin + napMin
                val inBedMin = (deepMin + lightMin) + awakeMin
                val efficiency = if (inBedMin > 0 && (deepMin + lightMin) > 0) {
                    (((deepMin + lightMin) * 100.0) / inBedMin).toInt().coerceIn(0, 100)
                } else {
                    0
                }
                val dateIso = fmt.format(java.util.Date(dayIndex * 86_400_000L))
                DailyHealthSummary(
                    dateIso = dateIso,
                    dayStartSec = b.dayStartSec,
                    steps = b.steps,
                    caloriesKcal = calKcal,
                    distanceMeters = b.distanceMeters,
                    avgHeartRateBpm = if (b.hrValues.isNotEmpty()) b.hrValues.average().toInt() else 0,
                    minHeartRateBpm = b.hrValues.minOrNull() ?: 0,
                    maxHeartRateBpm = b.hrValues.maxOrNull() ?: 0,
                    restingHeartRateBpm = if (b.restingHrValues.isNotEmpty()) b.restingHrValues.average().toInt() else 0,
                    avgSpo2Pct = if (b.spo2Values.isNotEmpty()) b.spo2Values.average().toInt() else 0,
                    minSpo2Pct = b.spo2Values.minOrNull() ?: 0,
                    skinTempC = if (b.skinTempValues.isNotEmpty()) {
                        ((b.skinTempValues.average() * 10.0).toInt() / 10f)
                    } else 0f,
                    deepSleepMinutes = deepMin,
                    lightSleepMinutes = lightMin,
                    awakeMinutes = awakeMin,
                    napMinutes = napMin,
                    naps = napsByDay[dayIndex].orEmpty(),
                    totalSleepMinutes = totalSleepMin,
                    sleepEfficiencyPct = efficiency,
                    sleepStartSec = if (b.sleepStartSec == Long.MAX_VALUE) 0L else b.sleepStartSec,
                    sleepEndSec = b.sleepEndSec
                )
            }
    }

    fun parseTodayTotals(tlv: HuaweiTLV, nowMs: Long = System.currentTimeMillis()): WatchHealthSnapshot {
        var totalCalRaw = 0
        var motionCalSum = 0
        var totalSteps = 0
        var totalDistance = 0
        var totalSleep = 0
        var shallowSleep = 0
        var deepSleep = 0
        var hrBpm = 0
        var hrTs = 0L
        val reported = mutableSetOf<Int>()

        fun walk(node: HuaweiTLV) {
            val motionType = node.intValue(0x04)
            val steps = node.intValue(0x05)
            val motionCal = node.intValue(0x06)
            val dist = node.intValue(0x07)
            val sleep = node.intValue(0x08)
            if (steps != null && steps >= 0) reported.add(SAMPLE_STEPS)
            if (motionCal != null && motionCal >= 0) reported.add(SAMPLE_CALORIES)
            if (dist != null && dist >= 0) reported.add(SAMPLE_DISTANCE)
            val hasMotionFields = motionType != null || steps != null || motionCal != null || dist != null || sleep != null

            if (hasMotionFields) {
                if (steps != null && steps > 0) totalSteps += steps
                if (motionCal != null && motionCal > 0) motionCalSum += motionCal
                if (dist != null && dist > 0) totalDistance += dist
                if (sleep != null && sleep > 0) {
                    totalSleep += sleep
                    when (motionType) {
                        MOTION_SHALLOW_SLEEP -> shallowSleep += sleep
                        MOTION_DEEP_SLEEP -> deepSleep += sleep
                    }
                }
            }

            for (item in node.items) {
                when (item.tag) {
                    0x02 -> {
                        node.intValue(0x02)?.let { v ->
                            if (v >= 0) reported.add(SAMPLE_CALORIES)
                            if (v > totalCalRaw) totalCalRaw = v
                        }
                    }
                    0x09 -> {
                        if (item.value.size >= 5) {
                            val ts = ((item.value[0].toLong() and 0xFFL) shl 24) or
                                ((item.value[1].toLong() and 0xFFL) shl 16) or
                                ((item.value[2].toLong() and 0xFFL) shl 8) or
                                (item.value[3].toLong() and 0xFFL)
                            val bpm = item.value[4].toInt() and 0xFF
                            if (bpm in 25..240 && ts >= hrTs) {
                                hrTs = ts
                                hrBpm = bpm
                            }
                        }
                    }
                    else -> {
                        if (item.tag >= 0x80 && item.value.isNotEmpty()) {
                            runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                        }
                    }
                }
            }
        }

        walk(tlv)

        val chosenCalories = if (totalCalRaw > 0) totalCalRaw else motionCalSum
        val caloriesKcal = if (chosenCalories >= 10_000) chosenCalories / 1000 else chosenCalories

        return WatchHealthSnapshot(
            reported = reported,
            steps = totalSteps,
            caloriesKcal = caloriesKcal,
            distanceMeters = totalDistance,
            sleepMinutes = totalSleep,
            shallowSleepMinutes = shallowSleep,
            deepSleepMinutes = deepSleep,
            heartRateBpm = hrBpm,
            heartRateTimestampSec = hrTs,
            updatedAtMs = nowMs
        )
    }
}

/**
 * Huawei Common File Request Manager (`ServiceID = 0x2C`, `5.44.x`).
 * Used for pulling TruSleep files (`sleep_state.bin` type 14, `sleep_data.bin` type 15) from the watch.
 * Reconstructed from `defpackage.noo` and `defpackage.nyh`.
 */
object WatchCommonFileTransfer {
    const val SERVICE_ID = 0x2C
    const val CMD_REQUEST_FILE = 0x01
    const val CMD_FILE_HASH = 0x02
    const val CMD_FILE_CONSULT = 0x03
    const val CMD_REQUEST_CHUNK = 0x04
    const val CMD_CHUNK_DATA = 0x05
    const val CMD_DEVICE_STATUS = 0x06

    const val FILE_SLEEP_STATE_BIN = "sleep_state.bin"
    const val FILE_SLEEP_DATA_BIN = "sleep_data.bin"
    const val FILE_RRISQI_DATA_BIN = "rrisqi_data.bin"
    const val FILE_TYPE_SLEEP_STATE = 14
    const val FILE_TYPE_SLEEP_DATA = 15
    const val FILE_TYPE_RRISQI_DATA = 16

    data class FileConsultParams(
        val fileId: Int,
        val waitTimeoutSec: Int,
        val unitSize: Int,
        val maxApply: Int,
        val noEncrypt: Boolean
    )

    data class FileChunkPacket(
        val fileId: Int,
        val offset: Int,
        val psn: Int,
        val payload: ByteArray
    )

    fun requestFileTlv(fileName: String, fileType: Int, startSec: Int, endSec: Int): HuaweiTLV {
        var tlv = HuaweiTLV()
        if (fileName.isNotEmpty()) {
            tlv = tlv.with(0x01, fileName.toByteArray(Charsets.UTF_8))
        }
        tlv = tlv.with(0x02, byteArrayOf((fileType and 0xFF).toByte()))
        if (startSec >= 0 && endSec >= 0) {
            tlv = tlv.with(0x05, intToBigEndian32(startSec))
            tlv = tlv.with(0x06, intToBigEndian32(endSec))
        }
        return tlv
    }

    fun requestParamsTlv(fileId: Int): HuaweiTLV =
        HuaweiTLV()
            .with(0x01, byteArrayOf((fileId and 0xFF).toByte()))
            .with(0x02)
            .with(0x03)
            .with(0x04)
            .with(0x05)

    fun requestChunkTlv(fileId: Int, offset: Int, length: Int): HuaweiTLV =
        HuaweiTLV()
            .with(0x01, byteArrayOf((fileId and 0xFF).toByte()))
            .with(0x02, intToBigEndian32(offset))
            .with(0x03, intToBigEndian32(length))

    fun transferCompleteTlv(fileId: Int, status: Int = 1): HuaweiTLV =
        HuaweiTLV()
            .with(0x01, byteArrayOf((fileId and 0xFF).toByte()))
            .with(0x02, byteArrayOf((status and 0xFF).toByte()))

    fun parseFileHashResponse(tlv: HuaweiTLV): Pair<Int, ByteArray>? {
        val fileId = tlv.intValue(0x01) ?: return null
        val hash = tlv.value(0x03) ?: ByteArray(0)
        return fileId to hash
    }

    fun parseFileConsultResponse(tlv: HuaweiTLV): FileConsultParams? {
        val fileId = tlv.intValue(0x01) ?: return null
        val waitTimeout = tlv.intValue(0x02) ?: 5
        val unitSize = tlv.intValue(0x03) ?: 256
        val maxApply = tlv.intValue(0x04) ?: 4096
        val noEncrypt = (tlv.intValue(0x05) ?: 0) == 1
        return FileConsultParams(fileId, waitTimeout, unitSize, maxApply, noEncrypt)
    }

    /**
     * Parses raw `0x2C / 0x05` payload (`fileId[1] + offset[4] + psn[1] + data[...]`).
     */
    fun parseChunkDataPayload(dataAfterHeader: ByteArray): FileChunkPacket? {
        if (dataAfterHeader.size < 6) return null
        val fileId = dataAfterHeader[0].toInt() and 0xFF
        val offset = ((dataAfterHeader[1].toInt() and 0xFF) shl 24) or
            ((dataAfterHeader[2].toInt() and 0xFF) shl 16) or
            ((dataAfterHeader[3].toInt() and 0xFF) shl 8) or
            (dataAfterHeader[4].toInt() and 0xFF)
        val psn = dataAfterHeader[5].toInt() and 0xFF
        val payload = dataAfterHeader.copyOfRange(6, dataAfterHeader.size)
        return FileChunkPacket(fileId, offset, psn, payload)
    }
}
