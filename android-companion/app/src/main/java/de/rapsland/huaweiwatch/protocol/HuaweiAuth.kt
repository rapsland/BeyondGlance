package de.rapsland.huaweiwatch.protocol

import android.os.Build
import org.json.JSONObject
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

enum class PairingMethod(val labelDe: String, val subtitleDe: String) {
    AUTOMATIC("Automatisch (Empfohlen)", "Verwendet automatisch die von der Uhr gemeldete Methode"),
    HICHAIN_LITE("HiChain Lite (GT 2 Pro)", "Auth-1 / CBC-Pairing für GT 2 Pro (2019–2020)"),
    HICHAIN("HiChain (Neuere Uhren)", "GT 2 / GT 3 / GT 4 / Watch Fit"),
    LEGACY("Legacy (Ohne HiChain)", "Erste Watch GT Generation (benötigt BT-MAC)");

    companion object {
        fun expected(supportType: Int): PairingMethod? = when (supportType) {
            0 -> LEGACY
            2 -> HICHAIN_LITE
            1, 3, 4 -> HICHAIN
            else -> null
        }
    }
}

enum class PairingStage(val labelDe: String) {
    NONE("Nicht verbunden"),
    CONNECTING("Verbinde GATT…"),
    NEGOTIATING("Verhandle Sicherheit…"),
    PIN_PROCESSED("Bitte an der Uhr bestätigen…"),
    HICHAIN("Authentifiziere…"),
    AUTHENTICATED("Verbunden & verschlüsselt")
}

data class LinkInfo(
    val protocolVersion: Int = 0,
    val sliceSize: Int = 0xF4,
    val mtu: Int = 0x14,
    val authVersion: Int = 0,
    val deviceSupportType: Int = 0,
    val authAlgo: Int = 0,
    val bondState: Int = 0,
    val encryptMethod: Int = 0,
    val serverNonce: ByteArray = ByteArray(0)
) {
    val usesGcm: Boolean get() = encryptMethod == 1 || deviceSupportType == 4

    companion object {
        fun fromTlv(tlv: HuaweiTLV): LinkInfo {
            val v05 = tlv.value(0x05)
            val authVer = if (v05 != null && v05.size >= 2) v05[1].toInt() and 0xFF else 0
            val nonce = if (v05 != null && v05.size >= 18) v05.copyOfRange(2, 18) else ByteArray(0)
            return LinkInfo(
                protocolVersion = tlv.intValue(0x01) ?: 0,
                sliceSize = tlv.intValue(0x02) ?: 0xF4,
                mtu = tlv.intValue(0x03) ?: 0x14,
                authVersion = authVer,
                deviceSupportType = tlv.intValue(0x07) ?: 0,
                authAlgo = tlv.intValue(0x08) ?: 0,
                bondState = tlv.intValue(0x09) ?: 0,
                encryptMethod = tlv.intValue(0x0C) ?: 0,
                serverNonce = nonce
            )
        }
    }
}

object SecurityNegotiation {
    const val COMMAND_ID = 0x33

    fun request(authMode: Int, deviceId: ByteArray, phoneModel: String, encryptMethod: Int): HuaweiTLV {
        var tlv = HuaweiTLV().with(0x01, byteArrayOf(authMode.toByte()))
        if (authMode == 0x02 || authMode == 0x04) {
            tlv = tlv.with(0x02, byteArrayOf(0x01))
        }
        tlv = tlv.with(0x05, deviceId).with(0x03, byteArrayOf(0x01)).with(0x04, byteArrayOf(0x00))
        if (authMode == 0x04) {
            tlv = tlv.with(0x06).with(0x07, phoneModel.toByteArray(Charsets.UTF_8))
        }
        if (encryptMethod == 1) {
            tlv = tlv.with(0x0D, byteArrayOf(0x01))
        }
        return tlv
    }

    fun authType(tlv: HuaweiTLV): Int {
        var authType = -1
        var pw = -1
        tlv.value(0x01)?.firstOrNull()?.let { b ->
            if (b.toInt() == 0x01) authType = HuaweiPacket.RESULT_SUCCESS
            if (b.toInt() == 0x04) pw = 4
        }
        tlv.value(0x02)?.firstOrNull()?.let { b ->
            authType = b.toInt()
            if (pw != -1) authType = authType xor pw
        }
        tlv.value(0x7F)?.firstOrNull()?.let { b ->
            authType = b.toInt()
        }
        return authType
    }

