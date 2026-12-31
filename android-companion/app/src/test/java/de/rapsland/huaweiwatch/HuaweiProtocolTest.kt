package de.rapsland.huaweiwatch

import de.rapsland.huaweiwatch.protocol.CRC16
import de.rapsland.huaweiwatch.protocol.HiChainLite
import de.rapsland.huaweiwatch.protocol.HuaweiCrypto
import de.rapsland.huaweiwatch.protocol.HuaweiPacket
import de.rapsland.huaweiwatch.protocol.HuaweiPacketParser
import de.rapsland.huaweiwatch.protocol.HuaweiTLV
import de.rapsland.huaweiwatch.protocol.LinkInfo
import de.rapsland.huaweiwatch.protocol.P2P
import de.rapsland.huaweiwatch.protocol.ParseResult
import de.rapsland.huaweiwatch.protocol.PhoneInfo
import de.rapsland.huaweiwatch.protocol.SecurityNegotiation
import de.rapsland.huaweiwatch.protocol.VarInt
import de.rapsland.huaweiwatch.protocol.WatchBinParser
import de.rapsland.huaweiwatch.protocol.WatchCommonFileTransfer
import de.rapsland.huaweiwatch.protocol.WatchHealth
import de.rapsland.huaweiwatch.protocol.WatchNotification
import de.rapsland.huaweiwatch.protocol.WatchTimeSync
import de.rapsland.huaweiwatch.protocol.WatchWeather
import de.rapsland.huaweiwatch.protocol.intToBigEndian16
import de.rapsland.huaweiwatch.protocol.intToBigEndian32
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.util.TimeZone

class HuaweiProtocolTest {

    @Test
    fun crc16XmodemMatchesStandardVector() {
        val vector = "123456789".toByteArray(Charsets.US_ASCII)
        assertEquals(0x31C3, CRC16.compute(vector))
    }

    @Test
    fun varIntRoundtrip() {
        for (value in listOf(0, 1, 127, 128, 300, 16383, 16384, 65535)) {
            val encoded = VarInt.encode(value)
            val decoded = VarInt.decode(encoded, 0)!!
            assertEquals(value, decoded.first)
            assertEquals(encoded.size, decoded.second)
        }
    }

    @Test
    fun tlvSerializeAndParseRoundtrip() {
        val original = HuaweiTLV()
            .with(0x01, byteArrayOf(0x2A))
            .with(0x03, "de.rapsland.beyondglance".toByteArray(Charsets.UTF_8))
            .with(0x09)
        val parsed = HuaweiTLV.parse(original.serialize())
        assertEquals(3, parsed.items.size)
        assertEquals(0x2A, parsed.intValue(0x01))
        assertEquals("de.rapsland.beyondglance", parsed.value(0x03)?.toString(Charsets.UTF_8))
        assertEquals(0, parsed.value(0x09)?.size)
    }

    @Test
    fun slicedPacketReassemblyRoundtrip() {
        val body = ByteArray(420) { (it and 0xFF).toByte() }
        val frames = HuaweiPacket.serializeSliced(P2P.SERVICE_ID, P2P.COMMAND_ID, body, sliceSize = 90)
        assertTrue(frames.size > 1)

        val parser = HuaweiPacketParser()
        val packets = frames.flatMap { parser.feed(it) }
        assertEquals(1, packets.size)
        val ok = packets.single() as ParseResult.Ok
        assertEquals(P2P.SERVICE_ID, ok.packet.serviceId)
        assertEquals(P2P.COMMAND_ID, ok.packet.commandId)
        assertArrayEquals(body, ok.packet.body)
    }

    @Test
    fun hiChainLiteSupportsGt2ProAndAuthenticates() {
        val link = LinkInfo(
            protocolVersion = 2,
            sliceSize = 244,
            mtu = 247,
            authVersion = 1,
            deviceSupportType = 2,
            authAlgo = 1,
            encryptMethod = 0,
            serverNonce = ByteArray(16) { (it + 1).toByte() }
        )
        assertTrue(HiChainLite.supports(link, authType = 1))
        assertFalse(link.usesGcm)

        val pin = "123456".toByteArray(Charsets.UTF_8)
        val clientNonce = ByteArray(16) { (0xA0 + it).toByte() }
        val auth = HiChainLite.authentication(pin, link.serverNonce, clientNonce, link.authAlgo)
        assertEquals(16, auth.wrappingKey.size)
        assertEquals(32, auth.expectedResponse.size)
        assertTrue(HiChainLite.validates(auth.expectedResponse, auth.expectedResponse.copyOf()))

        val secret = HuaweiCrypto.randomBytes(16)
        val identity = HiChainLite.identity("seed-gt2pro".toByteArray(Charsets.UTF_8))
        val (iv, nextCounter) = HiChainLite.nextIV(10L)
        assertEquals(11L, nextCounter)

        val bondTlv = HiChainLite.bond(identity.serial, secret, auth.wrappingKey, iv)
        val decryptedSecret = HuaweiCrypto.cbcDecrypt(bondTlv.value(0x06)!!, auth.wrappingKey, iv)
        assertArrayEquals(secret, decryptedSecret)
    }

