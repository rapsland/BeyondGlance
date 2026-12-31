package de.rapsland.huaweiwatch.protocol

import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.cert.CertificateFactory
import java.security.interfaces.ECPublicKey
import java.util.zip.ZipInputStream

data class ParsedWatchBin(
    val fileName: String,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val isSigned: Boolean,
    val deviceIds: List<String>,
    val fingerprint: String?,
    val bytes: ByteArray
)

object WatchBinParser {
    const val PHONE_PACKAGE = "de.rapsland.huaweiwatch"
    const val PHONE_FINGERPRINT = "CA612C488CBB19EE1601EAFFFE084ED6AC674AF264A861D9101CF1A3A191693E"
    const val DEFAULT_WATCH_PACKAGE = "de.rapsland.beyondglance"
    const val LIBRE_WATCH_PACKAGE = "de.rapsland.beyondglance.libre"
    const val MARSTEK_WATCH_PACKAGE = "de.rapsland.beyondglance.marstek"
    const val SLEEP_WATCH_PACKAGE = "de.rapsland.beyondglance.sleep"
    const val MARKET_WATCH_PACKAGE = "de.rapsland.beyondglance.market"

    private val SIGNATURE_MAGIC = "hw signed app   ".toByteArray(Charsets.US_ASCII)
    private val PROFILE_REGEX = Regex("""\{"version-name".*?"issuer":"[^"]*"\}""", setOf(RegexOption.DOT_MATCHES_ALL))

    fun parseBin(bytes: ByteArray, fileName: String): ParsedWatchBin? {
        if (bytes.size < 6 || (bytes[0].toInt() and 0xFF) != 0xBE) return null
        var offset = 1
        val pkgLen = readInt32BE(bytes, offset) ?: return null
        offset += 4
        if (pkgLen <= 0 || offset + pkgLen > bytes.size) return null
        val packageName = bytes.copyOfRange(offset, offset + pkgLen).toString(Charsets.UTF_8)
        offset += pkgLen

        val signLen = signatureLength(bytes)
        var versionName = ""
        var appName = fileName.removeSuffix(".bin")

        while (bytes.size - offset > signLen) {
            val fLen = readInt32BE(bytes, offset) ?: break
            offset += 4
            if (fLen <= 0 || offset + fLen > bytes.size) break
            val entryName = bytes.copyOfRange(offset, offset + fLen).toString(Charsets.UTF_8)
            offset += fLen

            val pLen = readInt32BE(bytes, offset) ?: break
            offset += 4
            if (pLen < 0 || offset + pLen > bytes.size) break
            val entryPath = bytes.copyOfRange(offset, offset + pLen).toString(Charsets.UTF_8)
            offset += pLen

            val cLen = readInt64BE(bytes, offset) ?: break
            offset += 8
            if (cLen < 0 || offset + cLen > bytes.size) break

            if (entryName == "config.json" && entryPath.isEmpty()) {
                runCatching {
                    val cfg = JSONObject(bytes.copyOfRange(offset, offset + cLen.toInt()).toString(Charsets.UTF_8))
                    val appObj = cfg.optJSONObject("app")
                    versionName = appObj?.optJSONObject("version")?.optString("name").orEmpty()
                    val abilities = cfg.optJSONObject("module")?.optJSONArray("abilities")
                    val lbl = abilities?.optJSONObject(0)?.optString("label").orEmpty()
                    if (lbl.isNotBlank() && !lbl.startsWith("$")) {
                        appName = lbl
                    }
                }
            }
            offset += cLen.toInt()
        }

        val profileJson = extractProfileJson(bytes)
        val bundleInfo = profileJson?.optJSONObject("bundle-info")
        val pem = bundleInfo?.optString("development-certificate")?.takeIf { it.isNotBlank() }
            ?: bundleInfo?.optString("distribution-certificate").orEmpty()
        val devKeyBase64 = if (pem.isNotBlank()) extractUncompressedEcPointBase64(pem) else null
        val fingerprint = devKeyBase64?.let { "${packageName}_$it" }

        val deviceIdsArray = profileJson?.optJSONObject("debug-info")?.optJSONArray("device-ids")
        val deviceIds = buildList {
            if (deviceIdsArray != null) {
                for (i in 0 until deviceIdsArray.length()) {
                    deviceIdsArray.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                }
            }
        }

        return ParsedWatchBin(
            fileName = fileName,
            appName = appName,
            packageName = packageName,
            versionName = versionName,
            isSigned = signLen > 0,
            deviceIds = deviceIds,
            fingerprint = fingerprint,
            bytes = bytes
        )
    }

