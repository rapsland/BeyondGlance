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
import de.rapsland.huaweiwatch.protocol.SecurityNegotiation
import de.rapsland.huaweiwatch.protocol.VarInt
import de.rapsland.huaweiwatch.protocol.WatchBinParser
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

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
}
