package de.rapsland.huaweiwatch.ble

import android.os.Build
import de.rapsland.huaweiwatch.data.SecurePrefs
import de.rapsland.huaweiwatch.protocol.FileUpload
import de.rapsland.huaweiwatch.protocol.HiChainLite
import de.rapsland.huaweiwatch.protocol.HiChainMessage
import de.rapsland.huaweiwatch.protocol.HuaweiCrypto
import de.rapsland.huaweiwatch.protocol.HuaweiPacket
import de.rapsland.huaweiwatch.protocol.HuaweiProtocolException
import de.rapsland.huaweiwatch.protocol.HuaweiTLV
import de.rapsland.huaweiwatch.protocol.LegacyPairing
import de.rapsland.huaweiwatch.protocol.LinkInfo
import de.rapsland.huaweiwatch.protocol.LinkParams
import de.rapsland.huaweiwatch.protocol.LogKind
import de.rapsland.huaweiwatch.protocol.P2P
import de.rapsland.huaweiwatch.protocol.PairingMethod
import de.rapsland.huaweiwatch.protocol.PairingStage
import de.rapsland.huaweiwatch.protocol.PhoneInfo
import de.rapsland.huaweiwatch.protocol.PinCode
import de.rapsland.huaweiwatch.protocol.ProductInfo
import de.rapsland.huaweiwatch.protocol.SecurityNegotiation
import de.rapsland.huaweiwatch.protocol.WatchApps
import de.rapsland.huaweiwatch.protocol.WatchFaceService
import de.rapsland.huaweiwatch.protocol.WatchNotification
import de.rapsland.huaweiwatch.protocol.hexToBytesOrNull
import de.rapsland.huaweiwatch.protocol.toHexCompact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class HuaweiSession(
    private val securePrefs: SecurePrefs,
    private val writeFrame: suspend (ByteArray) -> Unit,
    private val maxWriteLength: () -> Int,
    private val log: (LogKind, String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private data class Waiter(
        val id: String = UUID.randomUUID().toString(),
        val serviceId: Int,
        val commandId: Int,
        val deferred: CompletableDeferred<HuaweiPacket>
    )

    private data class UploadState(
        val data: ByteArray,
        val sha256: ByteArray,
        val progress: (Double) -> Unit,
        val deferred: CompletableDeferred<Unit>,
        var fileId: Int = 0,
        var unitSize: Int = 0,
        var encrypt: Boolean = true,
        var lastActivityMs: Long = System.currentTimeMillis()
    )

    private val waiters = CopyOnWriteArrayList<Waiter>()
    private val p2pWaiters = ConcurrentHashMap<Int, CompletableDeferred<P2P.Message>>()
    private val p2pSequence = AtomicInteger(1)
    private var notificationId = 1

    @Volatile var link: LinkInfo? = null; private set
    @Volatile var isPaired: Boolean = false; private set
    @Volatile var watchUdid: String? = null; private set
    @Volatile var isLitePairing: Boolean = false; private set
    @Volatile var pairingMethod: PairingMethod = PairingMethod.AUTOMATIC

    private var sessionKey: ByteArray? = null
    private var liteCounter: Long? = null
    private var counterIvRandomPrefix: Boolean = false
    private var uploadState: UploadState? = null

    var onPairingStage: ((PairingStage) -> Unit)? = null
    var onPairingMethodDetected: ((PairingMethod) -> Unit)? = null
    var onWatchUdidDetected: ((String) -> Unit)? = null
    var onAppInstallStatus: ((Int, String) -> Unit)? = null
    var onAppMessage: ((String, ByteArray) -> Unit)? = null

    private fun deviceIdBytes(): ByteArray {
        val saved = securePrefs.read("device_id")
        if (!saved.isNullOrBlank()) return saved.toByteArray(Charsets.UTF_8)
        val generated = HuaweiCrypto.randomBytes(16).toHexCompact()
        securePrefs.write("device_id", generated)
        return generated.toByteArray(Charsets.UTF_8)
    }

    fun reset() {
        finishUpload(HuaweiProtocolException("Verbindung getrennt"))
        p2pWaiters.values.forEach { it.completeExceptionally(HuaweiProtocolException("Verbindung getrennt")) }
        p2pWaiters.clear()
        waiters.forEach { it.deferred.completeExceptionally(HuaweiProtocolException("Verbindung getrennt")) }
        waiters.clear()
        link = null
        isPaired = false
        sessionKey = null
        liteCounter = null
        counterIvRandomPrefix = false
        isLitePairing = false
    }

    fun forgetWatch(watchKey: String) {
        securePrefs.delete("auth_token.$watchKey")
        securePrefs.delete("lite.pin.$watchKey")
        securePrefs.delete("lite.secret.$watchKey")
        securePrefs.delete("legacy.secret.$watchKey")
        securePrefs.delete("legacy.bonded.$watchKey")
        isPaired = false
        sessionKey = null
    }

    fun receive(rawPacket: HuaweiPacket) {
        var packet = rawPacket
        if (packet.isEncrypted) {
            val tlv = packet.tlv
            val key = sessionKey
            val curLink = link
            val iv = tlv?.value(0x7D)
            val cipher = tlv?.value(0x7E)
            if (tlv != null && key != null && curLink != null && iv != null && cipher != null) {
                runCatching {
                    val plain = if (curLink.usesGcm) {
                        HuaweiCrypto.gcmOpen(cipher, key, iv)
                    } else {
                        HuaweiCrypto.cbcDecrypt(cipher, key, iv)
                    }
                    packet = HuaweiPacket(packet.serviceId, packet.commandId, plain)
                }.onFailure { err ->
                    log(LogKind.ERROR, "Entschlüsselung fehlgeschlagen: ${err.message}")
                }
            }
        }

        val waiter = waiters.firstOrNull { it.serviceId == packet.serviceId && it.commandId == packet.commandId }
        if (waiter != null) {
            waiters.remove(waiter)
            waiter.deferred.complete(packet)
            return
        }
        handleUnsolicited(packet)
    }

    private fun handleUnsolicited(packet: HuaweiPacket) {
        if (!isPaired) return
        val tlv = packet.tlv ?: return

        when {
            packet.serviceId == FileUpload.SERVICE_ID -> handleUpload(packet.commandId, tlv)
            packet.serviceId == P2P.SERVICE_ID -> {
                log(LogKind.INFO, "P2P RX cmd=0x%02X".format(packet.commandId))
                P2P.parse(tlv)?.let { handleP2P(it) }
            }
            packet.serviceId == 0x01 && packet.commandId == PhoneInfo.COMMAND_ID -> {
                val tags = PhoneInfo.requestedTags(tlv) ?: return
                scope.launch {
                    sendFireAndForget(0x01, PhoneInfo.COMMAND_ID, PhoneInfo.answer(tags))
                }
            }
            packet.serviceId == WatchApps.SERVICE_ID && packet.commandId == WatchApps.INSTALL_STATUS_COMMAND -> {
                val status = tlv.intValue(0x01) ?: -1
                val pkg = tlv.value(0x02)?.toString(Charsets.UTF_8).orEmpty()
                val kind = when (status) {
                    102 -> LogKind.SUCCESS
                    103, 106 -> LogKind.ERROR
                    else -> LogKind.INFO
                }
                if (status == 103 || status == 106) {
                    log(LogKind.ERROR, "Install-Paket 0x2A/0x02: ${tlv.describe()}")
                }
                log(kind, "⌚ ${WatchApps.describeStatus(status)} $pkg")
                onAppInstallStatus?.invoke(status, pkg)
            }
            packet.serviceId == WatchFaceService.SERVICE_ID && packet.commandId == WatchFaceService.CONFIRM_COMMAND -> {
                val fileName = tlv.value(0x01)?.toString(Charsets.UTF_8).orEmpty()
                if (fileName.isNotEmpty()) {
                    scope.launch {
                        sendFireAndForget(
                            WatchFaceService.SERVICE_ID,
                            WatchFaceService.CONFIRM_COMMAND,
                            WatchFaceService.confirmReply(fileName)
                        )
                    }
                    log(LogKind.SUCCESS, "⌚ Watchface bestätigt: $fileName")
                }
            }
        }
    }

    private val sliceSize: Int
        get() = minOf(link?.sliceSize ?: 0xF4, maxWriteLength()).coerceAtLeast(32)

    private fun buildFrames(serviceId: Int, commandId: Int, tlv: HuaweiTLV, encrypted: Boolean, sliced: Boolean): List<ByteArray> {
        val body = if (encrypted) encryptRaw(tlv.serialize()) else tlv.serialize()
        return if (sliced) {
            HuaweiPacket.serializeSliced(serviceId, commandId, body, sliceSize)
        } else {
            listOf(HuaweiPacket.serialize(serviceId, commandId, body))
        }
    }

    private fun encryptRaw(bytes: ByteArray): ByteArray {
        val key = sessionKey ?: throw HuaweiProtocolException("Nicht gepairt")
        val curLink = link ?: throw HuaweiProtocolException("Keine LinkInfo")
        val iv: ByteArray
        val currentCounter = liteCounter
        if (currentCounter != null) {
            val pair = if (counterIvRandomPrefix) {
                LegacyPairing.nextIV(currentCounter)
            } else {
                HiChainLite.nextIV(currentCounter)
            }
            iv = pair.first
            liteCounter = pair.second
        } else {
            iv = HuaweiCrypto.randomBytes(16)
        }
        val cipher = if (curLink.usesGcm) {
            HuaweiCrypto.gcmSeal(bytes, key, iv)
        } else {
            HuaweiCrypto.cbcEncrypt(bytes, key, iv)
        }
        return HuaweiTLV().with(0x7C, byteArrayOf(0x01)).with(0x7D, iv).with(0x7E, cipher).serialize()
    }

    suspend fun sendFireAndForget(serviceId: Int, commandId: Int, tlv: HuaweiTLV, encrypted: Boolean = true) {
        runCatching {
            val frames = buildFrames(serviceId, commandId, tlv, encrypted, sliced = false)
            for (frame in frames) writeFrame(frame)
        }.onFailure { err ->
            log(LogKind.ERROR, "Senden fehlgeschlagen: ${err.message}")
        }
    }

    suspend fun request(
        serviceId: Int,
        commandId: Int,
        tlv: HuaweiTLV,
        label: String,
        encrypted: Boolean = true,
        sliced: Boolean = false,
        timeoutMs: Long = 10_000L,
        quiet: Boolean = false
    ): HuaweiPacket {
        val frames = buildFrames(serviceId, commandId, tlv, encrypted, sliced)
        if (!quiet) {
            val total = frames.sumOf { it.size }
            log(LogKind.SENT, "$label ($total B${if (frames.size > 1) ", ${frames.size} Teile" else ""})")
        }
        val waiter = Waiter(serviceId = serviceId, commandId = commandId, deferred = CompletableDeferred())
        waiters.add(waiter)
        try {
            for (frame in frames) writeFrame(frame)
            return withTimeout(timeoutMs) { waiter.deferred.await() }
        } finally {
            waiters.remove(waiter)
        }
    }

    suspend fun pair(watchKey: String, watchMac: String) {
        isPaired = false
        sessionKey = null
        liteCounter = null
        counterIvRandomPrefix = false
        isLitePairing = false
        onPairingStage?.invoke(PairingStage.NEGOTIATING)

        val linkResp = request(
            LinkParams.SERVICE_ID,
            LinkParams.COMMAND_ID,
            LinkParams.request(),
            label = "1/4 Link-Parameter",
            encrypted = false
        )
        val linkTlv = linkResp.tlv ?: throw HuaweiProtocolException("LinkParams TLV fehlt")
        val curLink = LinkInfo.fromTlv(linkTlv)
        this.link = curLink
        log(
            LogKind.INFO,
            "Link: Auth v${curLink.authVersion}, SupportType=${curLink.deviceSupportType}, Algo=${curLink.authAlgo}, ${if (curLink.usesGcm) "AES-GCM" else "AES-CBC"}"
        )

        val detected = PairingMethod.expected(curLink.deviceSupportType)
        if (detected != null) {
            onPairingMethodDetected?.invoke(detected)
            log(LogKind.INFO, "Uhr meldet Methode: ${detected.labelDe}")
        }
        val method = if (pairingMethod == PairingMethod.AUTOMATIC) detected else pairingMethod
        if (method == null) {
            throw HuaweiProtocolException("Unbekannte Pairing-Methode (supportType=${curLink.deviceSupportType})")
        }
        if (method == PairingMethod.LEGACY) {
            isLitePairing = true
            pairLegacy(watchKey, watchMac, curLink)
            return
        }

        val devId = deviceIdBytes()
        val authMode = if (curLink.deviceSupportType == 4) 0x04 else 0x02
        val phoneModel = Build.MODEL.ifBlank { "Pixel" }
        val negResp = request(
            0x01,
            SecurityNegotiation.COMMAND_ID,
            SecurityNegotiation.request(authMode, devId, phoneModel, curLink.encryptMethod),
            label = "2/4 Sicherheitsaushandlung",
            encrypted = false
        )
        val negTlv = negResp.tlv ?: throw HuaweiProtocolException("SecurityNegotiation TLV fehlt")
        log(LogKind.INFO, "Neg-Tags: " + negTlv.items.joinToString(" ") { "%02X:%dB".format(it.tag, it.value.size) })
        negTlv.value(0x05)?.let { raw05 ->
            val candidate = when (raw05.size) {
                64 -> raw05.toString(Charsets.UTF_8)
                32 -> raw05.toHexCompact()
                else -> null
            }
            if (candidate != null) {
                watchUdid = candidate
                onWatchUdidDetected?.invoke(candidate)
                log(LogKind.SUCCESS, "Watch-UDID aus Neg 0x05 ausgelesen (${candidate.length} Zeichen)")
            }
        }

        val authType = SecurityNegotiation.authType(negTlv)
        val useLite = if (pairingMethod == PairingMethod.AUTOMATIC) {
            HiChainLite.supports(curLink, authType)
        } else {
            method == PairingMethod.HICHAIN_LITE
        }
        if (pairingMethod == PairingMethod.AUTOMATIC) {
            onPairingMethodDetected?.invoke(if (useLite) PairingMethod.HICHAIN_LITE else PairingMethod.HICHAIN)
        }

        if (useLite) {
            isLitePairing = true
            pairLite(watchKey, curLink)
            return
        }

        if (!SecurityNegotiation.isHiChain(authType)) {
            throw HuaweiProtocolException("Nicht unterstützter Auth-Typ 0x%X".format(authType))
        }

        var authToken = securePrefs.read("auth_token.$watchKey")?.hexToBytesOrNull()
        if (authToken == null) {
            val pinResp = request(
                0x01,
                PinCode.COMMAND_ID,
                HuaweiTLV().with(0x01),
                label = "3/4 PIN anfordern",
                encrypted = false
            )
            val pinTlv = pinResp.tlv ?: throw HuaweiProtocolException("PIN TLV fehlt")
            val pin = PinCode.decrypt(pinTlv, curLink)
            onPairingStage?.invoke(PairingStage.PIN_PROCESSED)
            log(LogKind.INFO, "⌚ Falls Bestätigung auf der Uhr erscheint: bitte ANNEHMEN")
            onPairingStage?.invoke(PairingStage.HICHAIN)
            val pinKey = HuaweiCrypto.sha256(pin.toHexCompact().toByteArray(Charsets.UTF_8))
            authToken = runHiChain(operation = 1, key = pinKey, deviceId = devId)
        } else {
            onPairingStage?.invoke(PairingStage.HICHAIN)
        }

        val derivedSessionKey = runHiChain(operation = 2, key = authToken, deviceId = devId)
        sessionKey = derivedSessionKey
        if (securePrefs.read("auth_token.$watchKey") == null) {
            securePrefs.write("auth_token.$watchKey", authToken.toHexCompact())
        }
        isPaired = true
        onPairingStage?.invoke(PairingStage.AUTHENTICATED)
        log(LogKind.SUCCESS, "HiChain-Pairing aktiv & verschlüsselt")
    }

    private suspend fun requestLitePin(curLink: LinkInfo): ByteArray {
        val pinResp = request(
            0x01,
            HiChainLite.PIN_COMMAND,
            HuaweiTLV().with(0x01),
            label = "Lite 1/4: PIN (an Uhr bestätigen)",
            encrypted = false,
            timeoutMs = 60_000L
        )
        val tlv = pinResp.tlv ?: throw HuaweiProtocolException("HiChain Lite: PIN-Antwort fehlt")
        val pin = PinCode.decrypt(tlv, curLink)
        if (pin.isEmpty()) throw HuaweiProtocolException("HiChain Lite: Leere PIN")
        onPairingStage?.invoke(PairingStage.PIN_PROCESSED)
        return pin
    }

    private suspend fun pairLite(watchKey: String, curLink: LinkInfo) {
        if (curLink.serverNonce.size != 16) {
            throw HuaweiProtocolException("HiChain Lite: 16-Byte Server-Nonce fehlt")
        }
        val cachedPin = securePrefs.read("lite.pin.$watchKey")?.hexToBytesOrNull()?.takeIf { it.isNotEmpty() }
        var pin = cachedPin ?: requestLitePin(curLink)

        suspend fun authenticate(currentPin: ByteArray): HiChainLite.Authentication? {
            val clientNonce = HuaweiCrypto.randomBytes(16)
            val candidate = HiChainLite.authentication(currentPin, curLink.serverNonce, clientNonce, curLink.authAlgo)
            val authResp = request(
                0x01,
                HiChainLite.AUTH_COMMAND,
                candidate.request,
                label = "Lite 2/4: Authentifizierung",
                encrypted = false,
                timeoutMs = 60_000L
            )
            val actual = authResp.tlv?.value(0x01)
            return if (actual != null && HiChainLite.validates(actual, candidate.expectedResponse)) {
                candidate
            } else {
                null
            }
        }

        var auth = authenticate(pin)
        if (auth == null) {
            if (cachedPin != null) {
                log(LogKind.INFO, "Gespeicherte Lite-PIN veraltet – fordere neue PIN an der Uhr an")
                securePrefs.delete("lite.pin.$watchKey")
                securePrefs.delete("lite.secret.$watchKey")
                pin = requestLitePin(curLink)
                auth = authenticate(pin)
                    ?: throw HuaweiProtocolException("HiChain Lite: Auth-Antwort stimmt nicht")
            } else {
                throw HuaweiProtocolException("HiChain Lite: Auth-Antwort stimmt nicht")
            }
        }

        val identity = HiChainLite.identity(deviceIdBytes())
        val paramsResp = request(
            0x01,
            HiChainLite.BOND_PARAMS_COMMAND,
            HiChainLite.bondParameters(identity.serial, identity.mac),
            label = "Lite 3/4: Bond-Parameter",
            encrypted = false
        )
        val paramsTlv = paramsResp.tlv ?: throw HuaweiProtocolException("HiChain Lite: Bond-Params fehlen")
        val status = paramsTlv.intValue(0x01) ?: -1
        val initialCounter = paramsTlv.longValue(0x09) ?: -1L
        if (status !in listOf(0, 1) || initialCounter < 0L) {
            throw HuaweiProtocolException("HiChain Lite: Ungültiger Bond-Status $status")
        }

        val (iv, nextCounter) = HiChainLite.nextIV(initialCounter)
        val secret = securePrefs.read("lite.secret.$watchKey")?.hexToBytesOrNull()?.takeIf { it.size == 16 }
            ?: HuaweiCrypto.randomBytes(16)
        securePrefs.write("lite.pin.$watchKey", pin.toHexCompact())
        securePrefs.write("lite.secret.$watchKey", secret.toHexCompact())

        val bondTlv = HiChainLite.bond(identity.serial, secret, auth.wrappingKey, iv)
        sessionKey = secret
        liteCounter = nextCounter
        try {
            val bondReply = request(
                0x01,
                HiChainLite.BOND_COMMAND,
                bondTlv,
                label = "Lite 4/4: Bond-Schlüssel (an Uhr bestätigen)",
                encrypted = false,
                timeoutMs = 60_000L
            )
            val code = bondReply.tlv?.intValue(0x7F)
            if (code != null && code != HuaweiPacket.RESULT_SUCCESS) {
                throw HuaweiProtocolException("HiChain Lite Bond abgelehnt: 0x%X".format(code))
            }
            batteryLevel()
            isPaired = true
            onPairingStage?.invoke(PairingStage.AUTHENTICATED)
            log(LogKind.SUCCESS, "HiChain Lite (GT 2 Pro): Verbindung verschlüsselt & verifiziert")
        } catch (e: Exception) {
            sessionKey = null
            liteCounter = null
            throw e
        }
    }

    private suspend fun pairLegacy(watchKey: String, watchMac: String, curLink: LinkInfo) {
        onPairingStage?.invoke(PairingStage.HICHAIN)
        val auth = LegacyPairing.authentication(curLink.authVersion, curLink.serverNonce, HuaweiCrypto.randomBytes(16))
        val authResp = request(
            0x01,
            LegacyPairing.AUTH_COMMAND,
            auth.request,
            label = "Legacy 2/4: Auth",
            encrypted = false,
            timeoutMs = 30_000L
        )
        val actual = authResp.tlv?.value(0x01)
        if (actual == null || !HiChainLite.validates(actual, auth.expectedResponse)) {
            throw HuaweiProtocolException("Legacy Auth fehlgeschlagen")
        }

        val identity = HiChainLite.identity(deviceIdBytes())
        val paramsResp = request(
            0x01,
            LegacyPairing.BOND_PARAMS_COMMAND,
            HiChainLite.bondParameters(identity.serial, identity.mac),
            label = "Legacy 3/4: Bond-Params",
            encrypted = false
        )
        val paramsTlv = paramsResp.tlv ?: throw HuaweiProtocolException("Legacy BondParams TLV fehlt")
        val status = paramsTlv.intValue(0x01) ?: -1
        val initialCounter = paramsTlv.longValue(0x09) ?: -1L
        if (initialCounter < 0L) throw HuaweiProtocolException("Legacy Counter fehlt")

        val savedSecret = securePrefs.read("legacy.secret.$watchKey")?.hexToBytesOrNull()?.takeIf { it.size == 16 }
        if (status == 1 && savedSecret != null && securePrefs.read("legacy.bonded.$watchKey") == "1") {
            sessionKey = savedSecret
            liteCounter = initialCounter
            counterIvRandomPrefix = true
            batteryLevel()
            isPaired = true
            onPairingStage?.invoke(PairingStage.AUTHENTICATED)
            return
        }

        val secret = savedSecret ?: HuaweiCrypto.randomBytes(16)
        securePrefs.write("legacy.secret.$watchKey", secret.toHexCompact())
        val (iv, nextCounter) = LegacyPairing.nextIV(initialCounter)
        val bond = LegacyPairing.bond(
            identity.serial,
            secret,
            LegacyPairing.wrappingKey(watchMac, curLink.authVersion),
            iv,
            curLink.encryptMethod == 1
        )
        sessionKey = secret
        liteCounter = nextCounter
        counterIvRandomPrefix = true
        try {
            val reply = request(0x01, LegacyPairing.BOND_COMMAND, bond, label = "Legacy 4/4: Bond", encrypted = false, timeoutMs = 60_000L)
            val code = reply.tlv?.intValue(0x7F)
            if (code != null && code != HuaweiPacket.RESULT_SUCCESS) {
                throw HuaweiProtocolException("Legacy Bond 0x%X".format(code))
            }
            batteryLevel()
            securePrefs.write("legacy.bonded.$watchKey", "1")
            isPaired = true
            onPairingStage?.invoke(PairingStage.AUTHENTICATED)
        } catch (e: Exception) {
            sessionKey = null
            liteCounter = null
            counterIvRandomPrefix = false
            throw e
        }
    }

    private suspend fun runHiChain(operation: Int, key: ByteArray, deviceId: ByteArray): ByteArray {
        val msg = HiChainMessage(operation, System.currentTimeMillis(), deviceId)
        val seed = HuaweiCrypto.randomBytes(32)
        val randSelf = HuaweiCrypto.randomBytes(16)

        val step1 = hiChainStep(msg.stepOne(randSelf, seed), "HiChain Op$operation Schritt 1", if (operation == 1) 60_000L else 10_000L)
        if (step1 !is HiChainMessage.Response.Step || step1.number != 1) {
            throw HuaweiProtocolException("HiChain Schritt 1 unerwartet")
        }
        val randPeer = step1.payload.getString("isoSalt").hexToBytesOrNull()!!
        val authIdPeer = step1.payload.getString("peerAuthId").hexToBytesOrNull()!!
        val peerToken = step1.payload.getString("token").hexToBytesOrNull()!!

        val psk = HuaweiCrypto.hmacSha256(key, seed)
        val expectedPeer = HuaweiCrypto.hmacSha256(psk, randPeer + randSelf + deviceId + authIdPeer)
        if (!expectedPeer.contentEquals(peerToken)) {
            throw HuaweiProtocolException("HiChain Token ungültig")
        }

        val selfToken = HuaweiCrypto.hmacSha256(psk, randSelf + randPeer + authIdPeer + deviceId)
        val step2 = hiChainStep(msg.stepTwo(selfToken), "HiChain Op$operation Schritt 2")
        if (step2 !is HiChainMessage.Response.Step || step2.number != 2) {
            throw HuaweiProtocolException("HiChain Schritt 2 unerwartet")
        }
        val mac = step2.payload.getString("returnCodeMac").hexToBytesOrNull()!!
        if (!mac.contentEquals(HuaweiCrypto.hmacSha256(psk, ByteArray(4)))) {
            throw HuaweiProtocolException("HiChain returnCodeMac ungültig")
        }

        val salt = randSelf + randPeer
        val isoKey = HuaweiCrypto.hkdfSha256(psk, salt, "hichain_iso_session_key".toByteArray(Charsets.UTF_8), 32)
        var authToken: ByteArray? = null
        if (operation == 1) {
            val nonce = HuaweiCrypto.randomBytes(12)
            val challenge = HuaweiCrypto.randomBytes(16)
            val encData = HuaweiCrypto.gcmSeal(challenge, isoKey, nonce, "hichain_iso_exchange".toByteArray(Charsets.UTF_8))
            val step3 = hiChainStep(msg.stepThree(nonce, encData), "HiChain Op1 Schritt 3")
            if (step3 !is HiChainMessage.Response.Step || step3.number != 3) {
                throw HuaweiProtocolException("HiChain Schritt 3 unerwartet")
            }
            val encToken = step3.payload.getString("encAuthToken").hexToBytesOrNull()!!
            val nonce3 = step3.payload.getString("nonce").hexToBytesOrNull()!!
            authToken = HuaweiCrypto.gcmOpen(encToken, isoKey, nonce3, challenge)
        }

        val nonce4 = HuaweiCrypto.randomBytes(12)
        val encRes = HuaweiCrypto.gcmSeal(ByteArray(4), isoKey, nonce4, "hichain_iso_result".toByteArray(Charsets.UTF_8))
        val step4 = hiChainStep(msg.stepFour(nonce4, encRes), "HiChain Op$operation Schritt 4")
        if (step4 !is HiChainMessage.Response.Finished) {
            throw HuaweiProtocolException("HiChain Schritt 4 nicht abgeschlossen")
        }
        return authToken ?: HuaweiCrypto.hkdfSha256(isoKey, salt, "hichain_return_key".toByteArray(Charsets.UTF_8), 32)
    }

    private suspend fun hiChainStep(tlv: HuaweiTLV, label: String, timeoutMs: Long = 10_000L): HiChainMessage.Response {
        val resp = request(0x01, HiChainMessage.COMMAND_ID, tlv, label, encrypted = false, sliced = true, timeoutMs = timeoutMs)
        val tlvResp = resp.tlv ?: throw HuaweiProtocolException("$label: TLV fehlt")
        return HiChainMessage.parseResponse(tlvResp)
    }

    suspend fun batteryLevel(): Int {
        val resp = request(0x01, 0x08, HuaweiTLV().with(0x01), label = "Akkustand")
        return resp.tlv?.intValue(0x01) ?: throw HuaweiProtocolException("Akkustand 0x01 fehlt")
    }

    suspend fun productInfo(): List<String> {
        val resp = request(0x01, ProductInfo.COMMAND_ID, ProductInfo.request(), label = "Uhr-Info")
        val tlv = resp.tlv ?: return emptyList()
        return ProductInfo.describe(tlv)
    }

    suspend fun probeUdidInProductInfo(): String? {
        var req = HuaweiTLV()
        for (tag in 0x01..0x3F) req = req.with(tag)
        val resp = request(0x01, ProductInfo.COMMAND_ID, req, label = "Uhr-Info (Alle Tags)", timeoutMs = 8_000L)
        val tlv = resp.tlv ?: return null
        var foundUdid: String? = null
        for (item in tlv.items) {
            val txt = runCatching { item.value.toString(Charsets.UTF_8).trim { it <= ' ' } }.getOrDefault("")
            if (item.value.size == 64 && txt.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
                foundUdid = txt.uppercase()
                log(LogKind.SUCCESS, "UDID in ProductInfo Tag 0x%02X gefunden".format(item.tag))
            } else if (item.value.size == 32 && foundUdid == null) {
                foundUdid = item.value.toHexCompact()
                log(LogKind.SUCCESS, "32B-UDID in ProductInfo Tag 0x%02X gefunden".format(item.tag))
            }
            if (item.tag in listOf(0x03, 0x07, 0x09, 0x0A, 0x11, 0x16, 0x1E, 0x1F, 0x20, 0x22, 0x23)) {
                log(LogKind.INFO, "Info 0x%02X (${item.value.size}B): ${if (txt.all { it.code in 32..126 }) txt else item.value.toHexCompact()}")
            }
        }
        if (foundUdid != null && watchUdid == null) {
            watchUdid = foundUdid
            onWatchUdidDetected?.invoke(foundUdid)
        }
        return foundUdid
    }

    suspend fun appPlatform(): String {
        val resp = request(WatchApps.SERVICE_ID, WatchApps.PARAMS_COMMAND, HuaweiTLV().with(0x81), label = "App-Plattform")
        val tlv = resp.tlv ?: return ""
        return WatchApps.describeParams(tlv)
    }

    suspend fun installedApps(): List<WatchApps.InstalledApp> {
        val resp = request(WatchApps.SERVICE_ID, WatchApps.LIST_COMMAND, HuaweiTLV().with(0x81), label = "Installierte Apps")
        val tlv = resp.tlv ?: return emptyList()
        return WatchApps.installed(tlv)
    }

    suspend fun deleteApp(packageName: String) {
        runCatching {
            request(WatchApps.SERVICE_ID, WatchApps.DELETE_COMMAND, WatchApps.delete(packageName), label = "App löschen ($packageName)", timeoutMs = 6_000L)
        }
    }

    suspend fun uploadFile(
        data: ByteArray,
        name: String,
        type: Int,
        addressee: FileUpload.Addressee? = null,
        progress: (Double) -> Unit
    ) {
        if (uploadState != null) throw HuaweiProtocolException("Ein anderer Upload läuft bereits")
        val deferred = CompletableDeferred<Unit>()
        uploadState = UploadState(
            data = data,
            sha256 = HuaweiCrypto.sha256(data),
            progress = progress,
            deferred = deferred
        )
        try {
            val resp = request(
                FileUpload.SERVICE_ID,
                FileUpload.Command.INFO,
                FileUpload.info(name, data.size, type, addressee),
                label = "Upload-Info ($name, ${data.size} B)",
                timeoutMs = 15_000L
            )
            val result = resp.tlv?.intValue(0x7F)
            if (result != null && result != FileUpload.SUCCESS) {
                finishUpload(HuaweiProtocolException(FileUpload.describeError(result)))
            }
            withTimeout(120_000L) { deferred.await() }
        } catch (e: Exception) {
            finishUpload(e)
            throw e
        }
    }

    private fun finishUpload(error: Throwable?) {
        val current = uploadState ?: return
        uploadState = null
        if (error != null) {
            current.deferred.completeExceptionally(error)
        } else {
            current.deferred.complete(Unit)
        }
    }

    private fun handleUpload(command: Int, tlv: HuaweiTLV) {
        val current = uploadState ?: return
        current.lastActivityMs = System.currentTimeMillis()
        when (command) {
            FileUpload.Command.HASH -> {
                current.fileId = tlv.value(0x01)?.firstOrNull()?.toInt()?.and(0xFF) ?: 0
                scope.launch {
                    sendFireAndForget(FileUpload.SERVICE_ID, FileUpload.Command.HASH, FileUpload.hash(current.fileId, current.sha256))
                }
            }
            FileUpload.Command.CONSULT -> {
                current.unitSize = tlv.intValue(0x05) ?: 200
                val noEncrypt = tlv.intValue(0x09) == 1
                current.encrypt = !noEncrypt
                scope.launch {
                    sendFireAndForget(FileUpload.SERVICE_ID, FileUpload.Command.CONSULT, FileUpload.consultAck(current.fileId, noEncrypt))
                }
            }
            FileUpload.Command.CHUNK_PARAMS -> {
                val offset = tlv.intValue(0x02) ?: 0
                val size = tlv.intValue(0x03) ?: 0
                if (offset >= current.data.size || size <= 0 || current.unitSize <= 0) return
                scope.launch {
                    try {
                        val payloads = FileUpload.chunkPayloads(current.data, offset, size, current.unitSize, current.fileId)
                        for (payload in payloads) {
                            val body = if (current.encrypt) encryptRaw(payload) else payload
                            val frames = HuaweiPacket.serializeSliced(FileUpload.SERVICE_ID, FileUpload.Command.CHUNK, body, sliceSize)
                            for (frame in frames) writeFrame(frame)
                        }
                        val sentEnd = minOf(offset + size, current.data.size)
                        current.progress(sentEnd.toDouble() / current.data.size.toDouble())
                    } catch (e: Exception) {
                        finishUpload(e)
                    }
                }
            }
            FileUpload.Command.RESULT -> {
                scope.launch {
                    sendFireAndForget(FileUpload.SERVICE_ID, FileUpload.Command.RESULT, FileUpload.complete(current.fileId))
                }
                current.progress(1.0)
                finishUpload(null)
            }
            FileUpload.Command.DEVICE_ERROR -> {
                val code = tlv.intValue(0x7F) ?: -1
                finishUpload(HuaweiProtocolException(FileUpload.describeError(code)))
            }
        }
    }

    suspend fun p2p(
        kind: Int,
        source: String,
        destination: String,
        sourceFingerprint: String? = null,
        destinationFingerprint: String? = null,
        data: ByteArray? = null,
        timeoutMs: Long = 5_000L
    ): P2P.Message {
        val seq = p2pSequence.updateAndGet { (it % 32766) + 1 }
        val tlv = P2P.request(kind, seq, source, destination, sourceFingerprint, destinationFingerprint, data)
        val frames = buildFrames(P2P.SERVICE_ID, P2P.COMMAND_ID, tlv, encrypted = true, sliced = true)
        val deferred = CompletableDeferred<P2P.Message>()
        p2pWaiters[seq] = deferred
        try {
            for (frame in frames) writeFrame(frame)
            return withTimeout(timeoutMs) { deferred.await() }
        } finally {
            p2pWaiters.remove(seq)
        }
    }

    private fun handleP2P(message: P2P.Message) {
        if (message.kind != P2P.Kind.DATA) {
            p2pWaiters.remove(message.sequence)?.let { waiter ->
                waiter.complete(message)
                return
            }
        }
        if (message.kind == P2P.Kind.PING || message.kind == P2P.Kind.DATA) {
            val code = if (message.kind == P2P.Kind.PING) P2P.Code.PING_REPLY else P2P.Code.OK
            scope.launch {
                sendFireAndForget(
                    P2P.SERVICE_ID,
                    P2P.COMMAND_ID,
                    P2P.request(
                        kind = P2P.Kind.ACK,
                        sequence = message.sequence,
                        source = message.destination,
                        destination = message.source,
                        code = code
                    )
                )
            }
            if (message.kind == P2P.Kind.DATA && message.data != null) {
                onAppMessage?.invoke(message.source, message.data)
            }
        }
    }

    suspend fun sendWatchNotification(title: String, text: String, appId: String? = null) {
        notificationId = (notificationId + 1) and 0xFFFF
        val tlv = WatchNotification.request(notificationId, title, "BeyondGlance", text, appId)
        runCatching {
            request(WatchNotification.SERVICE_ID, WatchNotification.COMMAND_ID, tlv, label = "Watch-Mitteilung", timeoutMs = 5_000L)
        }
    }
}