    fun isHiChain(authType: Int): Boolean {
        return authType == HuaweiPacket.RESULT_SUCCESS || (authType xor 0x01) == 0x04 || (authType xor 0x02) == 0x04
    }
}

object PinCode {
    const val COMMAND_ID = 0x2C

    private val digestSecretV1 = byteArrayOf(
        0x70, 0xFB.toByte(), 0x6C, 0x24, 0x03, 0x5F, 0xDB.toByte(), 0x55,
        0x2F, 0x38, 0x89.toByte(), 0x8A.toByte(), 0xEE.toByte(), 0xDE.toByte(), 0x3F, 0x69
    )
    private val digestSecretV2 = byteArrayOf(
        0x93.toByte(), 0xAC.toByte(), 0xDE.toByte(), 0xF7.toByte(), 0x6A, 0xCB.toByte(), 0x09, 0x85.toByte(),
        0x7D, 0xBF.toByte(), 0xE5.toByte(), 0x26, 0x1A, 0xAB.toByte(), 0xCD.toByte(), 0x78
    )
    private val digestSecretV3 = byteArrayOf(
        0x9C.toByte(), 0x27, 0x63, 0xA9.toByte(), 0xCC.toByte(), 0xE1.toByte(), 0x34, 0x76,
        0x6D, 0xE3.toByte(), 0xFF.toByte(), 0x61, 0x18, 0x20, 0x05, 0x53
    )

    fun digestSecret(authVersion: Int): ByteArray = when (authVersion) {
        1, 4 -> digestSecretV1
        2 -> digestSecretV2
        else -> digestSecretV3
    }

    fun decrypt(tlv: HuaweiTLV, link: LinkInfo): ByteArray {
        val msg = tlv.value(0x01) ?: throw HuaweiProtocolException("PIN reply missing 0x01")
        val iv = tlv.value(0x02) ?: throw HuaweiProtocolException("PIN reply missing 0x02")
        val key = digestSecret(link.authVersion)
        return if (link.encryptMethod == 1) {
            HuaweiCrypto.gcmOpen(msg, key, iv)
        } else {
            HuaweiCrypto.cbcDecrypt(msg, key, iv)
        }
    }
}

/** Auth-1 HiChain Lite pairing path used by Huawei Watch GT 2 Pro. */
object HiChainLite {
    const val PIN_COMMAND = 0x2C
    const val AUTH_COMMAND = 0x13
    const val BOND_PARAMS_COMMAND = 0x0F
    const val BOND_COMMAND = 0x0E

    data class Authentication(
        val request: HuaweiTLV,
        val expectedResponse: ByteArray,
        val wrappingKey: ByteArray
    )

    data class Identity(
        val serial: ByteArray,
        val mac: ByteArray
    )

    fun supports(link: LinkInfo, authType: Int): Boolean {
        return link.authVersion == 1 &&
            link.deviceSupportType == 2 &&
            !link.usesGcm &&
            link.authAlgo in listOf(0, 1) &&
            authType in listOf(1, 2)
    }

    fun authentication(pin: ByteArray, serverNonce: ByteArray, clientNonce: ByteArray, authAlgo: Int): Authentication {
        require(pin.isNotEmpty() && serverNonce.size == 16 && clientNonce.size == 16 && authAlgo in 0..1) {
            "Invalid HiChain Lite parameters"
        }
        val nonce = serverNonce + clientNonce
        val challenge = digest(byteArrayOf(0x01, 0x00), pin, nonce, authAlgo)
        val response = digest(byteArrayOf(0x01, 0x10), pin, nonce, authAlgo)
        val reqTlv = HuaweiTLV()
            .with(0x01, challenge.copyOfRange(0, 32))
            .with(0x02, byteArrayOf(0x00, 0x01) + clientNonce)
            .with(0x03, byteArrayOf(authAlgo.toByte()))
        return Authentication(
            request = reqTlv,
            expectedResponse = response.copyOfRange(0, 32),
            wrappingKey = challenge.copyOfRange(32, 48)
        )
    }

