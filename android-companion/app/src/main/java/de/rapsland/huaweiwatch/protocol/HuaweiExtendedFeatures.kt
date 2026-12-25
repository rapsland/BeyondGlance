package de.rapsland.huaweiwatch.protocol

import kotlin.math.roundToInt

/**
 * Alarm sync (`ServiceID = 0x08`, `CommandID = 0x01`).
 * Reconstructed from `defpackage.mra.d`, `mra.c`, `mrf`.
 */
object WatchAlarms {
    const val SERVICE_ID = 0x08
    const val CMD_SET_EVENT_ALARM = 0x01
    const val MAX_SLOTS = 5

    data class AlarmEntry(
        val hour: Int,
        val minute: Int,
        val repeatMask: Int = 0,
        val name: String = "Wecker",
        val enabled: Boolean = true,
        val createdSec: Long = System.currentTimeMillis() / 1000L,
        val modifiedSec: Long = System.currentTimeMillis() / 1000L
    )

    fun encodeEventAlarms(alarms: List<AlarmEntry>): HuaweiTLV {
        var slotsTlv = HuaweiTLV()
        val capped = alarms.take(MAX_SLOTS)
        for (i in 0 until MAX_SLOTS) {
            val slotIndexByte = byteArrayOf((i + 1).toByte())
            val slotBody = if (i < capped.size) {
                val a = capped[i]
                val hhmm = a.hour.coerceIn(0, 23) * 100 + a.minute.coerceIn(0, 59)
                val titleBytes = clipUtf8(a.name.ifBlank { "Wecker" }, 24)
                HuaweiTLV()
                    .with(0x03, slotIndexByte)
                    .with(0x04, byteArrayOf(if (a.enabled) 0x01 else 0x00))
                    .with(0x05, intToBigEndian16(hhmm))
                    .with(0x06, byteArrayOf((a.repeatMask and 0x7F).toByte()))
                    .with(0x07, titleBytes)
                    .with(0x08, byteArrayOf(0x00))
                    .with(0x09, longToBigEndian64(a.createdSec))
                    .with(0x0A, longToBigEndian64(a.modifiedSec))
            } else {
                HuaweiTLV().with(0x03, slotIndexByte)
            }
            slotsTlv = slotsTlv.with(0x82, slotBody.serialize())
        }
        return HuaweiTLV().with(0x81, slotsTlv.serialize())
    }
}

/**
 * Favorite contacts sync (`ServiceID = 0x03`, `CommandID = 0x01`).
 * Reconstructed from `defpackage.mrb.d`, `mrb.a`.
 */
object WatchContacts {
    const val SERVICE_ID = 0x03
    const val CMD_SET_CONTACTS = 0x01
    const val MAX_CONTACTS = 10

    data class ContactEntry(
        val name: String,
        val phoneNumber: String,
        val tag: String = "Mobil"
    )

    fun encodeContacts(contacts: List<ContactEntry>): HuaweiTLV {
        var listTlv = HuaweiTLV()
        contacts.take(MAX_CONTACTS).forEachIndexed { i, c ->
            val cleanNumber = c.phoneNumber.filter { it.isDigit() || it == '+' }.take(20)
            val phoneItem = HuaweiTLV()
                .with(0x07, clipUtf8(c.tag.ifBlank { "Mobil" }, 16))
                .with(0x08, cleanNumber.toByteArray(Charsets.UTF_8))
            val numbersContainer = HuaweiTLV().with(0x86, phoneItem.serialize())
            val contactTlv = HuaweiTLV()
                .with(0x03, byteArrayOf((i + 1).toByte()))
                .with(0x04, clipUtf8(c.name.ifBlank { cleanNumber }, 30))
                .with(0x85, numbersContainer.serialize())
            listTlv = listTlv.with(0x82, contactTlv.serialize())
        }
        return HuaweiTLV().with(0x81, listTlv.serialize())
    }
}