    /** Extract `watchface.bin` from a `.hwt` archive, or return raw bytes if already `.bin`. */
    fun extractWatchfaceBin(archiveBytes: ByteArray): ByteArray? {
        if (archiveBytes.size >= 4 && archiveBytes[0] == 0x50.toByte() && archiveBytes[1] == 0x4B.toByte()) {
            ZipInputStream(ByteArrayInputStream(archiveBytes)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.substringAfterLast('/')
                    if (!entry.isDirectory && name.equals("watchface.bin", ignoreCase = true)) {
                        return zis.readBytes()
                    }
                }
            }
            return null
        }
        return archiveBytes
    }

    /**
     * Computes OpenHarmony `appverify GetAppid` public key:
     * base64(0x04 || X(32 bytes) || Y(32 bytes)) — raw 65-byte ANSI X9.62 uncompressed EC point.
     */
    fun extractUncompressedEcPointBase64(pemCert: String): String? {
        val clean = pemCert.lineSequence()
            .filter { !it.startsWith("-----") && it.isNotBlank() }
            .joinToString("")
        val der = runCatching { Base64.decode(clean, Base64.DEFAULT) }.getOrNull() ?: return null
        return runCatching {
            val cf = CertificateFactory.getInstance("X.509")
            val cert = cf.generateCertificate(ByteArrayInputStream(der))
            val ecKey = cert.publicKey as? ECPublicKey ?: return null
            val point65 = encodeUncompressedPoint65(ecKey.w.affineX, ecKey.w.affineY)
            Base64.encodeToString(point65, Base64.NO_WRAP)
        }.getOrNull()
    }

    fun encodeUncompressedPoint65(x: BigInteger, y: BigInteger): ByteArray {
        val out = ByteArray(65)
        out[0] = 0x04
        copyUnsignedFixed32(x, out, 1)
        copyUnsignedFixed32(y, out, 33)
        return out
    }

    private fun copyUnsignedFixed32(value: BigInteger, dest: ByteArray, destOffset: Int) {
        val raw = value.toByteArray()
        val srcStart = if (raw.size > 32 && raw[0].toInt() == 0) 1 else 0
        val len = minOf(32, raw.size - srcStart)
        val pad = 32 - len
        raw.copyInto(dest, destOffset + pad, srcStart, srcStart + len)
    }

    private fun signatureLength(bytes: ByteArray): Int {
        if (bytes.size <= 32) return 0
        val magic = bytes.copyOfRange(bytes.size - 32, bytes.size - 16)
        if (!magic.contentEquals(SIGNATURE_MAGIC)) return 0
        return readInt32BE(bytes, bytes.size - 12) ?: 0
    }

    private fun extractProfileJson(bytes: ByteArray): JSONObject? {
        val tailStart = (bytes.size - 65536).coerceAtLeast(0)
        val tail = bytes.copyOfRange(tailStart, bytes.size).toString(Charsets.ISO_8859_1)
        val match = PROFILE_REGEX.find(tail) ?: return null
        return runCatching { JSONObject(match.value) }.getOrNull()
    }

    private fun readInt32BE(bytes: ByteArray, offset: Int): Int? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return ByteBuffer.wrap(bytes, offset, 4).order(ByteOrder.BIG_ENDIAN).int
    }

    private fun readInt64BE(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 8 > bytes.size) return null
        return ByteBuffer.wrap(bytes, offset, 8).order(ByteOrder.BIG_ENDIAN).long
    }
}