    private fun digest(message: ByteArray, pin: ByteArray, nonce: ByteArray, authAlgo: Int): ByteArray {
        val pinHash = HuaweiCrypto.sha256(pin.toHexCompact().toByteArray(Charsets.UTF_8))
        val secret = PinCode.digestSecret(authVersion = 1)
        val xored = ByteArray(16) { idx -> (secret[idx].toInt() xor pinHash[idx].toInt()).toByte() }
        val key = xored + message
        val first = if (authAlgo == 1) {
            HuaweiCrypto.pbkdf2HmacSha256(
                password = key.toHexCompact(),
                salt = nonce.toHexCompact().toByteArray(Charsets.UTF_8),
                iterations = 1000,
                keyLengthBits = 256
            )
        } else {
            HuaweiCrypto.hmacSha256(key, nonce)
        }
        return HuaweiCrypto.hmacSha256(first, nonce) + first
    }

    fun validates(actual: ByteArray, expected: ByteArray): Boolean {
        if (actual.size != 32 || expected.size != 32) return false
        var diff = 0
        for (i in 0 until 32) {
            diff = diff or (actual[i].toInt() xor expected[i].toInt())
        }
        return diff == 0
    }

    fun identity(seed: ByteArray): Identity {
        val bytes = HuaweiCrypto.sha256(seed).copyOfRange(0, 6)
        bytes[0] = ((bytes[0].toInt() or 0x02) and 0xFE).toByte()
        val serial = bytes.copyOfRange(3, 6).toHexCompact().toByteArray(Charsets.UTF_8)
        val mac = bytes.joinToString(":") { "%02X".format(it.toInt() and 0xFF) }.toByteArray(Charsets.UTF_8)
        return Identity(serial = serial, mac = mac)
    }

    fun bondParameters(serial: ByteArray, mac: ByteArray): HuaweiTLV {
        return HuaweiTLV()
            .with(0x01)
            .with(0x03, serial)
            .with(0x04, byteArrayOf(0x02))
            .with(0x05)
            .with(0x07, mac)
            .with(0x09)
    }

    fun nextIV(counter: Long): Pair<ByteArray, Long> {
        val next = if (counter >= 0xFFFFFFFFL) 1L else counter + 1L
        val iv = ByteArray(16)
        intToBigEndian32(next.toInt()).copyInto(iv, 12)
        return iv to next
    }

    fun bond(serial: ByteArray, secret: ByteArray, wrappingKey: ByteArray, iv: ByteArray): HuaweiTLV {
        require(secret.size == 16 && wrappingKey.size == 16 && iv.size == 16)
        val wrapped = HuaweiCrypto.cbcEncrypt(secret, wrappingKey, iv)
        return HuaweiTLV()
            .with(0x01)
            .with(0x03, byteArrayOf(0x00))
            .with(0x05, serial)
            .with(0x06, wrapped)
            .with(0x07, iv)
    }
}