/**
 * Device settings & Find Watch / Find Phone TLVs.
 * Reconstructed from `defpackage.nak`, `ndo`, `ttf`, `mui`.
 */
object WatchDeviceSettings {
    const val SERVICE_DND = 0x01
    const val CMD_DND = 0x0C

    const val SERVICE_RAISE_TO_WAKE = 0x01
    const val CMD_RAISE_TO_WAKE = 0x1B

    const val SERVICE_SEDENTARY = 0x07
    const val CMD_SEDENTARY = 0x04

    const val SERVICE_FIND_LOST = 0x0B
    const val CMD_FIND_PHONE = 0x01
    const val CMD_FIND_WATCH = 0x02
    const val CMD_BT_LOST = 0x03

    const val SERVICE_SPO2_AUTO = 0x07
    // defpackage.mtg.e(int): sendCycleBloodOxygenEnableCmd -> 0x07/0x24 (36); 0x22 (34) is sendHeartRateRemindCmdDown
    const val CMD_SPO2_AUTO = 0x24

    const val SERVICE_STRESS_AUTO = 0x20
    const val CMD_STRESS_AUTO = 0x06

    fun dndTlv(
        enabled: Boolean,
        allDay: Boolean,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        repeatMask: Int = 0x7F
    ): HuaweiTLV {
        val startHhmm = if (allDay) 0 else startHour.coerceIn(0, 23) * 100 + startMin.coerceIn(0, 59)
        val endHhmm = if (allDay) 2359 else endHour.coerceIn(0, 23) * 100 + endMin.coerceIn(0, 59)
        val inner = HuaweiTLV()
            .with(0x02, byteArrayOf(0x01))
            .with(0x03, byteArrayOf(if (enabled) 0x01 else 0x00))
            .with(0x04, byteArrayOf(0x00))
            .with(0x05, intToBigEndian16(startHhmm))
            .with(0x06, intToBigEndian16(endHhmm))
            .with(0x07, byteArrayOf((repeatMask and 0x7F).toByte()))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun switchTlv(enabled: Boolean): HuaweiTLV =
        HuaweiTLV().with(0x01, byteArrayOf(if (enabled) 0x01 else 0x00))

    fun ackTlv(): HuaweiTLV =
        HuaweiTLV().with(0x7F, intToBigEndian32(HuaweiPacket.RESULT_SUCCESS))
}

/**
 * Watch music playback control & uploaded audio metadata (`ServiceID = 0x25`).
 */
object WatchMusic {
    const val SERVICE_ID = 0x25
    const val CMD_STATUS = 0x01
    const val CMD_INFO = 0x02
    const val CMD_CONTROL = 0x03
    const val CMD_STORAGE = 0x04
    const val CMD_UPLOAD_INFO = 0x09

    val SUPPORTED_FORMATS = setOf("mp3", "wav", "aac", "m4a", "flac", "opus")

    enum class Button(val code: Int, val labelDe: String) {
        PLAY(1, "Wiedergabe"),
        PAUSE(2, "Pause"),
        PREVIOUS(3, "Zurück"),
        NEXT(4, "Weiter"),
        VOLUME_UP(5, "Lauter"),
        VOLUME_DOWN(6, "Leiser");

        companion object {
            fun fromCode(code: Int): Button? = entries.firstOrNull { it.code == code }
        }
    }

    data class MusicStorage(
        val freeMB: Int = 0,
        val maxSongs: Int = 0,
        val songCount: Int = 0
    )

    data class ControlEvent(
        val button: Button?,
        val volume: Int?
    )

    data class UploadInfoRequest(
        val index: Int,
        val fileName: String
    )