    @Test
    fun uncompressedEcPointIs65BytesWithLeading04AndZeroPaddedCoords() {
        val x = BigInteger.ONE
        val y = BigInteger("FF", 16)
        val point = WatchBinParser.encodeUncompressedPoint65(x, y)
        assertEquals(65, point.size)
        assertEquals(0x04.toByte(), point[0])
        assertEquals(0x01.toByte(), point[32])
        assertEquals(0xFF.toByte(), point[64])
    }

    @Test
    fun p2pPacketPayloadFitsUnderWearEngineLimit() {
        val compactJson = """{"t":"d","bg":118,"tr":"↗","dt":"+4","age":"vor 2m","st":"Im Ziel","lvl":0,"rng":"70-180","bars":[102,106,108,104,109,111,110,113,115,118],"soc":78,"pv":640,"out":250,"grid":45,"sm":1,"house":295,"bat":390,"kwh":"2.9","tm":"17:25"}"""
        val bytes = compactJson.toByteArray(Charsets.UTF_8)
        assertTrue("Payload should stay comfortably under 1000B, was ${bytes.size}", bytes.size < 400)

        val tlv = P2P.request(
            kind = P2P.Kind.DATA,
            sequence = 7,
            source = WatchBinParser.PHONE_PACKAGE,
            destination = WatchBinParser.DEFAULT_WATCH_PACKAGE,
            sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
            destinationFingerprint = "${WatchBinParser.DEFAULT_WATCH_PACKAGE}_TESTFP",
            data = bytes
        )
        val parsed = P2P.parse(HuaweiTLV.parse(tlv.serialize()))!!
        assertEquals(P2P.Kind.DATA, parsed.kind)
        assertEquals(7, parsed.sequence)
        assertEquals(compactJson, parsed.data?.toString(Charsets.UTF_8))
    }

    @Test
    fun securityNegotiationAuthTypeHandlesHiChainAndLite() {
        val tlvHiChain = HuaweiTLV().with(0x01, byteArrayOf(0x01))
        assertTrue(SecurityNegotiation.isHiChain(SecurityNegotiation.authType(tlvHiChain)))

        val tlvLite = HuaweiTLV().with(0x02, byteArrayOf(0x01))
        assertEquals(1, SecurityNegotiation.authType(tlvLite))
    }

    @Test
    fun watchTimeSyncEncodesPositiveAndNegativeOffsets() {
        val nowMs = 1_764_696_000_600L // rounds +1s due to >= 500ms
        val plus1 = WatchTimeSync.buildTlv(nowMs, TimeZone.getTimeZone("GMT+01:00"))
        assertEquals(1_764_696_001, plus1.intValue(0x01))
        assertEquals(0x0100, plus1.intValue(0x02))

        val minus5 = WatchTimeSync.buildTlv(1_764_696_000_200L, TimeZone.getTimeZone("GMT-05:00"))
        assertEquals(1_764_696_000, minus5.intValue(0x01))
        assertEquals(((128 + 5) shl 8) or 0, minus5.intValue(0x02))
    }