class HiChainMessage(
    val operationCode: Int,
    val requestId: Long,
    val selfAuthId: ByteArray
) {
    fun stepOne(isoSalt: ByteArray, seed: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionObj())
            put("isoSalt", isoSalt.toHexCompact())
            put("peerAuthId", selfAuthId.toHexCompact())
            put("operationCode", operationCode)
            put("seed", seed.toHexCompact())
            put("peerUserType", 0)
            if (operationCode == 2) {
                put("pkgName", "com.huawei.devicegroupmanage")
                put("serviceType", GROUP_ID)
                put("keyLength", 0x20)
            }
        }
        return wrap(1, payload, operationCode == 2)
    }

    fun stepTwo(token: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionObj())
            put("peerAuthId", selfAuthId.toHexCompact())
            put("token", token.toHexCompact())
        }
        return wrap(2, payload, operationCode == 2)
    }

    fun stepThree(nonce: ByteArray, encData: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionObj())
            put("nonce", nonce.toHexCompact())
            put("encData", encData.toHexCompact())
        }
        return wrap(3, payload, false)
    }

    fun stepFour(nonce: ByteArray, encResult: ByteArray): HuaweiTLV {
        val payload = JSONObject().apply {
            put("version", versionObj())
            put("nonce", nonce.toHexCompact())
            put("encResult", encResult.toHexCompact())
            put("operationCode", operationCode)
        }
        return wrap(if (operationCode == 1) 4 else 3, payload, false)
    }

    private fun versionObj(): JSONObject = JSONObject().apply {
        put("minVersion", "1.0.0")
        put("currentVersion", "2.0.16")
    }

    private fun wrap(message: Int, payload: JSONObject, deviceLevel: Boolean): HuaweiTLV {
        val envelope = JSONObject().apply {
            put("authForm", 0)
            put("payload", payload)
            put("groupAndModuleVersion", "2.0.1")
            put("message", if (operationCode == 2) (message or 0x10) else message)
            if (operationCode == 1) {
                val devId = selfAuthId.toString(Charsets.UTF_8)
                put("requestId", requestId.toString())
                put("groupId", GROUP_ID)
                put("groupName", "health_group_name")
                put("groupOp", 2)
                put("groupType", 256)
                put("peerDeviceId", devId)
                put("connDeviceId", devId)
                put("appId", "com.huawei.health")
                put("ownerName", "")
            }
            if (deviceLevel) {
                put("isDeviceLevel", false)
            }
        }
        return HuaweiTLV()
            .with(0x01, envelope.toString().toByteArray(Charsets.UTF_8))
            .with(0x02, byteArrayOf(operationCode.toByte()))
            .with(0x03, longToBigEndian64(requestId))
    }

    sealed class Response {
        data class Step(val number: Int, val payload: JSONObject) : Response()
        data object Finished : Response()
    }

    companion object {
        const val COMMAND_ID = 0x28
        const val GROUP_ID = "7B0BC0CBCE474F6C238D9661C63400B797B166EA7849B3A370FC73A9A236E989"

        fun parseResponse(tlv: HuaweiTLV): Response {
            val code = tlv.intValue(0x7F)
            if (code != null && code != HuaweiPacket.RESULT_SUCCESS) {
                throw HuaweiProtocolException("HiChain result 0x%X".format(code))
            }
            val type = tlv.value(0x04)?.firstOrNull()?.toInt()
                ?: throw HuaweiProtocolException("HiChain reply missing type 0x04")
            if (type != 0x00) return Response.Finished

            val raw = tlv.value(0x01) ?: throw HuaweiProtocolException("HiChain reply missing JSON 0x01")
            val text = raw.toString(Charsets.UTF_8).trim('\u0000', ' ', '\r', '\n', '\t')
            val obj = JSONObject(text)
            val err = obj.optInt("errorCode", 0)
            if (err != 0) throw HuaweiProtocolException("HiChain errorCode $err")
            val payload = obj.optJSONObject("payload") ?: JSONObject()
            val pErr = payload.optInt("errorCode", 0)
            if (pErr != 0) throw HuaweiProtocolException("HiChain payload errorCode $pErr")

            return when {
                payload.has("isoSalt") -> Response.Step(1, payload)
                payload.has("returnCodeMac") -> Response.Step(2, payload)
                payload.has("encAuthToken") -> Response.Step(3, payload)
                else -> Response.Step(0, payload)
            }
        }
    }
}

object LegacyPairing {
    const val AUTH_COMMAND = 0x13
    const val BOND_PARAMS_COMMAND = 0x0F
    const val BOND_COMMAND = 0x0E

    private val secretKey1v1 = byteArrayOf(0x6F, 0x75, 0x6A, 0x79, 0x6D, 0x77, 0x71, 0x34, 0x63, 0x6C, 0x76, 0x39, 0x33, 0x37, 0x38, 0x79)
    private val secretKey2v1 = byteArrayOf(0x62, 0x31, 0x30, 0x6A, 0x67, 0x66, 0x64, 0x39, 0x79, 0x37, 0x76, 0x73, 0x75, 0x64, 0x61, 0x39)
    private val secretKey1v23 = byteArrayOf(0x55, 0x53, 0x86.toByte(), 0xFC.toByte(), 0x63, 0x20, 0x07, 0xAA.toByte(), 0x86.toByte(), 0x49, 0x35, 0x22, 0xB8.toByte(), 0x6A, 0xE2.toByte(), 0x5C)
    private val secretKey2v23 = byteArrayOf(0x33, 0x07, 0x9B.toByte(), 0xC5.toByte(), 0x7A, 0x88.toByte(), 0x6D, 0x3C, 0xF5.toByte(), 0x61, 0x37, 0x09, 0x6F, 0x22, 0x80.toByte(), 0x00)

