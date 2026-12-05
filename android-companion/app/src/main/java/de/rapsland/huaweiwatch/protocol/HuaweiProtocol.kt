package de.rapsland.huaweiwatch.protocol

import java.util.UUID

object HuaweiUUID {
    val SERVICE: UUID = UUID.fromString("0000fe86-0000-1000-8000-00805f9b34fb")
    val WRITE: UUID = UUID.fromString("0000fe01-0000-1000-8000-00805f9b34fb")
    val NOTIFY: UUID = UUID.fromString("0000fe02-0000-1000-8000-00805f9b34fb")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
}

enum class LogKind { INFO, SENT, RECEIVED, SUCCESS, ERROR }

class HuaweiProtocolException(message: String) : Exception(message)

fun ByteArray.toHexCompact(): String = joinToString("") { "%02X".format(it.toInt() and 0xFF) }

fun ByteArray.toHexSpaced(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

fun String.hexToBytesOrNull(): ByteArray? {
    val clean = trim()
    if (clean.length % 2 != 0) return null
    val out = ByteArray(clean.length / 2)
    for (i in out.indices) {
        val hi = Character.digit(clean[i * 2], 16)
        val lo = Character.digit(clean[i * 2 + 1], 16)
        if (hi < 0 || lo < 0) return null
        out[i] = ((hi shl 4) or lo).toByte()
    }
    return out
}

fun intToBigEndian16(value: Int): ByteArray = byteArrayOf(
    ((value ushr 8) and 0xFF).toByte(),
    (value and 0xFF).toByte()
)

fun intToBigEndian32(value: Int): ByteArray = byteArrayOf(
    ((value ushr 24) and 0xFF).toByte(),
    ((value ushr 16) and 0xFF).toByte(),
    ((value ushr 8) and 0xFF).toByte(),
    (value and 0xFF).toByte()
)

fun longToBigEndian64(value: Long): ByteArray = ByteArray(8) { idx ->
    ((value ushr (56 - idx * 8)) and 0xFF).toByte()
}

/** CRC-16/XMODEM (polynomial 0x1021, initial value 0x0000). */
object CRC16 {
    fun compute(data: ByteArray, offset: Int = 0, length: Int = data.size): Int {
        var crc = 0
        for (i in offset until (offset + length)) {
            val b = data[i].toInt() and 0xFF
            crc = ((crc ushr 8) or (crc shl 8)) and 0xFFFF
            crc = crc xor b
            crc = crc xor ((crc and 0xFF) ushr 4)
            crc = crc xor ((crc shl 12) and 0xFFFF)
            crc = crc xor (((crc and 0xFF) shl 5) and 0xFFFF)
        }
        return crc and 0xFFFF
    }
}

/** Big-endian variable-length integer (7 bits per byte). */
object VarInt {
    fun encode(value: Int): ByteArray {
        require(value >= 0) { "VarInt value must be non-negative: $value" }
        var size = 0
        var v = value
        do {
            size++
            v = v ushr 7
        } while (v != 0)

        val out = ByteArray(size)
        v = value
        out[size - 1] = (v and 0x7F).toByte()
        for (i in size - 2 downTo 0) {
            v = v ushr 7
            out[i] = ((v and 0x7F) or 0x80).toByte()
        }
        return out
    }

    fun decode(bytes: ByteArray, offset: Int): Pair<Int, Int>? {
        var result = 0
        var i = offset
        while (i < bytes.size) {
            val b = bytes[i].toInt() and 0xFF
            result += (b and 0x7F)
            if ((b and 0x80) == 0) {
                return result to (i - offset + 1)
            }
            result = result shl 7
            i++
        }
        return null
    }
}

data class TLVItem(val tag: Int, val value: ByteArray) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is TLVItem) return false
        return tag == other.tag && value.contentEquals(other.value)
    }

    override fun hashCode(): Int = 31 * tag + value.contentHashCode()
}

class HuaweiTLV(initial: List<TLVItem> = emptyList()) {
    val items: List<TLVItem> = initial.toList()

    fun with(tag: Int, value: ByteArray = ByteArray(0)): HuaweiTLV {
        return HuaweiTLV(items + TLVItem(tag and 0xFF, value))
    }

    fun serialize(): ByteArray {
        var total = 0
        val encodedSizes = ArrayList<ByteArray>(items.size)
        for (item in items) {
            val sz = VarInt.encode(item.value.size)
            encodedSizes.add(sz)
            total += 1 + sz.size + item.value.size
        }
        val out = ByteArray(total)
        var pos = 0
        for (i in items.indices) {
            val item = items[i]
            val sz = encodedSizes[i]
            out[pos++] = item.tag.toByte()
            sz.copyInto(out, pos)
            pos += sz.size
            item.value.copyInto(out, pos)
            pos += item.value.size
        }
        return out
    }