    @Test
    fun watchNotificationResolvesWhatsAppSmsEmailAndDeleteTlv() {
        assertEquals(WatchNotification.TYPE_OTHER_APP, WatchNotification.resolveMsgType("com.whatsapp"))
        assertEquals(WatchNotification.TYPE_SMS, WatchNotification.resolveMsgType("com.google.android.apps.messaging"))
        assertEquals(WatchNotification.TYPE_EMAIL, WatchNotification.resolveMsgType("com.google.android.gm"))

        val tlv = WatchNotification.request(
            id = 42,
            title = "Max",
            sender = "WhatsApp",
            text = "Hallo!",
            appId = "com.whatsapp",
            vibrate = true,
            timestampSec = 1_764_696_100
        )
        assertEquals(42, tlv.intValue(0x01))
        assertEquals(WatchNotification.TYPE_OTHER_APP, tlv.intValue(0x02))
        assertEquals(1, tlv.intValue(0x03))
        assertEquals("com.whatsapp", tlv.value(0x11)?.toString(Charsets.UTF_8))
        assertArrayEquals(byteArrayOf(0x00, 0x0F), tlv.value(0x13))
        assertEquals(1_764_696_100, tlv.intValue(0x15))

        val container84 = HuaweiTLV.parse(tlv.value(0x84)!!)
        val container8C = HuaweiTLV.parse(container84.value(0x8C)!!)
        val elements = container8C.items.filter { it.tag == 0x8D }.map { HuaweiTLV.parse(it.value) }
        assertEquals(3, elements.size)
        assertEquals("Hallo!", elements[2].value(0x10)?.toString(Charsets.UTF_8))

        val del = WatchNotification.delete(id = 42, msgType = WatchNotification.TYPE_OTHER_APP)
        assertEquals(WatchNotification.TYPE_OTHER_APP, del.intValue(0x01))
        assertEquals(42, del.intValue(0x02))
    }

    @Test
    fun watchWeatherEncodesCurrentAndForecastIncludingNegativeTemp() {
        val cur = WatchWeather.buildCurrentWeatherTlv(
            WatchWeather.CurrentWeatherPayload(
                cityName = "Berlin",
                currentTempC = -4,
                highTempC = 2,
                lowTempC = -7,
                weatherIcon = WatchWeather.mapWmoToHuaweiIcon(71),
                windDirection = 3,
                windLevel = WatchWeather.windKmhToBeaufort(22.0),
                pm25 = 12,
                temperatureUnit = 0,
                observationTimeSec = 1_764_696_200
            ),
            WatchWeather.WeatherConstraint(pm25Support = true, timeSupport = true)
        )
        assertEquals("Berlin", cur.value(0x08)?.toString(Charsets.UTF_8))
        assertEquals(0, cur.intValue(0x0A))
        assertEquals(1_764_696_200, cur.intValue(0x0C))
        assertEquals(12, cur.intValue(0x04))
        assertEquals((-4).toByte(), cur.value(0x09)!![0])
        val inner81 = HuaweiTLV.parse(cur.value(0x81)!!)
        assertEquals(14, inner81.intValue(0x02))
        assertEquals(null, cur.value(0x82))
        assertEquals(null, cur.value(0x0F))
        val inner85 = HuaweiTLV.parse(cur.value(0x85)!!)
        assertEquals((-7).toByte(), inner85.value(0x06)!![0])
        assertEquals(2.toByte(), inner85.value(0x07)!![0])

        val gps = WatchWeather.buildCurrentGpsTlv(1_764_696_140, 51.67, 8.35)
        assertEquals(1_764_696_140, gps.intValue(0x01))
        val lat = java.nio.ByteBuffer.wrap(gps.value(0x02)!!).order(java.nio.ByteOrder.LITTLE_ENDIAN).double
        val lon = java.nio.ByteBuffer.wrap(gps.value(0x03)!!).order(java.nio.ByteOrder.LITTLE_ENDIAN).double
        assertEquals(51.67, lat, 1e-6)
        assertEquals(8.35, lon, 1e-6)

        val forecast = WatchWeather.buildForecastTlv(
            days = listOf(
                WatchWeather.DailyForecastItem(1_764_720_000, 0, 5, -2),
                WatchWeather.DailyForecastItem(1_764_806_400, 7, 7, 1)
            ),
            hours = listOf(
                WatchWeather.HourlyForecastItem(1_764_698_400, 2, 6)
            )
        )
        val container81 = HuaweiTLV.parse(forecast.value(0x81)!!)
        val hours = container81.items.filter { it.tag == 0x82 }.map { HuaweiTLV.parse(it.value) }
        assertEquals(1, hours.size)
        assertEquals(6.toByte(), hours[0].value(0x05)!![0])
        val container90 = HuaweiTLV.parse(forecast.value(0x90)!!)
        val days = container90.items.filter { it.tag == 0x91 }.map { HuaweiTLV.parse(it.value) }
        assertEquals(2, days.size)
        assertEquals(5.toByte(), days[0].value(0x14)!![0])
        assertEquals((-2).toByte(), days[0].value(0x15)!![0])
    }