    data class AuthResult(val request: HuaweiTLV, val expectedResponse: ByteArray)

    fun authentication(authVersion: Int, serverNonce: ByteArray, clientNonce: ByteArray): AuthResult {
        val nonce = serverNonce + clientNonce
        val challengeMsg = if (authVersion == 4) byteArrayOf(0x04, 0x00) else byteArrayOf(0x01, 0x00)
        val challenge = digest(challengeMsg, nonce, authVersion)
        val response = digest(byteArrayOf(0x01, 0x10), nonce, authVersion)
        val req = HuaweiTLV()
            .with(0x01, challenge.copyOfRange(0, 32))
            .with(0x02, intToBigEndian16(authVersion) + clientNonce)
        return AuthResult(req, response.copyOfRange(0, 32))
    }

    private fun digest(message: ByteArray, nonce: ByteArray, authVersion: Int): ByteArray {
        val first = HuaweiCrypto.hmacSha256(PinCode.digestSecret(authVersion) + message, nonce)
        return HuaweiCrypto.hmacSha256(first, nonce) + first
    }

    fun wrappingKey(watchMac: String, authVersion: Int): ByteArray {
        val k1 = if (authVersion == 1) secretKey1v1 else secretKey1v23
        val k2 = if (authVersion == 1) secretKey2v1 else secretKey2v23
        val macKey = (watchMac.replace(":", "").uppercase() + "0000").toByteArray(Charsets.UTF_8)
        val mixed = ByteArray(16) { i -> (((k1[i].toInt() and 0xFF) shl 4) xor (k2[i].toInt() and 0xFF)).toByte() }
        val mixedHash = HuaweiCrypto.sha256(mixed)
        val fin = ByteArray(16) { i -> (((mixedHash[i].toInt() and 0xFF) ushr 6) xor (macKey[i].toInt() and 0xFF)).toByte() }
        return HuaweiCrypto.sha256(fin).copyOfRange(0, 16)
    }

    fun nextIV(counter: Long): Pair<ByteArray, Long> {
        val next = if (counter >= 0xFFFFFFFFL) 1L else counter + 1L
        val iv = ByteArray(16)
        HuaweiCrypto.randomBytes(12).copyInto(iv, 0)
        intToBigEndian32(next.toInt()).copyInto(iv, 12)
        return iv to next
    }

    fun bond(serial: ByteArray, secret: ByteArray, wrappingKey: ByteArray, iv: ByteArray, useGcm: Boolean): HuaweiTLV {
        val wrapped = if (useGcm) HuaweiCrypto.gcmSeal(secret, wrappingKey, iv) else HuaweiCrypto.cbcEncrypt(secret, wrappingKey, iv)
        return HuaweiTLV()
            .with(0x01)
            .with(0x03, byteArrayOf(0x00))
            .with(0x05, serial)
            .with(0x06, wrapped)
            .with(0x07, iv)
    }
}

object ProductInfo {
    const val COMMAND_ID = 0x07

    fun request(): HuaweiTLV {
        var tlv = HuaweiTLV()
        for (tag in listOf(0x01, 0x02, 0x07, 0x09, 0x0A, 0x11, 0x12, 0x16, 0x1A, 0x1D, 0x1E, 0x1F, 0x20, 0x21, 0x22, 0x23)) {
            tlv = tlv.with(tag)
        }
        return tlv
    }

