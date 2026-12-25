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
import de.rapsland.huaweiwatch.protocol.WatchAlarms
import de.rapsland.huaweiwatch.protocol.WatchApps
import de.rapsland.huaweiwatch.protocol.WatchCommonFileTransfer
import de.rapsland.huaweiwatch.protocol.WatchContacts
import de.rapsland.huaweiwatch.protocol.WatchDeviceSettings
import de.rapsland.huaweiwatch.protocol.WatchFaceService
import de.rapsland.huaweiwatch.protocol.WatchHealth
import de.rapsland.huaweiwatch.protocol.WatchMusic
import de.rapsland.huaweiwatch.protocol.WatchNotification
import de.rapsland.huaweiwatch.protocol.WatchStress
import de.rapsland.huaweiwatch.protocol.WatchTimeSync
import de.rapsland.huaweiwatch.protocol.WatchWeather
import de.rapsland.huaweiwatch.protocol.WatchWorkouts
import de.rapsland.huaweiwatch.protocol.hexToBytesOrNull
import de.rapsland.huaweiwatch.protocol.toHexCompact
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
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
    data class WeatherPushResult(val currentSent: Boolean, val forecastSent: Boolean, val gpsSent: Boolean? = null)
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
    private val notificationIdSeq = AtomicInteger(1)

    @Volatile var link: LinkInfo? = null; private set
    @Volatile var isPaired: Boolean = false; private set
    @Volatile var connectionEpoch: Long = 0L; private set
    @Volatile var watchUdid: String? = null; private set
    @Volatile var isLitePairing: Boolean = false; private set
    @Volatile var pairingMethod: PairingMethod = PairingMethod.AUTOMATIC

    private var sessionKey: ByteArray? = null
    private var liteCounter: Long? = null
    private var counterIvRandomPrefix: Boolean = false
    private var uploadState: UploadState? = null
    @Volatile private var filePullState: FilePullState? = null
    @Volatile private var lastPressureHpa: Double = 1013.25
    @Volatile private var lastWeatherReqMs: Long = 0L
    private val weatherMutex = Mutex()
    private val filePullMutex = Mutex()
    private val requestMutex = Mutex()

    data class HistoricalHealthResult(
        val daily: List<WatchHealth.DailyHealthSummary>,
        val statusSegments: List<WatchHealth.StatusSegment>,
        val samples: List<WatchHealth.SamplePoint> = emptyList()
    )

    private class FilePullState(val fileId: Int) {
        val chunks = Channel<WatchCommonFileTransfer.FileChunkPacket>(16)
    }

    var onPairingStage: ((PairingStage) -> Unit)? = null
    var onPairingMethodDetected: ((PairingMethod) -> Unit)? = null
    var onWatchUdidDetected: ((String) -> Unit)? = null
    var onAppInstallStatus: ((Int, String) -> Unit)? = null
    var onAppMessage: ((String, ByteArray) -> Unit)? = null
    var onAppPing: ((String) -> Unit)? = null
    var onWeatherRequested: (() -> Unit)? = null
    var onFindPhoneRequest: ((Boolean) -> Unit)? = null
    var onMusicScreenOpened: (() -> Unit)? = null
    var onMusicControl: ((WatchMusic.ControlEvent) -> Unit)? = null
    var onMusicUploadInfoRequested: ((WatchMusic.UploadInfoRequest) -> Unit)? = null
    var onWatchFaceConfirmed: ((String) -> Unit)? = null
    var onWatchActivitySignal: (() -> Unit)? = null

    private fun deviceIdBytes(): ByteArray {
        val saved = securePrefs.read("device_id")
        if (!saved.isNullOrBlank()) return saved.toByteArray(Charsets.UTF_8)
        val generated = HuaweiCrypto.randomBytes(16).toHexCompact()
        securePrefs.write("device_id", generated)
        return generated.toByteArray(Charsets.UTF_8)
    }

    fun reset() {
        connectionEpoch++
        finishUpload(HuaweiProtocolException("Verbindung getrennt"))
        filePullState?.chunks?.cancel()
        filePullState = null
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
        if (packet.serviceId == 0x01 && packet.commandId == PhoneInfo.COMMAND_ID && sessionKey != null) {
            val tlv = packet.tlv ?: return
            val tags = PhoneInfo.requestedTags(tlv) ?: return
            val reply = PhoneInfo.answer(tags)
            log(
                LogKind.INFO,
                "📱 PhoneInfo 0x01/0x10 RX tags=[${tags.joinToString(",") { "0x%02X".format(it) }}] -> TX ${reply.items.size} Tags"
            )
            scope.launch {
                sendFireAndForget(0x01, PhoneInfo.COMMAND_ID, reply)
            }
            return
        }
        if (!isPaired) {
            log(
                LogKind.INFO,
                "⌚ Paket vor Pairing-Abschluss 0x%02X/0x%02X (${packet.body.size}B)".format(packet.serviceId, packet.commandId)
            )
            return
        }
        if (packet.serviceId == WatchCommonFileTransfer.SERVICE_ID && packet.commandId == WatchCommonFileTransfer.CMD_CHUNK_DATA) {
            val chunk = WatchCommonFileTransfer.parseChunkDataPayload(packet.body)
            val pull = filePullState
            if (chunk != null && pull != null && chunk.fileId == pull.fileId) {
                pull.chunks.trySend(chunk)
            }
            return
        }
        val tlv = packet.tlv ?: return

        when {
            packet.serviceId == FileUpload.SERVICE_ID -> handleUpload(packet.commandId, tlv)
            packet.serviceId == P2P.SERVICE_ID -> {
                val parsed = P2P.parse(tlv)
                if (parsed == null) {
                    log(LogKind.INFO, "P2P RX cmd=0x%02X unparsed: ${tlv.describe()}".format(packet.commandId))
                } else {
                    if (parsed.kind != P2P.Kind.ACK) {
                        log(
                            LogKind.INFO,
                            "P2P RX kind=${parsed.kind} seq=${parsed.sequence} src=${parsed.source} dst=${parsed.destination} code=${parsed.code?.let { "0x%X".format(it) }} len=${parsed.data?.size ?: 0}"
                        )
                    } else if (parsed.code != 0xC9 && parsed.code != 0xCA && parsed.code != 0xCE) {
                        log(LogKind.INFO, "P2P RX ACK seq=${parsed.sequence} code=${parsed.code?.let { "0x%X".format(it) }}")
                    }
                    handleP2P(parsed)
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
                    onWatchFaceConfirmed?.invoke(fileName)
                }
            }
            packet.serviceId == WatchDeviceSettings.SERVICE_FIND_LOST && packet.commandId == WatchDeviceSettings.CMD_FIND_PHONE -> {
                val start = (tlv.intValue(0x01) ?: 1) != 0
                scope.launch {
                    sendFireAndForget(
                        WatchDeviceSettings.SERVICE_FIND_LOST,
                        WatchDeviceSettings.CMD_FIND_PHONE,
                        WatchDeviceSettings.ackTlv()
                    )
                }
                log(LogKind.INFO, if (start) "📱 Uhr sucht Telefon!" else "📱 Telefonsuche beendet")
                onFindPhoneRequest?.invoke(start)
            }
            packet.serviceId == WatchMusic.SERVICE_ID && packet.commandId == WatchMusic.CMD_STATUS -> {
                scope.launch {
                    sendFireAndForget(WatchMusic.SERVICE_ID, WatchMusic.CMD_STATUS, WatchMusic.ackTlv())
                }
                log(LogKind.INFO, "🎵 Musik-Screen auf Uhr geöffnet (0x25/0x01)")
                onMusicScreenOpened?.invoke()
            }
            packet.serviceId == WatchMusic.SERVICE_ID && packet.commandId == WatchMusic.CMD_CONTROL -> {
                val ctrl = WatchMusic.parseControl(tlv)
                scope.launch {
                    sendFireAndForget(WatchMusic.SERVICE_ID, WatchMusic.CMD_CONTROL, WatchMusic.ackTlv())
                }
                log(LogKind.INFO, "🎵 Musik-Steuerung von Uhr: ${ctrl.button?.labelDe ?: "Lautstärke ${ctrl.volume ?: "-"}"}")
                onMusicControl?.invoke(ctrl)
            }
            packet.serviceId == WatchMusic.SERVICE_ID && packet.commandId == WatchMusic.CMD_UPLOAD_INFO -> {
                WatchMusic.parseUploadInfoReq(tlv)?.let { req ->
                    log(LogKind.INFO, "🎵 Metadaten-Anfrage für #${req.index} (${req.fileName})")
                    onMusicUploadInfoRequested?.invoke(req)
                }
            }
            packet.serviceId == WatchMusic.SERVICE_ID && tlv.value(0x7F) == null -> {
                log(LogKind.INFO, "🎵 Musik 0x25/0x%02X RX: ${tlv.describe()}".format(packet.commandId))
            }
            packet.serviceId == WatchCommonFileTransfer.SERVICE_ID && packet.commandId == WatchCommonFileTransfer.CMD_DEVICE_STATUS -> {
                log(LogKind.INFO, "TruSleep: Gerätestatus empfangen; aktiver Dateiabruf bleibt bis zur vollständigen Länge offen")
            }
            packet.serviceId == WatchWeather.SERVICE_ID &&
                packet.commandId == WatchWeather.CMD_WATCH_PRESSURE_REQ &&
                tlv.value(0x7F) == null &&
                tlv.value(0x01) != null -> {
                log(LogKind.INFO, "⌚ Luftdruck-Anfrage von Uhr (0x0F/0x03)")
                scope.launch {
                    runCatching {
                        request(
                            WatchWeather.SERVICE_ID,
                            WatchWeather.CMD_WATCH_PRESSURE_REQ,
                            WatchWeather.buildAtmosphereTlv(lastPressureHpa),
                            label = "Luftdruck",
                            timeoutMs = 2_500L,
                            quiet = true
                        )
                    }
                }
            }
            packet.serviceId == WatchWeather.SERVICE_ID &&
                packet.commandId == WatchWeather.CMD_WATCH_WEATHER_REQ &&
                tlv.value(0x7F) == null -> {
                log(LogKind.INFO, "⌚ Wetter-Anfrage von Uhr (0x0F/0x04): ${tlv.describe()}")
                scope.launch {
                    sendFireAndForget(
                        WatchWeather.SERVICE_ID,
                        WatchWeather.CMD_WATCH_WEATHER_REQ,
                        WatchDeviceSettings.ackTlv()
                    )
                }
                val now = System.currentTimeMillis()
                if (now - lastWeatherReqMs >= 5_000L) {
                    lastWeatherReqMs = now
                    onWeatherRequested?.invoke()
                }
            }
            packet.serviceId == WatchWeather.SERVICE_ID &&
                packet.commandId == WatchWeather.CMD_UNIT_REQ &&
                tlv.value(0x7F) == null -> {
                log(LogKind.INFO, "⌚ Wetter-Einheit von Uhr angefordert (0x0F/0x05)")
                val now = System.currentTimeMillis()
                if (now - lastWeatherReqMs >= 5_000L) {
                    lastWeatherReqMs = now
                    onWeatherRequested?.invoke()
                }
            }
            packet.serviceId == WatchWeather.LOCATION_SERVICE_ID &&
                packet.commandId == WatchWeather.CMD_LOCATION_REQ &&
                tlv.value(0x7F) == null -> {
                log(LogKind.INFO, "⌚ Standort-/Wetter-Anfrage von Uhr (0x18/0x06): ${tlv.describe()}")
                val now = System.currentTimeMillis()
                if (now - lastWeatherReqMs >= 5_000L) {
                    lastWeatherReqMs = now
                    onWeatherRequested?.invoke()
                }
            }
            packet.serviceId == 0x09 && packet.commandId == 0x0F -> {
                onWatchActivitySignal?.invoke()
            }
            else -> {
                log(
                    LogKind.INFO,
                    "⌚ Unbehandelt 0x%02X/0x%02X: ${tlv.describe().take(180)}".format(packet.serviceId, packet.commandId)
                )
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
            currentCoroutineContext().ensureActive()
            val frames = buildFrames(serviceId, commandId, tlv, encrypted, sliced = false)
            for (frame in frames) writeFrame(frame)
        }.onFailure { err ->
            if (err is CancellationException) throw err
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
    ): HuaweiPacket = requestMutex.withLock {
        val frames = buildFrames(serviceId, commandId, tlv, encrypted, sliced)
        if (!quiet) {
            val total = frames.sumOf { it.size }
            log(LogKind.SENT, "$label ($total B${if (frames.size > 1) ", ${frames.size} Teile" else ""})")
        }
        val waiter = Waiter(serviceId = serviceId, commandId = commandId, deferred = CompletableDeferred())
        waiters.add(waiter)
        try {
            for (frame in frames) writeFrame(frame)
            return withTimeoutOrNull(timeoutMs) { waiter.deferred.await() }
                ?: throw HuaweiProtocolException("Zeitüberschreitung: $label")
        } finally {
            waiters.remove(waiter)
        }
    }

    suspend fun pair(watchKey: String, watchMac: String) {
        connectionEpoch++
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
        val parsed = WatchApps.installed(tlv)
        log(
            LogKind.INFO,
            "Installierte Apps 0x2A/0x03 raw: ${tlv.describe()} -> [${parsed.joinToString { "${it.packageName}@${it.version}" }}]"
        )
        return parsed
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
            if (message.kind == P2P.Kind.PING) {
                onAppPing?.invoke(message.source)
            } else if (message.kind == P2P.Kind.DATA && message.data != null) {
                if (message.source == "WatchWearEngineInner" || message.destination == "PhoneWearEngineInner") {
                    val txt = runCatching { message.data.toString(Charsets.UTF_8) }.getOrDefault("")
                    log(LogKind.SUCCESS, "WearEngine Inner RX (${message.source} -> ${message.destination}): $txt")
                } else {
                    onAppMessage?.invoke(message.source, message.data)
                }
            }
        }
    }

    suspend fun sendWearEngineHandshake() {
        val payload = """{"cmd": "handshake", "phoneCaps": [{"name": "HybridJsMini"}]}"""
        log(LogKind.INFO, "WearEngine Handshake 0x34/0x01 TX -> WatchWearEngineInner")
        val reply = runCatching {
            p2p(
                kind = P2P.Kind.DATA,
                source = "PhoneWearEngineInner",
                destination = "WatchWearEngineInner",
                sourceFingerprint = "PhoneWearEngineInner",
                destinationFingerprint = "WatchWearEngineInner",
                data = payload.toByteArray(Charsets.UTF_8),
                timeoutMs = 5_000L
            )
        }.onFailure { err ->
            log(LogKind.INFO, "WearEngine Handshake 0x34/0x01 fehlgeschlagen/Timeout: ${err.message}")
        }.getOrNull()
        if (reply != null) {
            log(
                LogKind.SUCCESS,
                "WearEngine Handshake 0x34/0x01 RX: kind=${reply.kind} seq=${reply.sequence} code=${reply.code?.let { "0x%X".format(it) }} data=${reply.data?.toString(Charsets.UTF_8)}"
            )
        }
    }

    suspend fun syncTime(): Boolean {
        val resp = runCatchingCancellable {
            request(
                WatchTimeSync.SERVICE_ID,
                WatchTimeSync.COMMAND_ID,
                WatchTimeSync.buildTlv(),
                label = "Uhrzeit-Sync",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendWatchNotification(
        title: String,
        text: String,
        appId: String? = null,
        sender: String = "BeyondGlance",
        vibrate: Boolean = true,
        timestampSec: Int = (System.currentTimeMillis() / 1000L).toInt()
    ): Pair<Int, Int> {
        val id = notificationIdSeq.updateAndGet { (it % 65000) + 1 }
        val msgType = WatchNotification.resolveMsgType(appId)
        val tlv = WatchNotification.request(
            id = id,
            title = title,
            sender = sender,
            text = text,
            appId = appId,
            vibrate = vibrate,
            timestampSec = timestampSec
        )
        runCatching {
            request(
                WatchNotification.SERVICE_ID,
                WatchNotification.COMMAND_ID,
                tlv,
                label = "Mitteilung (${appId ?: "system"} #$id)",
                sliced = true,
                timeoutMs = 5_000L
            )
        }
        return id to msgType
    }

    suspend fun dismissWatchNotification(id: Int, msgType: Int) {
        val tlv = WatchNotification.delete(id, msgType)
        runCatching {
            request(
                WatchNotification.SERVICE_ID,
                WatchNotification.DELETE_COMMAND_ID,
                tlv,
                label = "Mitteilung löschen (#$id)",
                timeoutMs = 4_000L,
                quiet = true
            )
        }
    }

    suspend fun consultWeatherCapabilities() {
        val svcResp = runCatching {
            request(
                0x01,
                0x02,
                HuaweiTLV().with(0x01, byteArrayOf(WatchWeather.SERVICE_ID.toByte(), P2P.SERVICE_ID.toByte(), 0x35)),
                label = "Service-Caps 0x01/0x02",
                timeoutMs = 3_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Caps 0x01/0x02 RX: code=${svcResp?.resultCode} tlv=${svcResp?.tlv?.describe()}")

        val cmdReqInner = HuaweiTLV()
            .with(0x02, byteArrayOf(WatchWeather.SERVICE_ID.toByte()))
            .with(0x03, byteArrayOf(0x01, 0x03, 0x05, 0x06, 0x07, 0x08, 0x0A, 0x0B, 0x0C))
            .serialize()
        val cmdResp = runCatching {
            request(
                0x01,
                0x03,
                HuaweiTLV().with(0x81, cmdReqInner),
                label = "Command-Caps 0x01/0x03 (0x0F)",
                timeoutMs = 3_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Caps 0x01/0x03 (0x0F) RX: code=${cmdResp?.resultCode} tlv=${cmdResp?.tlv?.describe()}")

        val p2pCmdInner = HuaweiTLV()
            .with(0x02, byteArrayOf(P2P.SERVICE_ID.toByte()))
            .with(0x03, byteArrayOf(P2P.COMMAND_ID.toByte()))
            .serialize()
        val p2pResp = runCatching {
            request(
                0x01,
                0x03,
                HuaweiTLV().with(0x81, p2pCmdInner),
                label = "Command-Caps 0x01/0x03 (0x34)",
                timeoutMs = 3_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Caps 0x01/0x03 (0x34) RX: code=${p2pResp?.resultCode} tlv=${p2pResp?.tlv?.describe()}")

        val monitorCmdInner = HuaweiTLV()
            .with(0x02, byteArrayOf(0x35))
            .with(0x03, byteArrayOf(0x01, 0x02, 0x03, 0x04))
            .serialize()
        val monitorResp = runCatching {
            request(
                0x01,
                0x03,
                HuaweiTLV().with(0x81, monitorCmdInner),
                label = "Command-Caps 0x01/0x03 (0x35)",
                timeoutMs = 3_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Caps 0x01/0x03 (0x35) RX: code=${monitorResp?.resultCode} tlv=${monitorResp?.tlv?.describe()}")

        val notifyResp = runCatching {
            request(
                WatchWeather.SERVICE_ID,
                0x09,
                WatchWeather.notifyCapabilityTlv(0x03),
                label = "Wetter-Phone-Caps (0x0F/0x09)",
                timeoutMs = 2_500L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Connect 0x0F/0x09=${notifyResp?.resultCode}")
    }

    suspend fun pushWeather(
        current: WatchWeather.CurrentWeatherPayload,
        forecast: List<WatchWeather.DailyForecastItem>,
        hourly: List<WatchWeather.HourlyForecastItem> = emptyList(),
        latitude: Double? = null,
        longitude: Double? = null
    ): WeatherPushResult = weatherMutex.withLock {
        lastPressureHpa = current.pressureHpa

        // 0. WeatherStart (0x0F/0x09 = 0x03) at the start of every weather sync (matches Gadgetbridge HuaweiWeatherManager)
        val startResp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                0x09,
                WatchWeather.notifyCapabilityTlv(0x03),
                label = "Wetter-Start (0x0F/0x09)",
                timeoutMs = 2_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x09=${startResp?.resultCode}")

        // 1. Push temperature unit (0x0F/0x05) before capability query, matching Huawei Health & Gadgetbridge
        val unitResp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                WatchWeather.CMD_UNIT_REQ,
                WatchWeather.weatherUnitTlv(current.temperatureUnit),
                label = "Wetter-Einheit (°C)",
                timeoutMs = 2_500L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x05=${unitResp?.resultCode}")

        // 2. Negotiate supported weather fields with the watch (oem.a -> 0x0F/0x02, oem.d -> 0x0F/0x06, oel.b -> 0x0F/0x0A)
        val c2Resp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                WatchWeather.CMD_WATCH_TEMP_FLAG,
                WatchWeather.queryConstraintTlv(),
                label = "Wetter-Capabilities (0x0F/0x02)",
                timeoutMs = 3_000L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x02 RX: ${c2Resp?.tlv?.describe()}")
        val baseByte = c2Resp?.tlv?.value(0x01)?.firstOrNull()?.toInt()?.and(0xFF)

        val c6Resp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                WatchWeather.CMD_WATCH_FORECAST_REQ,
                WatchWeather.queryConstraintTlv(),
                label = "Wetter-Capabilities-Erw. (0x0F/0x06)",
                timeoutMs = 2_500L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x06 RX: ${c6Resp?.tlv?.describe()}")
        val expandBytes = c6Resp?.tlv?.value(0x01)

        val c10Resp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                WatchWeather.CMD_ALTITUDE_REQ,
                WatchWeather.queryConstraintTlv(),
                label = "Wetter-Vorhersage-Caps (0x0F/0x0A)",
                timeoutMs = 2_500L,
                quiet = true
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x0A RX: ${c10Resp?.tlv?.describe()}")
        val futureByte = c10Resp?.tlv?.items?.lastOrNull { it.tag != 0x7F }?.value?.lastOrNull()?.toInt()?.and(0xFF)

        val constraint = WatchWeather.parseWeatherConstraint(baseByte, expandBytes, futureByte)

        // 3. Push current weather (0x0F/0x01) with negotiated constraint tags (0x85 low/high container)
        val curTlv = WatchWeather.buildCurrentWeatherTlv(current, constraint)
        log(LogKind.INFO, "Wetter 0x0F/0x01 TX: ${curTlv.serialize().toHexCompact()}")
        val curResp = runCatchingCancellable {
            request(
                WatchWeather.SERVICE_ID,
                WatchWeather.CMD_CURRENT,
                curTlv,
                label = "Wetter (${current.cityName}, ${current.currentTempC}°C)",
                sliced = true,
                timeoutMs = 6_000L
            )
        }.getOrNull()
        log(LogKind.INFO, "Wetter 0x0F/0x01 RX: code=${curResp?.resultCode} tlv=${curResp?.tlv?.describe()}")
        if (curResp == null) return WeatherPushResult(false, false)
        var gpsSent: Boolean? = null
        val currentSent = curResp.resultCode == HuaweiPacket.RESULT_SUCCESS

        // 3a. Send current GPS & time (0x18/0x07) right between 0x0F/0x01 and 0x0F/0x08
        // (matches Gadgetbridge SendGpsAndTimeToDeviceRequest & Huawei Health live trace)
        if (latitude != null && longitude != null && (latitude != 0.0 || longitude != 0.0)) {
            val gpsTlv = WatchWeather.buildCurrentGpsTlv(
                timestampSec = current.observationTimeSec - 60,
                latitude = latitude,
                longitude = longitude
            )
            val gpsResp = runCatchingCancellable {
                request(
                    WatchWeather.LOCATION_SERVICE_ID,
                    WatchWeather.CMD_CURRENT_GPS,
                    gpsTlv,
                    label = "Wetter-GPS (0x18/0x07)",
                    timeoutMs = 3_000L,
                    quiet = true
                )
            }.getOrNull()
            gpsSent = gpsResp?.resultCode == HuaweiPacket.RESULT_SUCCESS
            log(LogKind.INFO, "Wetter 0x18/0x07 RX: code=${gpsResp?.resultCode} tlv=${gpsResp?.tlv?.describe()}")
        }

        // 3b. Push future weather forecast (0x0F/0x08): 24h + 8 days (today + 7 days),
        // exact observationTime + 86400*i stride, sunrise/sunset clamped to UTC day bounds, moonPhase 1..8
        var forecastSent = false
        if (forecast.isNotEmpty() || hourly.isNotEmpty()) {
            val todayUtcStartSec = (current.observationTimeSec.toLong() / 86_400L) * 86_400L
            val tz = java.util.TimeZone.getDefault()
            val gbForecast = forecast.take(8).mapIndexed { idx, day ->
                val dayStart = todayUtcStartSec + idx * 86_400L
                val dayEnd = dayStart + 86_400L
                val srOffsetSec = tz.getOffset(day.sunriseSec.toLong() * 1000L) / 1000
                val ssOffsetSec = tz.getOffset(day.sunsetSec.toLong() * 1000L) / 1000
                val validSr = if (day.sunriseSec.toLong() in (dayStart + 1)..dayEnd) day.sunriseSec + srOffsetSec else 0
                val validSs = if (day.sunsetSec.toLong() in (dayStart + 1)..dayEnd) day.sunsetSec + ssOffsetSec else 0
                day.copy(
                    timestampSec = current.observationTimeSec + idx * 86_400,
                    sunriseSec = validSr,
                    sunsetSec = validSs
                )
            }
            gbForecast.firstOrNull()?.let { d0 ->
                log(LogKind.INFO, "Wetter 0x0F/0x08 Tag0: sr=${d0.sunriseSec} ss=${d0.sunsetSec} (local offset=${tz.getOffset(d0.timestampSec.toLong() * 1000L) / 1000}s)")
            }
            val forecastTlv = WatchWeather.buildForecastTlv(
                days = gbForecast,
                hours = hourly.take(24),
                includeSunriseSunset = constraint.sunriseSunsetSupport,
                includeMoonRiseSet = false,
                includeMoonPhase = constraint.moonPhaseSupport
            )
            if (forecastTlv.items.isNotEmpty()) {
                val resp = runCatchingCancellable {
                    request(
                        WatchWeather.SERVICE_ID,
                        WatchWeather.CMD_FORECAST,
                        forecastTlv,
                        label = "Wetter-Vorhersage (${hourly.take(24).size}h / ${gbForecast.size} Tage)",
                        sliced = true,
                        timeoutMs = 5_000L
                    )
                }.getOrNull()
                log(LogKind.INFO, "Wetter 0x0F/0x08 RX: code=${resp?.resultCode}")
                forecastSent = resp?.resultCode == HuaweiPacket.RESULT_SUCCESS
            }
        }

        // Huawei Health (oeq.a) sends 0x0F/0x01 + 0x0F/0x08 only on success; 0x0F/0x0C is only for server errors (oeq.d).
        WeatherPushResult(currentSent, forecastSent, gpsSent)
    }

    suspend fun fetchTodayHealth(): WatchHealth.WatchHealthSnapshot? {
        val resp = runCatchingCancellable {
            request(
                WatchHealth.SERVICE_ID,
                WatchHealth.CMD_TODAY_TOTAL,
                WatchHealth.todayTotalsRequest(),
                label = "Health-Tageswerte",
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return null
        val tlv = resp.tlv ?: return null
        log(LogKind.INFO, "Health 0x07/0x03 RX: ${tlv.describe()}")
        if (resp.resultCode != null && resp.resultCode != HuaweiPacket.RESULT_SUCCESS) return null
        return WatchHealth.parseTodayTotals(tlv).takeIf {
            it.reported.isNotEmpty() || it.heartRateBpm > 0 || it.sleepMinutes > 0
        }
    }

    /**
     * Fetches multi-day sample frames (`0x07/0x0A..0x0B`) and status/sleep frames (`0x07/0x0C..0x0D`)
     * for the last [days] days.
     */
    suspend fun fetchHistoricalHealth(days: Int = 7): List<WatchHealth.DailyHealthSummary> =
        fetchHistoricalHealthDetailed(days).daily

    suspend fun fetchHistoricalHealthDetailed(days: Int = 7): HistoricalHealthResult {
        val endSec = (System.currentTimeMillis() / 1000L).toInt()
        val startSec = (endSec - days.coerceIn(1, 30) * 86_400).coerceAtLeast(1)

        var samplesComplete = true
        var statusesComplete = true
        val samples = mutableListOf<WatchHealth.SamplePoint>()
        val sampleCountResp = runCatchingCancellable {
            request(
                WatchHealth.SERVICE_ID,
                WatchHealth.CMD_SAMPLE_COUNT,
                WatchHealth.sampleFrameCountRequest(startSec, endSec),
                label = "Health-Verlauf (Sample-Anzahl)",
                timeoutMs = 6_000L
            )
        }.getOrNull()
        val sampleCount = sampleCountResp?.tlv?.let { WatchHealth.parseFrameCount(it) } ?: 0
        log(LogKind.INFO, "Health 0x07/0x0A RX: count=$sampleCount tlv=${sampleCountResp?.tlv?.describe()}")
        val sampleStartIdx = (sampleCount - 128).coerceAtLeast(0)
        for (idx in sampleStartIdx until sampleCount) {
            val frameResp = runCatchingCancellable {
                request(
                    WatchHealth.SERVICE_ID,
                    WatchHealth.CMD_SAMPLE_FRAME,
                    WatchHealth.frameIndexRequest(idx),
                    label = "Health-Sample-Frame #$idx",
                    timeoutMs = 6_000L
                )
            }.getOrNull()
            if (idx == sampleStartIdx || idx == sampleCount - 1) {
                log(LogKind.INFO, "Health 0x07/0x0B #$idx RX: ${frameResp?.tlv?.describe()?.take(200)}")
            }
            val frame = frameResp?.tlv
            if (frame == null || (frameResp.resultCode != null && frameResp.resultCode != HuaweiPacket.RESULT_SUCCESS)) {
                samplesComplete = false
                break
            }
            samples.addAll(WatchHealth.parseSampleFrame(frame))
        }

        val statuses = mutableListOf<WatchHealth.StatusSegment>()
        val statusCountResp = runCatchingCancellable {
            request(
                WatchHealth.SERVICE_ID,
                WatchHealth.CMD_STATUS_COUNT,
                WatchHealth.statusFrameCountRequest(startSec, endSec),
                label = "Health-Verlauf (Status/Schlaf-Anzahl)",
                timeoutMs = 6_000L
            )
        }.getOrNull()
        val statusCount = statusCountResp?.tlv?.let { WatchHealth.parseFrameCount(it) } ?: 0
        log(LogKind.INFO, "Health 0x07/0x0C RX: count=$statusCount tlv=${statusCountResp?.tlv?.describe()}")
        val statusStartIdx = (statusCount - 128).coerceAtLeast(0)
        for (idx in statusStartIdx until statusCount) {
            val frameResp = runCatchingCancellable {
                request(
                    WatchHealth.SERVICE_ID,
                    WatchHealth.CMD_STATUS_FRAME,
                    WatchHealth.frameIndexRequest(idx),
                    label = "Health-Status-Frame #$idx",
                    timeoutMs = 6_000L
                )
            }.getOrNull()
            if (idx == statusStartIdx || idx == statusCount - 1) {
                log(LogKind.INFO, "Health 0x07/0x0D #$idx RX: ${frameResp?.tlv?.describe()?.take(200)}")
            }
            val frame = frameResp?.tlv
            if (frame == null || (frameResp.resultCode != null && frameResp.resultCode != HuaweiPacket.RESULT_SUCCESS)) {
                statusesComplete = false
                break
            }
            statuses.addAll(WatchHealth.parseStatusFrame(frame))
        }

        if (!samplesComplete) samples.clear()
        if (!statusesComplete) statuses.clear()
        log(LogKind.INFO, "Health parsed: samples=${samples.size} (types=${samples.map { it.type }.distinct()}), statuses=${statuses.size} (types=${statuses.map { it.type }.distinct()})")
        return HistoricalHealthResult(
            daily = WatchHealth.aggregateHistory(samples, statuses),
            statusSegments = statuses,
            samples = samples
        )
    }

    suspend fun setCoreSleepEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchHealth.SERVICE_ID,
                WatchHealth.CMD_CORE_SLEEP_SWITCH,
                WatchHealth.coreSleepSwitchTlv(enabled),
                label = "TruSleep ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setContinuousHrEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchHealth.SERVICE_ID,
                WatchHealth.CMD_CONTINUOUS_HR_SWITCH,
                WatchHealth.continuousHrSwitchTlv(enabled),
                label = "24h-Puls ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setSpo2AutoEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_SPO2_AUTO,
                WatchDeviceSettings.CMD_SPO2_AUTO,
                WatchDeviceSettings.switchTlv(enabled),
                label = "Auto-SpO2 ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        log(LogKind.INFO, "Auto-SpO2 0x07/0x24 RX: result=${resp.resultCode} ${resp.tlv?.describe()?.take(120) ?: ""}")
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setStressAutoEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_STRESS_AUTO,
                WatchDeviceSettings.CMD_STRESS_AUTO,
                WatchDeviceSettings.switchTlv(enabled),
                label = "Auto-Stress ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        log(LogKind.INFO, "Auto-Stress 0x20/0x06 RX: result=${resp.resultCode} ${resp.tlv?.describe()?.take(120) ?: ""}")
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendFindWatch(start: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_FIND_LOST,
                WatchDeviceSettings.CMD_FIND_WATCH,
                WatchDeviceSettings.switchTlv(start),
                label = if (start) "Uhr suchen (Klingeln EIN)" else "Uhr suchen (AUS)",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendAlarms(alarms: List<WatchAlarms.AlarmEntry>): Boolean {
        val resp = runCatching {
            request(
                WatchAlarms.SERVICE_ID,
                WatchAlarms.CMD_SET_EVENT_ALARM,
                WatchAlarms.encodeEventAlarms(alarms),
                label = "Wecker sync (${alarms.size} Einträge)",
                sliced = true,
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendContacts(contacts: List<WatchContacts.ContactEntry>): Boolean {
        val resp = runCatching {
            request(
                WatchContacts.SERVICE_ID,
                WatchContacts.CMD_SET_CONTACTS,
                WatchContacts.encodeContacts(contacts),
                label = "Favoriten-Kontakte (${contacts.size})",
                sliced = true,
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendDndConfig(
        enabled: Boolean,
        allDay: Boolean,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int
    ): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_DND,
                WatchDeviceSettings.CMD_DND,
                WatchDeviceSettings.dndTlv(enabled, allDay, startHour, startMin, endHour, endMin),
                label = "Nicht stören ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setRaiseToWakeEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_RAISE_TO_WAKE,
                WatchDeviceSettings.CMD_RAISE_TO_WAKE,
                WatchDeviceSettings.switchTlv(enabled),
                label = "Handgelenk heben ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setSedentaryReminderEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_SEDENTARY,
                WatchDeviceSettings.CMD_SEDENTARY,
                WatchDeviceSettings.switchTlv(enabled),
                label = "Bewegungserinnerung ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun setBtLostAlertEnabled(enabled: Boolean): Boolean {
        val resp = runCatching {
            request(
                WatchDeviceSettings.SERVICE_FIND_LOST,
                WatchDeviceSettings.CMD_BT_LOST,
                WatchDeviceSettings.switchTlv(enabled),
                label = "BT-Trennungsalarm ${if (enabled) "EIN" else "AUS"}",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun fetchStressHistory(days: Int = 7): List<WatchStress.StressReading> {
        val endSec = (System.currentTimeMillis() / 1000L).toInt()
        val startSec = (endSec - days.coerceIn(1, 30) * 86_400).coerceAtLeast(1)
        val countResp = runCatchingCancellable {
            request(
                WatchStress.SERVICE_ID,
                WatchStress.CMD_FRAME_LIST,
                WatchStress.frameListRequest(startSec, endSec),
                label = "Stress-Verlauf (Index)",
                timeoutMs = 5_000L
            )
        }.getOrNull()
        if (!isPaired) return emptyList()
        val tlv = countResp?.tlv
        if (tlv != null) log(LogKind.INFO, "Stress 0x20/0x01 RX: ${tlv.describe().take(200)}")
        val (count, explicitIndices) = tlv?.let(WatchStress::parseFrameIndices) ?: (0 to emptyList())
        val indices = if (explicitIndices.isNotEmpty()) explicitIndices.take(32) else (0 until count.coerceAtMost(32)).toList()
        val out = mutableListOf<WatchStress.StressReading>()
        for (idx in indices) {
            val detail = runCatchingCancellable {
                request(
                    WatchStress.SERVICE_ID,
                    WatchStress.CMD_FRAME_DETAIL,
                    WatchStress.frameDetailRequest(idx),
                    label = "Stress-Frame #$idx",
                    timeoutMs = 5_000L
                )
            }.getOrNull()?.tlv ?: continue
            if (idx == indices.firstOrNull()) {
                log(LogKind.INFO, "Stress 0x20/0x02 #$idx RX: ${detail.describe().take(200)}")
            }
            out.addAll(WatchStress.parseFrameDetail(detail))
        }
        if (out.isEmpty() && isPaired) {
            val rriBin = pullPeriodRriBin(days = days)
            if (rriBin.isNotEmpty()) {
                val rriReadings = WatchStress.parsePeriodRriBin(rriBin)
                log(LogKind.INFO, "Stress 0x2C/16 (rrisqi_data.bin): ${rriBin.size} B -> ${rriReadings.size} Werte")
                out.addAll(rriReadings)
            }
        }
        return out.sortedBy { it.timestampSec }
    }

    suspend fun fetchWorkouts(days: Int = 14): List<WatchWorkouts.ParsedWorkout> {
        val endSec = (System.currentTimeMillis() / 1000L).toInt()
        val startSec = (endSec - days.coerceIn(1, 60) * 86_400).coerceAtLeast(1)
        val listResp = runCatchingCancellable {
            request(
                WatchWorkouts.SERVICE_ID,
                WatchWorkouts.CMD_RECORD_LIST,
                WatchWorkouts.workoutListRequest(startSec, endSec),
                label = "Trainingsliste (0x17/0x07)",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return emptyList()
        val ids = listResp.tlv?.let { WatchWorkouts.parseWorkoutRecordIds(it) }.orEmpty()
        val out = mutableListOf<WatchWorkouts.ParsedWorkout>()
        for (id in ids.distinct()) {
            if (!isPaired) break
            val statTlv = runCatchingCancellable {
                request(
                    WatchWorkouts.SERVICE_ID,
                    WatchWorkouts.CMD_RECORD_STATISTIC,
                    WatchWorkouts.workoutStatisticRequest(id),
                    label = "Training #$id",
                    timeoutMs = 5_000L
                )
            }.getOrNull()?.tlv ?: continue
            WatchWorkouts.parseWorkoutStatistic(statTlv, id)?.takeIf { it.recordId == id && it.startTimeSec > 0 }?.let { out.add(it) }
        }
        val missing = ids.distinct().size - out.size
        if (missing > 0) log(LogKind.INFO, "$missing Trainingsdetails fehlen. Erneuter Abruf beim nächsten Sync.")
        return out.sortedByDescending { it.startTimeSec }
    }

    suspend fun pullTruSleepStateBin(days: Int = 2): ByteArray =
        pullCommonFile(
            fileName = WatchCommonFileTransfer.FILE_SLEEP_STATE_BIN,
            fileType = WatchCommonFileTransfer.FILE_TYPE_SLEEP_STATE,
            days = days
        )

    suspend fun pullTruSleepDataBin(days: Int = 2): ByteArray =
        pullCommonFile(
            fileName = WatchCommonFileTransfer.FILE_SLEEP_DATA_BIN,
            fileType = WatchCommonFileTransfer.FILE_TYPE_SLEEP_DATA,
            days = days
        )

    suspend fun pullPeriodRriBin(days: Int = 7): ByteArray =
        pullCommonFile(
            fileName = WatchCommonFileTransfer.FILE_RRISQI_DATA_BIN,
            fileType = WatchCommonFileTransfer.FILE_TYPE_RRISQI_DATA,
            days = days
        )

    private suspend fun pullCommonFile(fileName: String, fileType: Int, days: Int = 2): ByteArray = filePullMutex.withLock {
        val endSec = (System.currentTimeMillis() / 1000L).toInt()
        val startSec = (endSec - days.coerceIn(1, 7) * 86_400).coerceAtLeast(1)
        return runCatchingCancellable {
            val reqResp = request(
                WatchCommonFileTransfer.SERVICE_ID,
                WatchCommonFileTransfer.CMD_REQUEST_FILE,
                WatchCommonFileTransfer.requestFileTlv(fileName, fileType, startSec, endSec),
                label = "TruSleep-Datei anfordern ($fileName)",
                timeoutMs = 4_000L
            )
            val reqTlv = reqResp.tlv ?: return@runCatchingCancellable ByteArray(0)
            log(LogKind.INFO, "TruSleep 0x2C/0x01 ($fileName) RX: ${reqTlv.describe()}")
            val errCode = reqTlv.intValue(0x7F)
            if (errCode != null && errCode != HuaweiPacket.RESULT_SUCCESS) return@runCatchingCancellable ByteArray(0)
            val fileId = reqTlv.intValue(0x03) ?: reqTlv.intValue(0x01) ?: return@runCatchingCancellable ByteArray(0)
            val fileSize = reqTlv.intValue(0x04) ?: 0
            if (fileSize !in 1..16_777_216 || reqTlv.intValue(0x02)?.let { it != fileType } == true) return@runCatchingCancellable ByteArray(0)

            val consultResp = request(
                WatchCommonFileTransfer.SERVICE_ID,
                WatchCommonFileTransfer.CMD_FILE_CONSULT,
                WatchCommonFileTransfer.requestParamsTlv(fileId),
                label = "TruSleep-Dateiparameter ($fileName)",
                timeoutMs = 4_000L
            )
            log(LogKind.INFO, "TruSleep 0x2C/0x03 ($fileName) RX: ${consultResp.tlv?.describe()}")
            val params = consultResp.tlv?.let { WatchCommonFileTransfer.parseFileConsultResponse(it) }
                ?: return@runCatchingCancellable ByteArray(0)

            require(params.fileId == fileId && params.unitSize > 0 && params.maxApply > 0)
            val step = minOf(params.unitSize, params.maxApply)
            val pull = FilePullState(fileId)
            val pulled = ByteArray(fileSize)
            filePullState = pull
            try {
                var offset = 0
                while (offset < fileSize) {
                    val length = minOf(step, fileSize - offset)
                    var attempts = 0
                    do {
                        check(++attempts <= 3) { "Block fehlt bei $offset" }
                        check(isPaired && filePullState === pull)
                        sendFireAndForget(
                            WatchCommonFileTransfer.SERVICE_ID,
                            WatchCommonFileTransfer.CMD_REQUEST_CHUNK,
                            WatchCommonFileTransfer.requestChunkTlv(fileId, offset, length)
                        )
                        val accepted = withTimeoutOrNull(3_000L) {
                            var found = false
                            while (!found) {
                                val chunk = pull.chunks.receive()
                                val start = chunk.offset
                                val bytes = chunk.payload
                                require(chunk.psn == 0 && start in 0 until fileSize && bytes.isNotEmpty())
                                when {
                                    start < offset -> require(start % step == 0 && bytes.size == step &&
                                        bytes.indices.all { pulled[start + it] == bytes[it] }) {
                                        "Widersprüchliche Wiederholung bei $start"
                                    }
                                    start > offset -> return@withTimeoutOrNull false
                                    else -> {
                                        require(bytes.size == length) { "Ungültige Blocklänge bei $offset" }
                                        bytes.copyInto(pulled, offset)
                                        found = true
                                    }
                                }
                            }
                            true
                        }
                    } while (accepted != true)
                    offset += length
                }
                sendFireAndForget(
                    WatchCommonFileTransfer.SERVICE_ID,
                    WatchCommonFileTransfer.CMD_DEVICE_STATUS,
                    WatchCommonFileTransfer.transferCompleteTlv(fileId, 1),
                    encrypted = true
                )
                pulled
            } finally {
                if (filePullState === pull) filePullState = null
            }
        }.onFailure { err ->
            if (err is CancellationException) throw err
            log(LogKind.INFO, "TruSleep $fileName Abruf: ${err.message}")
        }.getOrDefault(ByteArray(0))
    }

    suspend fun listWatchFaces(): List<WatchFaceService.InstalledFace> {
        val listResp = runCatching {
            request(
                WatchFaceService.SERVICE_ID,
                WatchFaceService.LIST_COMMAND,
                WatchFaceService.listRequest(),
                label = "Watchface-Liste (0x27/0x02)",
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return emptyList()
        val raw = listResp.tlv?.let { WatchFaceService.parseList(it) }.orEmpty()
        if (raw.isEmpty()) return emptyList()
        val namesMap = runCatching {
            val nameResp = request(
                WatchFaceService.SERVICE_ID,
                WatchFaceService.NAME_COMMAND,
                WatchFaceService.nameRequest(raw),
                label = "Watchface-Namen (0x27/0x06)",
                sliced = true,
                timeoutMs = 5_000L
            )
            nameResp.tlv?.let { WatchFaceService.parseNames(it) }.orEmpty()
        }.getOrDefault(emptyMap())
        return raw.map { face ->
            val title = namesMap[face.name]
            if (title.isNullOrBlank()) face else face.copy(title = title)
        }
    }

    suspend fun activateWatchFace(fileName: String): Boolean {
        val resp = runCatching {
            request(
                WatchFaceService.SERVICE_ID,
                WatchFaceService.OPERATION_COMMAND,
                WatchFaceService.operation(fileName, WatchFaceService.OP_ACTIVATE),
                label = "Watchface aktivieren ($fileName)",
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun deleteWatchFace(fileName: String): Boolean {
        val resp = runCatching {
            request(
                WatchFaceService.SERVICE_ID,
                WatchFaceService.OPERATION_COMMAND,
                WatchFaceService.operation(fileName, WatchFaceService.OP_DELETE),
                label = "Watchface löschen ($fileName)",
                timeoutMs = 6_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun sendMusicInfo(artist: String, title: String, playing: Boolean, volume: Int, maxVolume: Int): Boolean {
        val resp = runCatching {
            request(
                WatchMusic.SERVICE_ID,
                WatchMusic.CMD_INFO,
                WatchMusic.infoTlv(artist, title, playing, volume, maxVolume),
                label = "Musik-Status ($title)",
                sliced = true,
                timeoutMs = 4_000L
            )
        }.getOrNull() ?: return false
        return resp.resultCode == null || resp.resultCode == HuaweiPacket.RESULT_SUCCESS
    }

    suspend fun queryMusicStorage(): WatchMusic.MusicStorage? {
        val resp = runCatching {
            request(
                WatchMusic.SERVICE_ID,
                WatchMusic.CMD_STORAGE,
                WatchMusic.storageRequestTlv(),
                label = "Musikspeicher abfragen (0x25/0x04)",
                timeoutMs = 5_000L
            )
        }.getOrNull() ?: return null
        return resp.tlv?.let { WatchMusic.parseStorage(it) }
    }

    suspend fun replyMusicUploadInfo(index: Int, title: String, artist: String) {
        runCatching {
            sendFireAndForget(
                WatchMusic.SERVICE_ID,
                WatchMusic.CMD_UPLOAD_INFO,
                WatchMusic.uploadInfoReplyTlv(index, title, artist)
            )
        }
    }

    suspend fun uploadMusicFile(data: ByteArray, fileName: String, progress: (Double) -> Unit) {
        uploadFile(data, fileName, FileUpload.FileType.MUSIC, progress = progress)
    }
}

internal suspend fun <T> runCatchingCancellable(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (error: Throwable) {
    Result.failure(error)
}