    @Test
    fun watchHealthParsesTodayTotalsStepsSleepAndHeartRate() {
        val req = WatchHealth.todayTotalsRequest()
        assertArrayEquals(byteArrayOf(0x01, 0x00), req.serialize())

        val walkMotion = HuaweiTLV()
            .with(0x04, byteArrayOf(0x01))
            .with(0x05, intToBigEndian32(6_420))
            .with(0x06, intToBigEndian32(280_000))
            .with(0x07, intToBigEndian32(4_850))
            .serialize()
        val shallowSleep = HuaweiTLV()
            .with(0x04, byteArrayOf(WatchHealth.MOTION_SHALLOW_SLEEP.toByte()))
            .with(0x08, intToBigEndian16(290))
            .serialize()
        val deepSleep = HuaweiTLV()
            .with(0x04, byteArrayOf(WatchHealth.MOTION_DEEP_SLEEP.toByte()))
            .with(0x08, intToBigEndian16(130))
            .serialize()

        val hrBytes = intToBigEndian32(1_764_696_300) + byteArrayOf(72.toByte())
        val entry82 = HuaweiTLV()
            .with(0x02, intToBigEndian32(1_950))
            .with(0x09, hrBytes)
            .with(0x83, walkMotion)
            .with(0x83, shallowSleep)
            .with(0x83, deepSleep)
            .serialize()
        val root = HuaweiTLV().with(0x81, HuaweiTLV().with(0x82, entry82).serialize())

        val parsed = WatchHealth.parseTodayTotals(root, nowMs = 12345L)
        assertEquals(6_420, parsed.steps)
        assertEquals(1_950, parsed.caloriesKcal)
        assertEquals(4_850, parsed.distanceMeters)
        assertEquals(420, parsed.sleepMinutes)
        assertEquals(290, parsed.shallowSleepMinutes)
        assertEquals(130, parsed.deepSleepMinutes)
        assertEquals(72, parsed.heartRateBpm)
        assertEquals(1_764_696_300L, parsed.heartRateTimestampSec)
    }

    @Test
    fun watchHealthMultiDaySampleStatusAndAggregation() {
        val countTlv = HuaweiTLV().with(0x81, HuaweiTLV().with(0x02, byteArrayOf(0x03)).serialize())
        assertEquals(3, WatchHealth.parseFrameCount(countTlv))

        val idxReq = WatchHealth.frameIndexRequest(5)
        val innerIdx = HuaweiTLV.parse(idxReq.value(0x81)!!)
        assertArrayEquals(byteArrayOf(0x00, 0x05), innerIdx.value(0x02))

        // Packed sample point: bitmap 0b01001110 = bit1(steps=120), bit2(cal=50), bit3(dist=90), bit6(hr=68)
        val packedTag6 = byteArrayOf(
            0x4E.toByte(), // bitmap byte (bit7=0, bits 1,2,3,6 set)
            0x00, 0x78,    // steps = 120
            0x00, 0x32,    // cal = 50
            0x00, 0x5A,    // dist = 90
            0x44           // hr = 68 bpm
        )
        val pt = HuaweiTLV()
            .with(0x05, byteArrayOf(0x02)) // +2 min
            .with(0x06, packedTag6)
            .with(0x08, byteArrayOf(0x3C)) // 60s
            .serialize()
        val frameStart = 1_764_662_400 // 2025-12-02 08:00:00 UTC
        val frameNode = HuaweiTLV()
            .with(0x03, intToBigEndian32(frameStart))
            .with(0x84, HuaweiTLV().with(0x85, pt).serialize())
            .serialize()
        val sampleRoot = HuaweiTLV().with(0x81, HuaweiTLV().with(0x82, frameNode).serialize())
        val samples = WatchHealth.parseSampleFrame(sampleRoot)
        assertEquals(4, samples.size)
        assertEquals(120, samples.first { it.type == WatchHealth.SAMPLE_STEPS }.value)
        assertEquals(68, samples.first { it.type == WatchHealth.SAMPLE_HEART_RATE }.value)
        assertEquals(frameStart + 120L, samples.first().timestampSec)

        // Status frame: Deep sleep (6) 90 min + Light sleep (7) 180 min
        val sleepStart1 = 1_764_633_600 // 2025-12-02 00:00:00 UTC
        val sleepStart2 = sleepStart1 + 90 * 60
        val segDeep = HuaweiTLV()
            .with(0x04, byteArrayOf(WatchHealth.STATUS_DEEP_SLEEP.toByte()))
            .with(0x05, intToBigEndian32(sleepStart1) + intToBigEndian16(90))
            .serialize()
        val segLight = HuaweiTLV()
            .with(0x04, byteArrayOf(WatchHealth.STATUS_LIGHT_SLEEP.toByte()))
            .with(0x05, intToBigEndian32(sleepStart2) + intToBigEndian16(180))
            .serialize()
        val statusRoot = HuaweiTLV().with(
            0x81,
            HuaweiTLV()
                .with(0x82, segDeep)
                .with(0x82, segLight)
                .serialize()
        )
        val statuses = WatchHealth.parseStatusFrame(statusRoot)
        assertEquals(2, statuses.size)
        assertEquals(5400, statuses[0].durationSec)

        val days = WatchHealth.aggregateHistory(samples, statuses, zoneOffsetSeconds = 0)
        assertEquals(1, days.size)
        assertEquals("2025-12-02", days[0].dateIso)
        assertEquals(120, days[0].steps)
        assertEquals(68, days[0].avgHeartRateBpm)
        assertEquals(90, days[0].deepSleepMinutes)
        assertEquals(180, days[0].lightSleepMinutes)
        assertEquals(270, days[0].totalSleepMinutes)
    }