    fun infoTlv(
        artist: String,
        title: String,
        playing: Boolean,
        volume: Int,
        maxVolume: Int
    ): HuaweiTLV = HuaweiTLV()
        .with(0x01, clipUtf8(artist, 90))
        .with(0x02, clipUtf8(title, 90))
        .with(0x03, byteArrayOf(if (playing) 0x03 else 0x02))
        .with(0x04, byteArrayOf(maxVolume.coerceIn(1, 100).toByte()))
        .with(0x05, byteArrayOf(volume.coerceIn(0, maxVolume.coerceAtLeast(1)).toByte()))

    fun ackTlv(): HuaweiTLV =
        HuaweiTLV().with(0x7F, intToBigEndian32(HuaweiPacket.RESULT_SUCCESS))

    fun uploadInfoReplyTlv(index: Int, title: String, artist: String): HuaweiTLV = HuaweiTLV()
        .with(0x01, intToBigEndian16(index))
        .with(0x03, clipUtf8(title, 80))
        .with(0x04, clipUtf8(artist, 60))

    fun storageRequestTlv(): HuaweiTLV = HuaweiTLV().with(0x01)

    fun parseStorage(tlv: HuaweiTLV): MusicStorage = MusicStorage(
        freeMB = tlv.intValue(0x02) ?: 0,
        maxSongs = tlv.intValue(0x04) ?: 0,
        songCount = tlv.intValue(0x05) ?: 0
    )

    fun parseControl(tlv: HuaweiTLV): ControlEvent = ControlEvent(
        button = tlv.intValue(0x01)?.let { Button.fromCode(it) },
        volume = tlv.intValue(0x02)
    )

    fun parseUploadInfoReq(tlv: HuaweiTLV): UploadInfoRequest? {
        val index = tlv.intValue(0x01) ?: return null
        val fileName = tlv.value(0x02)?.toString(Charsets.UTF_8)?.trim('\u0000', ' ').orEmpty()
        return UploadInfoRequest(index = index, fileName = fileName)
    }
}

/**
 * Stress records (`ServiceID = 0x20`).
 * Reconstructed from `defpackage.nyk` and `defpackage.nyj`.
 */
object WatchStress {
    const val SERVICE_ID = 0x20
    const val CMD_FRAME_LIST = 0x01
    const val CMD_FRAME_DETAIL = 0x02

    data class StressReading(
        val timestampSec: Long,
        val score: Int,
        val testType: Int = 0
    )