    fun describe(tlv: HuaweiTLV): List<String> {
        fun txt(tag: Int): String? = tlv.value(tag)?.takeIf { it.isNotEmpty() }
            ?.toString(Charsets.UTF_8)?.trim { it <= ' ' }?.takeIf { it.isNotEmpty() }
        return buildList {
            txt(0x0A)?.let { add("Modell: $it") }
            txt(0x11)?.let { add("Name: $it") }
            txt(0x07)?.let { add("Firmware: $it") }
            txt(0x03)?.let { add("Hardware: $it") }
            txt(0x09)?.let { add("Seriennr.: $it") }
        }
    }
}

object PhoneInfo {
    const val COMMAND_ID = 0x10
    const val DEFAULT_APP_VERSION_NAME = "17.0.10.300"
    const val DEFAULT_APP_VERSION_CODE = 1_700_010_300

    data class DeviceDetails(
        val board: String = safeBuildField { Build.BOARD }.ifBlank { "unknown" },
        val brand: String = safeBuildField { Build.BRAND }.ifBlank { "Android" },
        val device: String = safeBuildField { Build.DEVICE }.ifBlank { "unknown" },
        val model: String = safeBuildField { Build.MODEL }.ifBlank { "Android" },
        val hardware: String = safeBuildField { Build.HARDWARE }.ifBlank { "qcom" },
        val product: String = safeBuildField { Build.PRODUCT }.ifBlank { "unknown" },
        val manufacturer: String = safeBuildField { Build.MANUFACTURER }.ifBlank { "Android" },
        val osRelease: String = safeBuildField { Build.VERSION.RELEASE }.ifBlank { "14" },
        val sdkInt: Int = runCatching { Build.VERSION.SDK_INT }.getOrDefault(34).takeIf { it > 0 } ?: 34,
        val appVersionName: String = DEFAULT_APP_VERSION_NAME,
        val appVersionCode: Int = DEFAULT_APP_VERSION_CODE,
        val countryIso: String = runCatching { Locale.getDefault().country.lowercase(Locale.ROOT) }.getOrDefault("").ifBlank { "de" },
        val nowMs: Long = System.currentTimeMillis(),
        val timeZone: TimeZone = TimeZone.getDefault()
    )

    private inline fun safeBuildField(getter: () -> String?): String =
        runCatching { getter()?.trim().orEmpty() }.getOrDefault("")

    fun encodeTimeZone(nowMs: Long, timeZone: TimeZone): ByteArray {
        val offsetMinutes = timeZone.getOffset(nowMs) / 60_000
        val hours = offsetMinutes / 60
        val mins = abs(offsetMinutes % 60)
        val hoursByte = if (offsetMinutes < 0) (128 + abs(hours)) else hours
        return byteArrayOf(hoursByte.toByte(), mins.toByte())
    }

    fun requestedTags(tlv: HuaweiTLV): List<Int>? {
        if (tlv.items.size == 1 && tlv.intValue(0x7F) == HuaweiPacket.RESULT_SUCCESS) return null
        return tlv.items.map { it.tag }
    }

    fun answer(tags: List<Int>, details: DeviceDetails = DeviceDetails()): HuaweiTLV {
        var tlv = HuaweiTLV()
        for (tag in tags) {
            tlv = when (tag) {
                0x00, 0x0F -> tlv
                0x01 -> tlv.with(tag, details.board.toByteArray(Charsets.UTF_8))
                0x02 -> tlv.with(tag, details.brand.toByteArray(Charsets.UTF_8))
                0x03 -> tlv.with(tag, details.device.toByteArray(Charsets.UTF_8))
                0x04 -> tlv.with(tag, details.model.toByteArray(Charsets.UTF_8))
                0x05 -> tlv.with(tag, details.hardware.toByteArray(Charsets.UTF_8))
                0x06 -> tlv.with(tag, details.product.toByteArray(Charsets.UTF_8))
                0x07 -> tlv.with(tag, details.manufacturer.toByteArray(Charsets.UTF_8))
                0x08 -> tlv.with(tag, details.osRelease.toByteArray(Charsets.UTF_8))
                0x09 -> tlv.with(tag, byteArrayOf((details.sdkInt and 0xFF).toByte()))
                0x0A -> tlv.with(tag, details.appVersionName.toByteArray(Charsets.UTF_8))
                0x0B -> tlv.with(tag, intToBigEndian32((details.nowMs / 1000L).toInt()))
                0x0C -> tlv.with(tag, encodeTimeZone(details.nowMs, details.timeZone))
                0x0D -> tlv.with(tag, byteArrayOf(0x02)) // Phone OS type = Android (Huawei Health odx/odz)
                0x0E -> tlv.with(tag, byteArrayOf(0x01)) // App type = Huawei Health (Huawei Health odx/odz)
                0x10 -> tlv.with(tag, byteArrayOf(0x00)) // EMUI API level (0 on non-EMUI Android)
                0x11 -> tlv.with(tag, intToBigEndian32(details.appVersionCode))
                0x12 -> tlv.with(tag, details.countryIso.toByteArray(Charsets.UTF_8))
                0x13 -> tlv.with(tag, byteArrayOf(0x00)) // isHarmony = false
                0x14, 0x15 -> tlv.with(tag) // harmonyVersion / harmonyApi empty
                0x16 -> tlv.with(tag, byteArrayOf(0x01)) // START_ACTIVITIES_FROM_BACKGROUND capability
                else -> tlv.with(tag, byteArrayOf(0x00))
            }
        }
        return tlv
    }
}