    @Test
    fun watchCommonFileTransferEncodesAndParsesChunks() {
        val req = WatchCommonFileTransfer.requestFileTlv(
            WatchCommonFileTransfer.FILE_SLEEP_STATE_BIN,
            WatchCommonFileTransfer.FILE_TYPE_SLEEP_STATE,
            1000,
            2000
        )
        assertEquals("sleep_state.bin", req.value(0x01)?.toString(Charsets.UTF_8))
        assertEquals(14, req.intValue(0x02))
        assertEquals(1000, req.intValue(0x05))
        assertEquals(2000, req.intValue(0x06))

        val chunkRaw = byteArrayOf(0x01, 0x00, 0x00, 0x01, 0x00, 0x02, 0xAA.toByte(), 0xBB.toByte())
        val chunk = WatchCommonFileTransfer.parseChunkDataPayload(chunkRaw)!!
        assertEquals(1, chunk.fileId)
        assertEquals(256, chunk.offset)
        assertEquals(2, chunk.psn)
        assertArrayEquals(byteArrayOf(0xAA.toByte(), 0xBB.toByte()), chunk.payload)
    }

    @Test
    fun phoneInfoAnswerMatchesHuaweiHealthAndroidTags() {
        val details = PhoneInfo.DeviceDetails(
            board = "duchamp",
            brand = "POCO",
            device = "duchamp",
            model = "2311DRK48G",
            hardware = "mt6897",
            product = "duchamp_eea",
            manufacturer = "Xiaomi",
            osRelease = "14",
            sdkInt = 34,
            appVersionName = "17.0.10.300",
            appVersionCode = 1_700_010_300,
            countryIso = "de",
            nowMs = 1_764_696_000_000L,
            timeZone = TimeZone.getTimeZone("GMT+01:00")
        )
        val tags = (0x01..0x16).toList()
        val answer = PhoneInfo.answer(tags, details)

        assertEquals("duchamp", answer.value(0x01)?.toString(Charsets.UTF_8))
        assertEquals("2311DRK48G", answer.value(0x04)?.toString(Charsets.UTF_8))
        assertEquals("14", answer.value(0x08)?.toString(Charsets.UTF_8))
        assertEquals(34, answer.intValue(0x09))
        assertEquals("17.0.10.300", answer.value(0x0A)?.toString(Charsets.UTF_8))
        assertEquals(1_764_696_000, answer.intValue(0x0B))
        assertEquals(0x0100, answer.intValue(0x0C))
        assertEquals(0x02, answer.intValue(0x0D))
        assertEquals(0x01, answer.intValue(0x0E))
        assertEquals(null, answer.value(0x0F))
        assertEquals(0x00, answer.intValue(0x10))
        assertEquals(1_700_010_300, answer.intValue(0x11))
        assertEquals("de", answer.value(0x12)?.toString(Charsets.UTF_8))
        assertEquals(0x00, answer.intValue(0x13))
        assertEquals(0, answer.value(0x14)?.size)
        assertEquals(0, answer.value(0x15)?.size)
        assertEquals(0x01, answer.intValue(0x16))
    }
}
