package de.rapsland.huaweiwatch

import de.rapsland.huaweiwatch.protocol.HuaweiTLV
import de.rapsland.huaweiwatch.protocol.TruSleepAnalyzer
import de.rapsland.huaweiwatch.protocol.WatchAlarms
import de.rapsland.huaweiwatch.protocol.WatchContacts
import de.rapsland.huaweiwatch.protocol.WatchDeviceSettings
import de.rapsland.huaweiwatch.protocol.WatchFaceService
import de.rapsland.huaweiwatch.protocol.WatchHealth
import de.rapsland.huaweiwatch.protocol.WatchMusic
import de.rapsland.huaweiwatch.protocol.WatchStress
import de.rapsland.huaweiwatch.protocol.WatchWorkouts
import de.rapsland.huaweiwatch.protocol.intToBigEndian16
import de.rapsland.huaweiwatch.protocol.intToBigEndian32
import de.rapsland.huaweiwatch.protocol.longToBigEndian64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HuaweiExtendedProtocolTest {

    @Test
    fun alarmsEncodeFiveSlotsAndHhmm() {
        val tlv = WatchAlarms.encodeEventAlarms(
            listOf(
                WatchAlarms.AlarmEntry(hour = 6, minute = 45, repeatMask = 0x1F, name = "Aufstehen", enabled = true),
                WatchAlarms.AlarmEntry(hour = 21, minute = 5, repeatMask = 0x60, name = "Medizin", enabled = false)
            )
        )
        val outer = HuaweiTLV.parse(tlv.value(0x81)!!)
        val slots = outer.items.filter { it.tag == 0x82 }.map { HuaweiTLV.parse(it.value) }
        assertEquals(WatchAlarms.MAX_SLOTS, slots.size)

        assertEquals(1, slots[0].intValue(0x03))
        assertEquals(1, slots[0].intValue(0x04))
        assertEquals(645, slots[0].intValue(0x05))
        assertEquals(0x1F, slots[0].intValue(0x06))
        assertEquals("Aufstehen", slots[0].value(0x07)?.toString(Charsets.UTF_8))

        assertEquals(2, slots[1].intValue(0x03))
        assertEquals(0, slots[1].intValue(0x04))
        assertEquals(2105, slots[1].intValue(0x05))

        // Remaining empty slots keep index tag 0x03 only
        assertEquals(3, slots[2].intValue(0x03))
        assertEquals(null, slots[2].intValue(0x05))
    }

    @Test
    fun contactsEncodeSanitizesPhoneAndStructure() {
        val tlv = WatchContacts.encodeContacts(
            listOf(
                WatchContacts.ContactEntry(name = "Anna", phoneNumber = "+49 170-1234 567", tag = "Mobil")
            )
        )
        val list = HuaweiTLV.parse(tlv.value(0x81)!!)
        val entry = HuaweiTLV.parse(list.value(0x82)!!)
        assertEquals(1, entry.intValue(0x03))
        assertEquals("Anna", entry.value(0x04)?.toString(Charsets.UTF_8))
        val numbers = HuaweiTLV.parse(entry.value(0x85)!!)
        val phone = HuaweiTLV.parse(numbers.value(0x86)!!)
        assertEquals("Mobil", phone.value(0x07)?.toString(Charsets.UTF_8))
        assertEquals("+491701234567", phone.value(0x08)?.toString(Charsets.UTF_8))
    }

    @Test
    fun dndAndSwitchTlvEncoding() {
        val allDay = WatchDeviceSettings.dndTlv(
            enabled = true,
            allDay = true,
            startHour = 22,
            startMin = 30,
            endHour = 7,
            endMin = 15
        )
        val inner = HuaweiTLV.parse(allDay.value(0x81)!!)
        assertEquals(1, inner.intValue(0x03))
        assertEquals(0, inner.intValue(0x05))
        assertEquals(2359, inner.intValue(0x06))

        val scheduled = WatchDeviceSettings.dndTlv(
            enabled = true,
            allDay = false,
            startHour = 22,
            startMin = 30,
            endHour = 7,
            endMin = 15
        )
        val sInner = HuaweiTLV.parse(scheduled.value(0x81)!!)
        assertEquals(2230, sInner.intValue(0x05))
        assertEquals(715, sInner.intValue(0x06))

        assertEquals(1, WatchDeviceSettings.switchTlv(true).intValue(0x01))
        assertEquals(0, WatchDeviceSettings.switchTlv(false).intValue(0x01))
    }

    @Test
    fun musicCodecsRoundtrip() {
        val info = WatchMusic.infoTlv("Daft Punk", "Around the World", playing = true, volume = 8, maxVolume = 15)
        assertEquals("Daft Punk", info.value(0x01)?.toString(Charsets.UTF_8))
        assertEquals("Around the World", info.value(0x02)?.toString(Charsets.UTF_8))
        assertEquals(0x03, info.intValue(0x03))
        assertEquals(15, info.intValue(0x04))
        assertEquals(8, info.intValue(0x05))

        val storageTlv = HuaweiTLV()
            .with(0x02, intToBigEndian16(1840))
            .with(0x04, intToBigEndian16(500))
            .with(0x05, byteArrayOf(12))
        val storage = WatchMusic.parseStorage(storageTlv)
        assertEquals(1840, storage.freeMB)
        assertEquals(500, storage.maxSongs)
        assertEquals(12, storage.songCount)

        val ctrl = WatchMusic.parseControl(HuaweiTLV().with(0x01, byteArrayOf(4)).with(0x02, byteArrayOf(9)))
        assertEquals(WatchMusic.Button.NEXT, ctrl.button)
        assertEquals(9, ctrl.volume)

        val uploadReq = WatchMusic.parseUploadInfoReq(
            HuaweiTLV().with(0x01, intToBigEndian16(3)).with(0x02, "song.mp3".toByteArray())
        )
        assertNotNull(uploadReq)
        assertEquals(3, uploadReq!!.index)
        assertEquals("song.mp3", uploadReq.fileName)
    }

    @Test
    fun stressIndicesAndReadingsParse() {
        val indexTlv = HuaweiTLV().with(
            0x81,
            HuaweiTLV()
                .with(0x02, byteArrayOf(2))
                .with(0x83, HuaweiTLV().with(0x05, byteArrayOf(0)).serialize())
                .with(0x83, HuaweiTLV().with(0x05, byteArrayOf(1)).serialize())
                .serialize()
        )
        val (count, indices) = WatchStress.parseFrameIndices(indexTlv)
        assertEquals(2, count)
        assertEquals(listOf(0, 1), indices)

        val detailTlv = HuaweiTLV().with(
            0x81,
            HuaweiTLV().with(
                0x82,
                HuaweiTLV()
                    .with(0x04, byteArrayOf(42))
                    .with(0x05, longToBigEndian64(1_700_000_000L))
                    .with(0x06, byteArrayOf(1))
                    .serialize()
            ).serialize()
        )
        val readings = WatchStress.parseFrameDetail(detailTlv)
        assertEquals(1, readings.size)
        assertEquals(42, readings[0].score)
        assertEquals(1_700_000_000L, readings[0].timestampSec)
    }

    @Test
    fun workoutsParseAndStatusFallback() {
        val listTlv = HuaweiTLV().with(
            0x81,
            HuaweiTLV()
                .with(0x82, HuaweiTLV().with(0x06, intToBigEndian16(77)).serialize())
                .serialize()
        )
        assertEquals(listOf(77), WatchWorkouts.parseWorkoutRecordIds(listTlv))

        val statTlv = HuaweiTLV().with(
            0x81,
            HuaweiTLV()
                .with(0x02, intToBigEndian16(77))
                .with(0x04, intToBigEndian32(1_700_000_000))
                .with(0x05, intToBigEndian32(1_700_001_800))
                .with(0x06, intToBigEndian32(320))
                .with(0x07, intToBigEndian32(5100))
                .with(0x08, intToBigEndian32(6100))
                .with(0x09, intToBigEndian32(1800))
                .with(0x0C, byteArrayOf(110.toByte(), 162.toByte()))
                .with(0x14, intToBigEndian16(258))
                .serialize()
        )
        val parsed = WatchWorkouts.parseWorkoutStatistic(statTlv, 77)
        assertNotNull(parsed)
        assertEquals(77, parsed!!.recordId)
        assertEquals("Laufen (Outdoor)", parsed.typeNameDe)
        assertEquals(1800, parsed.durationSec)
        assertEquals(5100, parsed.distanceMeters)
        assertEquals(320, parsed.caloriesKcal)
        assertEquals(110, parsed.hrMin)
        assertEquals(162, parsed.hrMax)

        val fallback = WatchWorkouts.fromStatusSegments(
            listOf(
                WatchHealth.StatusSegment(type = WatchHealth.STATUS_CYCLE, startTimeSec = 1_700_000_000L, endTimeSec = 1_700_000_900L, durationSec = 900),
                WatchHealth.StatusSegment(type = WatchHealth.STATUS_WALK, startTimeSec = 1_700_002_000L, endTimeSec = 1_700_002_120L, durationSec = 120)
            )
        )
        assertEquals(1, fallback.size)
        assertEquals("Radfahren", fallback[0].typeNameDe)
    }

    @Test
    fun truSleepAnalyzerBinAndEstimate() {
        val est = TruSleepAnalyzer.analyze(deepMin = 100, lightMin = 300, awakeMin = 15, minSpo2Pct = 95)
        assertTrue(est.isRemEstimated)
        assertTrue(est.remMinutes > 0)
        assertTrue(est.sleepScore in 1..100)
        assertTrue(est.breathingScore in 40..100)

        val bin = ByteArray(40) { i ->
            when {
                i < 10 -> 2 // deep
                i < 30 -> 1 // light
                else -> 3   // REM (25%)
            }.toByte()
        }
        val decoded = TruSleepAnalyzer.analyze(deepMin = 100, lightMin = 300, awakeMin = 10, minSpo2Pct = 96, stateBin = bin)
        assertFalse(decoded.isRemEstimated)
        assertEquals(100, decoded.remMinutes)
    }

    @Test
    fun watchFaceServiceListAndNamesParse() {
        val (name, ver) = WatchFaceService.splitFileName("Donen_1.0.2.hwt")
        assertEquals("Donen", name)
        assertEquals("1.0.2", ver)

        val listTlv = HuaweiTLV().with(
            0x81,
            HuaweiTLV().with(
                0x82,
                HuaweiTLV()
                    .with(0x03, "Donen".toByteArray())
                    .with(0x04, "1.0.0".toByteArray())
                    .with(0x05, byteArrayOf(0x03))
                    .serialize()
            ).serialize()
        )
        val faces = WatchFaceService.parseList(listTlv)
        assertEquals(1, faces.size)
        assertEquals("Donen_1.0.0", faces[0].fileName)
        assertTrue(faces[0].isCurrent)
        assertTrue(faces[0].isFactory)

        val namesTlv = HuaweiTLV().with(
            0x82,
            HuaweiTLV().with(
                0x83,
                HuaweiTLV()
                    .with(0x04, "Donen".toByteArray())
                    .with(0x05, "Donen Watchface".toByteArray())
                    .serialize()
            ).serialize()
        )
        val names = WatchFaceService.parseNames(namesTlv)
        assertEquals("Donen Watchface", names["Donen"])

        val delOp = WatchFaceService.operation("Donen_1.0.0", WatchFaceService.OP_DELETE)
        assertEquals("Donen", delOp.value(0x01)?.toString(Charsets.UTF_8))
        assertEquals("1.0.0", delOp.value(0x02)?.toString(Charsets.UTF_8))
        assertEquals(WatchFaceService.OP_DELETE, delOp.intValue(0x03))
    }

    @Test
    fun gt2ProDirect0x81SampleFrameAndSleepMapping() {
        // Real GT 2 Pro 0x07/0x0B payload: 0x81 { 0x02(idx=210), 0x03(startSec), 0x84(HR=63bpm), 0x84(steps=6,dist=6) }
        val raw = "8121020200D203046B12656884090501030604C0023F40840A05010406050A00060006"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val tlv = HuaweiTLV.parse(raw)
        val pts = WatchHealth.parseSampleFrame(tlv)
        assertTrue(pts.any { it.type == WatchHealth.SAMPLE_HEART_RATE && it.value == 63 })
        assertTrue(pts.any { it.type == WatchHealth.SAMPLE_STEPS && it.value == 6 })
        assertTrue(pts.any { it.type == WatchHealth.SAMPLE_DISTANCE && it.value == 6 })

        // Verify 0x07/0x03 motionType 7 maps to shallow sleep, 6 maps to deep sleep
        assertEquals(6, WatchHealth.MOTION_DEEP_SLEEP)
        assertEquals(7, WatchHealth.MOTION_SHALLOW_SLEEP)
    }

    @Test
    fun truSleepStateBinDecodes9HoursSession() {
        // Real GT 2 Pro sleep_state.bin 5 blocks for 2026-12-03 21:32 -> 2026-12-04 06:47 (540m = 9h 00m)
        val hex = "C0D1116B78DD116B0000041E010100AE" +
            "B4DD116BE8E5116B0000041401010074" +
            "24E6116B5005126B0000051400010084" +
            "E407126B7C33126B00000414010100BC" +
            "F433126BD453126B0000051400010050"
        val bytes = hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        val sessions = TruSleepAnalyzer.parseStateBinSessions(bytes, zoneOffsetSeconds = 3600)
        assertEquals(1, sessions.size)
        val s = sessions.single()
        assertEquals("2026-12-04", s.wakeDateIso)
        assertEquals(540, s.totalSleepMinutes)
        assertEquals(15, s.awakeMinutes)
        assertEquals(540, s.deepMinutes + s.lightMinutes + s.remMinutes)
    }

    @Test
    fun periodRriBinParsesVersion3StressRecords() {
        val buf = ByteArray(48 + 66)
        // Header payload length = one 66-byte v3 record (big-endian).
        buf[7] = 66
        // Version = 3 at bytes 10..11 (big-endian)
        buf[10] = 0x00
        buf[11] = 0x03
        // Record 0 at offset 48: startSec=0x6B120000, endSec=0x6B120258, score=42, measureType=1
        val start = 0x6B120000
        val end = 0x6B120258
        buf[48] = ((start ushr 24) and 0xFF).toByte()
        buf[49] = ((start ushr 16) and 0xFF).toByte()
        buf[50] = ((start ushr 8) and 0xFF).toByte()
        buf[51] = (start and 0xFF).toByte()
        buf[52] = ((end ushr 24) and 0xFF).toByte()
        buf[53] = ((end ushr 16) and 0xFF).toByte()
        buf[54] = ((end ushr 8) and 0xFF).toByte()
        buf[55] = (end and 0xFF).toByte()
        buf[48 + 12] = 42
        buf[48 + 15] = 1

        val readings = WatchStress.parsePeriodRriBin(buf)
        assertEquals(1, readings.size)
        assertEquals(end.toLong(), readings[0].timestampSec)
        assertEquals(42, readings[0].score)
        assertEquals(1, readings[0].testType)
    }
}