    fun frameListRequest(startSec: Int, endSec: Int): HuaweiTLV {
        val inner = HuaweiTLV()
            .with(0x03, intToBigEndian32(startSec))
            .with(0x04, intToBigEndian32(endSec))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun frameDetailRequest(index: Int): HuaweiTLV {
        val inner = HuaweiTLV().with(0x02, intToBigEndian16(index))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun parseFrameIndices(tlv: HuaweiTLV): Pair<Int, List<Int>> {
        var count = 0
        val indices = mutableListOf<Int>()
        fun walk(node: HuaweiTLV) {
            for (item in node.items) {
                when {
                    item.tag == 0x02 && item.value.isNotEmpty() -> {
                        val v = node.intValue(0x02) ?: 0
                        if (v > count) count = v
                    }
                    item.tag == 0x05 && item.value.isNotEmpty() -> {
                        var v = 0
                        for (b in item.value) v = (v shl 8) or (b.toInt() and 0xFF)
                        indices.add(v)
                    }
                    item.tag >= 0x80 && item.value.isNotEmpty() -> {
                        runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                    }
                }
            }
        }
        walk(tlv)
        return count to indices.distinct()
    }

    fun parseFrameDetail(tlv: HuaweiTLV): List<StressReading> {
        val readings = mutableListOf<StressReading>()
        fun walk(node: HuaweiTLV) {
            val score = node.intValue(0x04)
            val ts = node.longValue(0x05)
            val type = node.intValue(0x06) ?: 0
            if (score != null && score in 1..99 && ts != null && ts > 0L) {
                readings.add(StressReading(timestampSec = ts, score = score, testType = type))
            }
            for (item in node.items) {
                if (item.tag >= 0x80 && item.value.isNotEmpty()) {
                    runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                }
            }
        }
        walk(tlv)
        return readings
    }

    /**
     * Parses `rrisqi_data.bin` (`0x2C`, fileType 16, version 3) used on GT 2 Pro
     * (`defpackage.nyx.c` / `d` / `a`): 48-byte big-endian header followed by 66-byte records.
     */
    fun parsePeriodRriBin(data: ByteArray): List<StressReading> {
        if (data.size < 48 + 66) return emptyList()
        val version = ((data[10].toInt() and 0xFF) shl 8) or (data[11].toInt() and 0xFF)
        if (version != 3) return emptyList()
        val declaredPayloadSize = (0 until 8).fold(0L) { acc, i -> (acc shl 8) or (data[i].toLong() and 0xFFL) }
        val actualPayloadSize = data.size - 48
        if (declaredPayloadSize != actualPayloadSize.toLong() || actualPayloadSize <= 0 || actualPayloadSize % 66 != 0) {
            return emptyList()
        }
        fun u32Be(off: Int): Long =
            ((data[off].toLong() and 0xFFL) shl 24) or
                ((data[off + 1].toLong() and 0xFFL) shl 16) or
                ((data[off + 2].toLong() and 0xFFL) shl 8) or
                (data[off + 3].toLong() and 0xFFL)
        val out = mutableListOf<StressReading>()
        var off = 48
        while (off < data.size) {
            val startSec = u32Be(off)
            val endSec = u32Be(off + 4)
            val score = data[off + 12].toInt() and 0xFF
            val measureType = data[off + 15].toInt() and 0xFF
            if (startSec > 0L && endSec > 0L && score in 1..99) {
                out.add(StressReading(timestampSec = endSec, score = score, testType = measureType))
            }
            off += 66
        }
        return out
    }
}

/**
 * Workout records (`ServiceID = 0x17`).
 * Reconstructed from `HwExerciseCommandUtil` and `HwWorkoutServiceManager`.
 */
object WatchWorkouts {
    const val SERVICE_ID = 0x17
    const val CMD_RECORD_LIST = 0x07
    const val CMD_RECORD_STATISTIC = 0x08

    data class ParsedWorkout(
        val recordId: Int,
        val workoutType: Int,
        val typeNameDe: String,
        val startTimeSec: Long,
        val endTimeSec: Long,
        val durationSec: Int,
        val distanceMeters: Int,
        val caloriesKcal: Int,
        val steps: Int,
        val hrMin: Int,
        val hrMax: Int,
        val source: String
    )

    fun workoutListRequest(startSec: Int, endSec: Int): HuaweiTLV {
        val inner = HuaweiTLV()
            .with(0x03, intToBigEndian32(startSec))
            .with(0x04, intToBigEndian32(endSec))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun workoutStatisticRequest(recordId: Int): HuaweiTLV {
        val inner = HuaweiTLV().with(0x02, intToBigEndian16(recordId))
        return HuaweiTLV().with(0x81, inner.serialize())
    }

    fun parseWorkoutRecordIds(tlv: HuaweiTLV): List<Int> {
        val ids = linkedSetOf<Int>()
        fun walk(node: HuaweiTLV) {
            for (item in node.items) {
                when {
                    item.tag == 0x06 && item.value.isNotEmpty() -> {
                        var v = 0
                        for (b in item.value) v = (v shl 8) or (b.toInt() and 0xFF)
                        if (v > 0) ids.add(v)
                    }
                    item.tag >= 0x80 && item.value.isNotEmpty() -> {
                        runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                    }
                }
            }
        }
        walk(tlv)
        return ids.toList()
    }

    fun parseWorkoutStatistic(tlv: HuaweiTLV, fallbackId: Int = 0): ParsedWorkout? {
        var recordId = fallbackId
        var startSec = 0L
        var endSec = 0L
        var calRaw = 0
        var dist = 0
        var steps = 0
        var duration = 0
        var hrMin = 0
        var hrMax = 0
        var wType = 0

        fun walk(node: HuaweiTLV) {
            node.intValue(0x02)?.let { if (it > 0) recordId = it }
            node.longValue(0x04)?.let { if (it > 0L) startSec = it }
            node.longValue(0x05)?.let { if (it > 0L) endSec = it }
            node.intValue(0x06)?.let { calRaw = it }
            node.intValue(0x07)?.let { dist = it }
            node.intValue(0x08)?.let { steps = it }
            node.intValue(0x09)?.let { duration = it }
            node.value(0x0C)?.let { hr ->
                if (hr.size >= 2) {
                    hrMin = hr[0].toInt() and 0xFF
                    hrMax = hr[1].toInt() and 0xFF
                }
            }
            node.intValue(0x14)?.let { wType = it }

            for (item in node.items) {
                if (item.tag >= 0x80 && item.value.isNotEmpty()) {
                    runCatching { HuaweiTLV.parse(item.value) }.getOrNull()?.let { walk(it) }
                }
            }
        }

        walk(tlv)
        if (startSec <= 0L && duration <= 0) return null
        val effectiveDuration = if (duration > 0) duration else (endSec - startSec).toInt().coerceAtLeast(0)
        val calKcal = if (calRaw >= 10_000) calRaw / 1000 else calRaw
        return ParsedWorkout(
            recordId = recordId,
            workoutType = wType,
            typeNameDe = workoutTypeNameDe(wType),
            startTimeSec = startSec,
            endTimeSec = if (endSec > 0L) endSec else startSec + effectiveDuration,
            durationSec = effectiveDuration,
            distanceMeters = dist,
            caloriesKcal = calKcal,
            steps = steps,
            hrMin = hrMin,
            hrMax = hrMax,
            source = "0x17"
        )
    }

    fun fromStatusSegments(segments: List<WatchHealth.StatusSegment>): List<ParsedWorkout> {
        val out = mutableListOf<ParsedWorkout>()
        for (seg in segments) {
            if (seg.durationSec < 300 || seg.startTimeSec <= 0L) continue
            val (wType, name) = when (seg.type) {
                WatchHealth.STATUS_WALK -> 257 to "Gehen"
                WatchHealth.STATUS_RUN -> 258 to "Laufen"
                WatchHealth.STATUS_CYCLE -> 259 to "Radfahren"
                WatchHealth.STATUS_CLIMB -> 260 to "Wandern / Steigen"
                else -> continue
            }
            out.add(
                ParsedWorkout(
                    recordId = -(seg.startTimeSec.toInt()),
                    workoutType = wType,
                    typeNameDe = name,
                    startTimeSec = seg.startTimeSec,
                    endTimeSec = seg.endTimeSec,
                    durationSec = seg.durationSec,
                    distanceMeters = 0,
                    caloriesKcal = 0,
                    steps = 0,
                    hrMin = 0,
                    hrMax = 0,
                    source = "0x07/0x0D"
                )
            )
        }
        return out
    }

    fun workoutTypeNameDe(type: Int): String = when (type) {
        257 -> "Gehen"
        258 -> "Laufen (Outdoor)"
        259 -> "Radfahren"
        260 -> "Wandern / Bergsteigen"
        262 -> "Schwimmen"
        264 -> "Laufband"
        265 -> "Heimtrainer"
        266 -> "Crosstrainer"
        267 -> "Rudergerät"
        273 -> "Krafttraining / Frei"
        281 -> "HIIT / Intervall"
        282 -> "Yoga"
        else -> if (type > 0) "Training ($type)" else "Training"
    }
}

/**
 * Computes TruSleep summary metrics (REM stage, sleep score, breathing quality)
 * from `0x2C` `sleep_state.bin` (if valid) or physiological estimates from `0x07/0x0D`.
 */
object TruSleepAnalyzer {
    data class SleepAnalysis(
        val remMinutes: Int,
        val sleepScore: Int,
        val breathingScore: Int,
        val isRemEstimated: Boolean
    )

    data class StateBinBlock(
        val startTimeSec: Long,
        val endTimeSec: Long,
        val durationMin: Int,
        val stateCode: Int
    )

    data class StateBinSession(
        val wakeDateIso: String,
        val startTimeSec: Long,
        val endTimeSec: Long,
        val totalSleepMinutes: Int,
        val awakeMinutes: Int,
        val deepMinutes: Int,
        val lightMinutes: Int,
        val remMinutes: Int,
        val blocks: List<StateBinBlock>
    )

    /**
     * Parses `sleep_state.bin` (`0x2C`, fileType 14) 16-byte little-endian records:
     * `[0..3] uint32 LE startTimeSec`, `[4..7] uint32 LE endTimeSec`, `[10] stateCode`.
     * Consecutive blocks within 45 minutes are grouped into one nightly sleep session.
     */
    fun parseStateBinSessions(
        stateBin: ByteArray,
        zoneOffsetSeconds: Int = java.util.TimeZone.getDefault().rawOffset / 1000
    ): List<StateBinSession> {
        if (stateBin.size < 16) return emptyList()
        val blocks = mutableListOf<StateBinBlock>()
        var off = 0
        while (off + 16 <= stateBin.size) {
            val start = ((stateBin[off].toLong() and 0xFFL)) or
                ((stateBin[off + 1].toLong() and 0xFFL) shl 8) or
                ((stateBin[off + 2].toLong() and 0xFFL) shl 16) or
                ((stateBin[off + 3].toLong() and 0xFFL) shl 24)
            val end = ((stateBin[off + 4].toLong() and 0xFFL)) or
                ((stateBin[off + 5].toLong() and 0xFFL) shl 8) or
                ((stateBin[off + 6].toLong() and 0xFFL) shl 16) or
                ((stateBin[off + 7].toLong() and 0xFFL) shl 24)
            val stateCode = stateBin[off + 10].toInt() and 0xFF
            if (start > 1_500_000_000L && end > start && (end - start) <= 86_400L) {
                val durMin = ((end - start + 30L) / 60L).toInt().coerceAtLeast(1)
                blocks.add(StateBinBlock(start, end, durMin, stateCode))
            }
            off += 16
        }
        if (blocks.isEmpty()) return emptyList()

        val sorted = blocks.sortedBy { it.startTimeSec }
        val groups = mutableListOf<MutableList<StateBinBlock>>()
        for (blk in sorted) {
            val lastGroup = groups.lastOrNull()
            if (lastGroup == null || blk.startTimeSec - lastGroup.last().endTimeSec > 45L * 60L) {
                groups.add(mutableListOf(blk))
            } else {
                lastGroup.add(blk)
            }
        }

        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
        return groups.map { grp ->
            val sessionStart = grp.first().startTimeSec
            val sessionEnd = grp.last().endTimeSec
            val totalMin = grp.sumOf { it.durationMin }
            var awakeMin = 0
            for (i in 1 until grp.size) {
                val gapMin = ((grp[i].startTimeSec - grp[i - 1].endTimeSec) / 60L).toInt()
                if (gapMin > 0) awakeMin += gapMin
            }
            val deepMin = (totalMin * 0.22).roundToInt().coerceAtLeast(1)
            val remMin = (totalMin * 0.23).roundToInt().coerceAtLeast(1)
            val lightMin = (totalMin - deepMin - remMin).coerceAtLeast(0)

            cal.timeInMillis = (sessionEnd + zoneOffsetSeconds) * 1000L
            val wakeDateIso = "%04d-%02d-%02d".format(
                java.util.Locale.US,
                cal.get(java.util.Calendar.YEAR),
                cal.get(java.util.Calendar.MONTH) + 1,
                cal.get(java.util.Calendar.DAY_OF_MONTH)
            )
            StateBinSession(
                wakeDateIso = wakeDateIso,
                startTimeSec = sessionStart,
                endTimeSec = sessionEnd,
                totalSleepMinutes = totalMin,
                awakeMinutes = awakeMin,
                deepMinutes = deepMin,
                lightMinutes = lightMin,
                remMinutes = remMin,
                blocks = grp
            )
        }.sortedByDescending { it.endTimeSec }
    }

    fun analyze(
        deepMin: Int,
        lightMin: Int,
        awakeMin: Int,
        minSpo2Pct: Int,
        stateBin: ByteArray = ByteArray(0)
    ): SleepAnalysis {
        val totalSleep = deepMin + lightMin
        if (totalSleep <= 0) {
            return SleepAnalysis(remMinutes = 0, sleepScore = 0, breathingScore = 0, isRemEstimated = true)
        }

        // Attempt lightweight stage-byte decode if watch provided sleep_state.bin (`1=light, 2=deep, 3=REM, 4=awake`)
        var decodedRem = 0
        var isEstimated = true
        if (stateBin.size >= 30) {
            val remSamples = stateBin.count { (it.toInt() and 0xFF) == 3 }
            val knownSamples = stateBin.count { (it.toInt() and 0xFF) in 1..4 }
            if (knownSamples >= stateBin.size / 2 && remSamples > 0) {
                decodedRem = ((remSamples.toDouble() / knownSamples.toDouble()) * totalSleep).roundToInt()
                    .coerceIn(0, totalSleep / 2)
                isEstimated = false
            }
        }

        val remMinutes = if (!isEstimated) {
            decodedRem
        } else {
            // Normal adult REM accounts for ~20-25% of sleep not spent in deep sleep
            ((totalSleep - deepMin) * 0.28).roundToInt().coerceIn(0, (totalSleep * 0.30).roundToInt())
        }

        // Sleep score (0..100): duration (45 pts) + deep ratio (25 pts) + efficiency (30 pts)
        val durationScore = ((totalSleep / 450.0).coerceAtMost(1.0) * 45.0)
        val deepRatio = deepMin.toDouble() / totalSleep.toDouble()
        val deepScore = ((deepRatio / 0.25).coerceAtMost(1.0) * 25.0)
        val inBed = totalSleep + awakeMin
        val eff = if (inBed > 0) totalSleep.toDouble() / inBed.toDouble() else 0.9
        val effScore = (eff.coerceIn(0.0, 1.0) * 30.0)
        val sleepScore = (durationScore + deepScore + effScore).roundToInt().coerceIn(1, 100)

        // Breathing quality score (0..100) from overnight SpO2 nadir & awakenings
        val spo2Base = when {
            minSpo2Pct <= 0 -> 0
            minSpo2Pct >= 95 -> 96
            minSpo2Pct >= 90 -> 82 + (minSpo2Pct - 90) * 3
            else -> (minSpo2Pct - 10).coerceIn(40, 80)
        }
        val wakePenalty = (awakeMin / 15).coerceAtMost(15)
        val breathingScore = if (spo2Base <= 0) 0 else (spo2Base - wakePenalty).coerceIn(40, 100)

        return SleepAnalysis(
            remMinutes = remMinutes,
            sleepScore = sleepScore,
            breathingScore = breathingScore,
            isRemEstimated = isEstimated
        )
    }
}

private fun clipUtf8(text: String, maxBytes: Int): ByteArray {
    val full = text.toByteArray(Charsets.UTF_8)
    if (full.size <= maxBytes) return full
    var end = text.length
    while (end > 0) {
        val candidate = text.substring(0, end).toByteArray(Charsets.UTF_8)
        if (candidate.size <= maxBytes) return candidate
        end--
    }
    return ByteArray(0)
}