    fun value(tag: Int): ByteArray? = items.firstOrNull { it.tag == (tag and 0xFF) }?.value

    fun intValue(tag: Int): Int? {
        val v = value(tag) ?: return null
        if (v.isEmpty() || v.size > 4) return null
        var acc = 0
        for (b in v) {
            acc = (acc shl 8) or (b.toInt() and 0xFF)
        }
        return acc
    }

    fun longValue(tag: Int): Long? {
        val v = value(tag) ?: return null
        if (v.isEmpty() || v.size > 8) return null
        var acc = 0L
        for (b in v) {
            acc = (acc shl 8) or (b.toLong() and 0xFFL)
        }
        return acc
    }

    fun describe(): String = items.joinToString(" ") { item ->
        val hex = if (item.value.isEmpty()) "∅" else item.value.toHexCompact()
        "%02X=%s".format(item.tag, hex)
    }

    companion object {
        fun parse(bytes: ByteArray): HuaweiTLV {
            val list = ArrayList<TLVItem>()
            var i = 0
            while (i < bytes.size) {
                val tag = bytes[i].toInt() and 0xFF
                i++
                // Encrypted payloads may terminate with one padding 0x00 byte
                if (i == bytes.size && tag == 0) break
                val decoded = VarInt.decode(bytes, i) ?: throw HuaweiProtocolException("Malformed TLV VarInt")
                val size = decoded.first
                i += decoded.second
                if (size < 0 || size > bytes.size - i) {
                    throw HuaweiProtocolException("Malformed TLV length $size at $i")
                }
                list.add(TLVItem(tag, bytes.copyOfRange(i, i + size)))
                i += size
            }
            return HuaweiTLV(list)
        }
    }
}

class HuaweiPacket(
    val serviceId: Int,
    val commandId: Int,
    val body: ByteArray
) {
    private val envelopeTlv: HuaweiTLV? =
        if (body.size >= 6 && body[0] == 0x7C.toByte() && body[1] == 0x01.toByte() && body[2] == 0x01.toByte()) {
            runCatching { HuaweiTLV.parse(body) }.getOrNull()
        } else {
            null
        }

    val tlv: HuaweiTLV? = if (isNonTlvCommand(serviceId, commandId)) {
        envelopeTlv
    } else {
        envelopeTlv ?: runCatching { HuaweiTLV.parse(body) }.getOrNull()
    }

    val isEncrypted: Boolean
        get() = tlv?.value(0x7C)?.firstOrNull()?.toInt() == 1

    val resultCode: Int?
        get() = tlv?.intValue(0x7F)

    companion object {
        const val MAGIC: Int = 0x5A
        const val RESULT_SUCCESS: Int = 0x186A0 // 100000

        private fun isNonTlvCommand(serviceId: Int, commandId: Int): Boolean {
            return (serviceId == 0x0A && commandId == 0x05) ||
                (serviceId == 0x28 && commandId == 0x06) ||
                (serviceId == 0x2C && commandId == 0x05) ||
                (serviceId == 0x1C && commandId == 0x05)
        }

        fun serialize(serviceId: Int, commandId: Int, body: ByteArray): ByteArray {
            val length = 2 + body.size + 1
            val raw = ByteArray(6 + body.size + 2)
            raw[0] = MAGIC.toByte()
            raw[1] = ((length ushr 8) and 0xFF).toByte()
            raw[2] = (length and 0xFF).toByte()
            raw[3] = 0x00
            raw[4] = (serviceId and 0xFF).toByte()
            raw[5] = (commandId and 0xFF).toByte()
            body.copyInto(raw, 6)
            val crc = CRC16.compute(raw, 0, 6 + body.size)
            raw[6 + body.size] = ((crc ushr 8) and 0xFF).toByte()
            raw[7 + body.size] = (crc and 0xFF).toByte()
            return raw
        }

        fun serializeSliced(serviceId: Int, commandId: Int, body: ByteArray, sliceSize: Int): List<ByteArray> {
            val headerLength = 5
            val footerLength = 2
            val effectiveSlice = sliceSize.coerceAtLeast(32)
            val maxBodySize = (effectiveSlice - headerLength - footerLength).coerceAtLeast(8)
            val packetCount = (body.size + 2 + maxBodySize - 1) / maxBodySize
            if (packetCount <= 1) {
                return listOf(serialize(serviceId, commandId, body))
            }

            val frames = ArrayList<ByteArray>(packetCount)
            var offset = 0
            var sliceFlag = 0x01
            var seqFlag = 0x00
            for (i in 0 until packetCount) {
                val packetSize = minOf(effectiveSlice, body.size - offset + headerLength + footerLength)
                var contentSize = packetSize - headerLength - footerLength
                if (i == packetCount - 1) {
                    sliceFlag = 0x03
                }

                val payloadLen = packetSize - headerLength
                val frameNoCrc = ArrayList<Byte>(packetSize - footerLength)
                frameNoCrc.add(MAGIC.toByte())
                frameNoCrc.add(((payloadLen ushr 8) and 0xFF).toByte())
                frameNoCrc.add((payloadLen and 0xFF).toByte())
                frameNoCrc.add(sliceFlag.toByte())
                frameNoCrc.add((seqFlag and 0xFF).toByte())
                seqFlag = (seqFlag + 1) and 0xFF

                if (sliceFlag == 0x01) {
                    frameNoCrc.add((serviceId and 0xFF).toByte())
                    frameNoCrc.add((commandId and 0xFF).toByte())
                    sliceFlag = 0x02
                    contentSize -= 2
                }
                for (k in 0 until contentSize) {
                    frameNoCrc.add(body[offset + k])
                }
                offset += contentSize

                val prefixBytes = frameNoCrc.toByteArray()
                val crc = CRC16.compute(prefixBytes)
                val full = ByteArray(prefixBytes.size + 2)
                prefixBytes.copyInto(full, 0)
                full[prefixBytes.size] = ((crc ushr 8) and 0xFF).toByte()
                full[prefixBytes.size + 1] = (crc and 0xFF).toByte()
                frames.add(full)
            }
            return frames
        }
    }
}