object WatchNotification {
    const val SERVICE_ID = 0x02
    const val COMMAND_ID = 0x01
    const val DELETE_COMMAND_ID = 0x06

    const val TYPE_SMS = 2
    const val TYPE_WECHAT = 3
    const val TYPE_QQ = 11
    const val TYPE_CALENDAR = 14
    const val TYPE_EMAIL = 15
    const val TYPE_OTHER_APP = 127

    fun resolveMsgType(packageName: String?): Int {
        val pkg = packageName?.trim().orEmpty()
        if (pkg.isEmpty()) return TYPE_OTHER_APP
        return when (pkg) {
            "com.google.android.apps.messaging",
            "com.android.mms",
            "com.samsung.android.messaging" -> TYPE_SMS
            "com.tencent.mm" -> TYPE_WECHAT
            "com.tencent.mobileqq" -> TYPE_QQ
            "com.android.calendar",
            "com.google.android.calendar",
            "com.samsung.android.calendar",
            "com.huawei.calendar" -> TYPE_CALENDAR
            "com.huawei.email",
            "com.hihonor.email",
            "com.android.email",
            "com.netease.mobimail",
            "com.google.android.gm",
            "com.microsoft.office.outlook" -> TYPE_EMAIL
            else -> TYPE_OTHER_APP
        }
    }

    fun request(
        id: Int,
        title: String,
        sender: String,
        text: String,
        appId: String?,
        vibrate: Boolean = true,
        timestampSec: Int = (System.currentTimeMillis() / 1000L).toInt()
    ): HuaweiTLV {
        val elements = listOf(0x03 to title, 0x02 to sender, 0x01 to text).map { (type, value) ->
            var el = HuaweiTLV().with(0x0E, byteArrayOf(type.toByte())).with(0x0F, byteArrayOf(0x02))
            if (value.isNotEmpty()) el = el.with(0x10, value.toByteArray(Charsets.UTF_8))
            el.serialize()
        }
        var listTlv = HuaweiTLV()
        for (el in elements) listTlv = listTlv.with(0x8D, el)

        val msgType = resolveMsgType(appId)
        var tlv = HuaweiTLV()
            .with(0x01, intToBigEndian16(id and 0xFFFF))
            .with(0x02, byteArrayOf(msgType.toByte()))
            .with(0x03, byteArrayOf(if (vibrate) 0x01 else 0x00))
            .with(0x84, HuaweiTLV().with(0x8C, listTlv.serialize()).serialize())

        if (!appId.isNullOrBlank()) {
            tlv = tlv.with(0x11, appId.take(127).toByteArray(Charsets.UTF_8))
        }
        if (vibrate) {
            tlv = tlv.with(0x13, byteArrayOf(0x00, 0x0F))
        }
        tlv = tlv.with(0x15, intToBigEndian32(timestampSec))
        return tlv
    }

    fun delete(id: Int, msgType: Int): HuaweiTLV =
        HuaweiTLV()
            .with(0x01, byteArrayOf(msgType.toByte()))
            .with(0x02, intToBigEndian16(id and 0xFFFF))
}