sealed class ParseResult {
    data class Ok(val packet: HuaweiPacket) : ParseResult()
    data class Err(val message: String) : ParseResult()
}

class HuaweiPacketParser {
    private val pending = ArrayList<Byte>()
    private val slices = ArrayList<Byte>()

    fun reset() {
        pending.clear()
        slices.clear()
    }

    fun feed(data: ByteArray): List<ParseResult> {
        for (b in data) pending.add(b)
        val results = ArrayList<ParseResult>()

        while (pending.isNotEmpty()) {
            val magic = pending[0].toInt() and 0xFF
            if (magic != HuaweiPacket.MAGIC) {
                results.add(ParseResult.Err("Bad magic byte: 0x%02X".format(magic)))
                reset()
                break
            }
            if (pending.size < 3) break

            val expected = ((pending[1].toInt() and 0xFF) shl 8) or (pending[2].toInt() and 0xFF)
            if (expected < 1 || expected > 0x7FFF) {
                results.add(ParseResult.Err("Bad packet length: $expected"))
                reset()
                break
            }
            val frameLength = 3 + expected + 2
            if (pending.size < frameLength) break

            val frame = ByteArray(frameLength) { pending[it] }
            repeat(frameLength) { pending.removeAt(0) }

            val sliceFlag = frame[3].toInt() and 0xFF
            val isSliced = sliceFlag in 1..3
            val headerExtra = if (isSliced) 2 else 1
            if (expected < headerExtra) {
                results.add(ParseResult.Err("Header length error: $expected"))
                continue
            }

            val expectedCrc = ((frame[3 + expected].toInt() and 0xFF) shl 8) or (frame[4 + expected].toInt() and 0xFF)
            val actualCrc = CRC16.compute(frame, 0, 3 + expected)
            if (expectedCrc != actualCrc) {
                results.add(ParseResult.Err("Bad CRC: expected 0x%04X, computed 0x%04X".format(expectedCrc, actualCrc)))
                slices.clear()
                continue
            }

            var payload = frame.copyOfRange(3 + headerExtra, 3 + expected)
            if (isSliced) {
                for (b in payload) slices.add(b)
                if (sliceFlag != 3) continue
                payload = slices.toByteArray()
                slices.clear()
            }

            if (payload.size < 2) {
                results.add(ParseResult.Err("Payload too short: ${payload.size}"))
                continue
            }

            results.add(
                ParseResult.Ok(
                    HuaweiPacket(
                        serviceId = payload[0].toInt() and 0xFF,
                        commandId = payload[1].toInt() and 0xFF,
                        body = payload.copyOfRange(2, payload.size)
                    )
                )
            )
        }
        return results
    }
}

object LinkParams {
    const val SERVICE_ID = 0x01
    const val COMMAND_ID = 0x01

    fun request(): HuaweiTLV = HuaweiTLV().with(0x01).with(0x02).with(0x03).with(0x04)
}
