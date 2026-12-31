package de.rapsland.huaweiwatch.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.SystemClock
import android.os.ParcelUuid
import android.util.Log
import de.rapsland.huaweiwatch.data.DailyHealthRecord
import de.rapsland.huaweiwatch.data.FavoriteContact
import de.rapsland.huaweiwatch.data.HealthSummarySnapshot
import de.rapsland.huaweiwatch.data.HeartRatePointSnapshot
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.data.SecurePrefs
import de.rapsland.huaweiwatch.data.SleepNapSnapshot
import de.rapsland.huaweiwatch.data.SleepSegmentSnapshot
import de.rapsland.huaweiwatch.data.StressPointSnapshot
import de.rapsland.huaweiwatch.data.WatchAlarmItem
import de.rapsland.huaweiwatch.data.WorkoutSummaryRecord
import de.rapsland.huaweiwatch.protocol.FileUpload
import de.rapsland.huaweiwatch.protocol.HuaweiPacketParser
import de.rapsland.huaweiwatch.protocol.HuaweiUUID
import de.rapsland.huaweiwatch.protocol.LogKind
import de.rapsland.huaweiwatch.protocol.P2P
import de.rapsland.huaweiwatch.protocol.PairingMethod
import de.rapsland.huaweiwatch.protocol.PairingStage
import de.rapsland.huaweiwatch.protocol.ParseResult
import de.rapsland.huaweiwatch.protocol.ParsedWatchBin
import de.rapsland.huaweiwatch.protocol.TruSleepAnalyzer
import de.rapsland.huaweiwatch.protocol.WatchAlarms
import de.rapsland.huaweiwatch.protocol.WatchApps
import de.rapsland.huaweiwatch.protocol.WatchBinParser
import de.rapsland.huaweiwatch.protocol.WatchContacts
import de.rapsland.huaweiwatch.protocol.WatchFaceService
import de.rapsland.huaweiwatch.protocol.WatchHealth
import de.rapsland.huaweiwatch.protocol.WatchMusic
import de.rapsland.huaweiwatch.protocol.WatchNotification
import de.rapsland.huaweiwatch.protocol.WatchWorkouts
import de.rapsland.huaweiwatch.service.PhoneRinger
import de.rapsland.huaweiwatch.service.WatchNotificationListenerService
import de.rapsland.huaweiwatch.service.WeatherProvider
import de.rapsland.huaweiwatch.ui.resolveStrings
import kotlin.math.roundToInt
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class DiscoveredWatch(
    val name: String,
    val address: String,
    val rssi: Int?,
    val isBonded: Boolean,
    val device: BluetoothDevice
)

data class LogLine(
    val timestamp: String,
    val kind: LogKind,
    val text: String
)

data class BleUiState(
    val bluetoothEnabled: Boolean = false,
    val isScanning: Boolean = false,
    val isConnecting: Boolean = false,
    val isPaired: Boolean = false,
    val pairingStage: PairingStage = PairingStage.NONE,
    val pairingMethod: PairingMethod = PairingMethod.AUTOMATIC,
    val detectedMethod: PairingMethod? = null,
    val connectedName: String? = null,
    val connectedAddress: String? = null,
    val watchUdid: String? = null,
    val batteryLevel: Int? = null,
    val watchInfoLines: List<String> = emptyList(),
    val appPlatformText: String = "",
    val installedApps: List<WatchApps.InstalledApp> = emptyList(),
    val uploadProgress: Double? = null,
    val installStatusText: String = "",
    val bundledApp: ParsedWatchBin? = null,
    val bundledApps: List<ParsedWatchBin> = emptyList(),
    val selectedApp: ParsedWatchBin? = null,
    val installedWatchFaces: List<WatchFaceService.InstalledFace> = emptyList(),
    val bundledWatchFaces: List<String> = emptyList(),
    val musicStorage: WatchMusic.MusicStorage? = null,
    val activeMediaTitle: String = "",
    val activeMediaArtist: String = "",
    val activeMediaPlaying: Boolean = false,
    val musicUploadCount: Int = 0,
    val devices: List<DiscoveredWatch> = emptyList(),
    val logs: List<LogLine> = emptyList()
)

@SuppressLint("MissingPermission")
class HuaweiBleManager(
    private val context: Context,
    private val hubStore: HubStore,
    securePrefs: SecurePrefs
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var lastFullHealthSyncMs: Long = 0L
    private var lastHealthRefreshStartedMs: Long = 0L

    private val writeMutex = Mutex()
    private val p2pMutex = Mutex()
    private val healthLock = Any()
    private var healthJob: Job? = null
    private var fullRequested = false
    private val weatherSyncMutex = Mutex()
    private var presenceJob: Job? = null
    private var watchActivityProbeJob: Job? = null
    private var periodicRefreshJob: Job? = null
    private var reconnectJob: Job? = null
    @Volatile private var marstekWasOpenOnWatch = false
    @Volatile private var lastMarstekOpenSyncMs = 0L
    @Volatile private var pendingMarstekWakeUntilMs = 0L
    @Volatile private var libreWasOpenOnWatch = false
    @Volatile private var lastLibreOpenSyncMs = 0L
    @Volatile private var lastActivitySignalMs = 0L
    private val parser = HuaweiPacketParser()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)

    private val watchAppsPrefs = context.getSharedPreferences("watch_apps_state", Context.MODE_PRIVATE)
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _uiState = MutableStateFlow(BleUiState(bluetoothEnabled = adapter?.isEnabled == true))
    val uiState: StateFlow<BleUiState> = _uiState.asStateFlow()

    @Volatile private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    @Volatile private var rfcommSocket: BluetoothSocket? = null
    private var rfcommReadJob: Job? = null
    private var connectJob: Job? = null
    private var negotiatedMtu = 185
    private var writeDeferred: CompletableDeferred<Boolean>? = null
    private var descriptorDeferred: CompletableDeferred<Boolean>? = null
    private var lastWatchAppContactMs = 0L
    private val lastWatchAppContactByPkg = ConcurrentHashMap<String, Long>()
    private val lastWatchPushSentMsByPkg = ConcurrentHashMap<String, Long>()
    private val p2pConfirmedPackages = ConcurrentHashMap.newKeySet<String>()
    private val installedVersionByPkg = ConcurrentHashMap<String, String>()
    private val pendingInstallVersionByPkg = ConcurrentHashMap<String, String>()
    @Volatile private var autoConnectPending = false
    @Volatile private var autoConnectTargetAddress: String? = null
    @Volatile private var manualReleaseForHuaweiHealth = false

    private val knownFingerprints = mutableMapOf<String, String>()
    private val uploadedMusicMeta = ConcurrentHashMap<String, Pair<String, String>>()
    @Volatile private var lastUploadedMusicMeta: Pair<String, String>? = null

    val session: HuaweiSession = HuaweiSession(
        securePrefs = securePrefs,
        writeFrame = { frame -> writeCharacteristicSequential(frame) },
        maxWriteLength = { (negotiatedMtu - 3).coerceIn(20, 244) },
        log = { kind, msg -> appendLog(kind, msg) }
    )

    init {
        session.onPairingStage = { stage ->
            _uiState.value = _uiState.value.copy(pairingStage = stage)
        }
        session.onPairingMethodDetected = { method ->
            _uiState.value = _uiState.value.copy(detectedMethod = method)
        }
        session.onWatchUdidDetected = { udid ->
            _uiState.value = _uiState.value.copy(watchUdid = udid)
            Log.i(CLI_TAG, "WATCH_UDID=$udid")
        }
        session.onAppInstallStatus = { status, pkg ->
            val resolvedPkg = resolveFullWatchPackageName(pkg)
            val msg = WatchApps.describeStatus(status)
            val detail = if (status == 106) {
                "$msg ($resolvedPkg) — Hinweis: GT 2 Pro lehnt Remote-Löschen bei Paketnamen >30 Zeichen oder laufender App ab"
            } else {
                "$msg ($resolvedPkg)"
            }
            _uiState.value = _uiState.value.copy(
                installStatusText = detail,
                uploadProgress = if (status in listOf(102, 103, 105, 106)) null else _uiState.value.uploadProgress
            )
            if (status == 102) {
                val targetPkg = if (resolvedPkg.isNotEmpty()) {
                    resolvedPkg
                } else if (pendingInstallVersionByPkg.size == 1) {
                    pendingInstallVersionByPkg.keys.first()
                } else {
                    ""
                }
                val installedVer = if (targetPkg.isNotEmpty()) {
                    pendingInstallVersionByPkg.remove(targetPkg)
                } else {
                    null
                }
                if (targetPkg.isNotEmpty()) {
                    markWatchAppConfirmedInstalled(targetPkg, installedVer)
                }
                scope.launch { refreshInstalledApps() }
            } else if (status == 105) {
                markWatchAppRemoved(resolvedPkg)
                scope.launch { refreshInstalledApps() }
            }
        }
        session.onAppMessage = { sourcePkg, data ->
            handleWatchP2pMessage(sourcePkg, data)
        }
        session.onAppPing = { sourcePkg ->
            handleWatchP2pPing(sourcePkg)
        }
        session.onWeatherRequested = {
            refreshAndPushWeather()
        }
        session.onFindPhoneRequest = { start ->
            if (start) startPhoneRinging() else stopPhoneRinging()
        }
        session.onMusicScreenOpened = {
            pushActiveMediaToWatch()
        }
        session.onMusicControl = { ctrl ->
            handleMusicControlFromWatch(ctrl)
        }
        session.onMusicUploadInfoRequested = { req ->
            handleMusicUploadInfoReq(req)
        }
        session.onWatchFaceConfirmed = { _ ->
            refreshInstalledWatchFaces()
        }
        session.onWatchActivitySignal = {
            onWatchActivityDetected()
        }
        loadBundledWatchApp()
        loadBundledWatchFaces()
        loadConfirmedInstalledAppsFromPrefs()
        refreshBondedDevices()
        registerBluetoothReceivers()
    }

    private fun registerBluetoothReceivers() {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    BluetoothAdapter.ACTION_STATE_CHANGED -> {
                        val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                        refreshBluetoothState()
                        if (state == BluetoothAdapter.STATE_ON &&
                            hubStore.state.value.autoReconnectEnabled &&
                            !manualReleaseForHuaweiHealth &&
                            !session.isPaired
                        ) {
                            appendLog(LogKind.INFO, "Bluetooth aktiv — starte Auto-Reconnect")
                            scheduleAutoReconnect()
                        }
                    }
                    BluetoothDevice.ACTION_ACL_CONNECTED -> {
                        val dev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        } else {
                            @Suppress("DEPRECATION")
                            intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                        }
                        val lastAddr = hubStore.state.value.lastWatchAddress
                        if (dev != null &&
                            lastAddr.isNotBlank() &&
                            dev.address.equals(lastAddr, ignoreCase = true) &&
                            hubStore.state.value.autoReconnectEnabled &&
                            !manualReleaseForHuaweiHealth &&
                            !session.isPaired &&
                            !_uiState.value.isConnecting
                        ) {
                            appendLog(LogKind.INFO, "Watch in Reichweite (ACL) — verbinde…")
                            connectLastWatchIfPossible()
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(receiver, filter)
            }
        }
    }

    fun loadBundledWatchApp() {
        runCatching {
            val names = context.assets.list("")
                .orEmpty()
                .filter { it.endsWith(".bin", ignoreCase = true) }
                .sorted()
            val parsedList = names.mapNotNull { binName ->
                runCatching {
                    val bytes = context.assets.open(binName).use { it.readBytes() }
                    WatchBinParser.parseBin(bytes, binName)
                }.getOrNull()
            }
            for (parsed in parsedList) {
                parsed.fingerprint?.let { knownFingerprints[parsed.packageName] = it }
                appendLog(LogKind.INFO, "Gebündelte Watch-App geladen: ${parsed.appName} (${parsed.packageName})")
            }
            val primary = parsedList.firstOrNull { it.packageName == WatchBinParser.DEFAULT_WATCH_PACKAGE }
                ?: parsedList.firstOrNull()
            _uiState.value = _uiState.value.copy(
                bundledApp = primary,
                bundledApps = parsedList,
                selectedApp = _uiState.value.selectedApp ?: primary
            )
        }
    }

    fun loadBundledWatchFaces() {
        runCatching {
            val faces = context.assets.list("watchfaces")
                .orEmpty()
                .filter { it.endsWith(".hwt", ignoreCase = true) }
                .sorted()
            _uiState.value = _uiState.value.copy(bundledWatchFaces = faces)
        }
    }

    fun selectImportedBin(bytes: ByteArray, fileName: String): ParsedWatchBin? {
        val parsed = WatchBinParser.parseBin(bytes, fileName)
        if (parsed != null) {
            parsed.fingerprint?.let { knownFingerprints[parsed.packageName] = it }
            _uiState.value = _uiState.value.copy(selectedApp = parsed)
            appendLog(LogKind.SUCCESS, "Watch-App gewählt: ${parsed.appName} (${parsed.packageName}, signiert=${parsed.isSigned})")
        } else {
            appendLog(LogKind.ERROR, "Datei ist keine gültige OpenHarmony .bin Watch-App: $fileName")
        }
        return parsed
    }

    fun setPairingMethod(method: PairingMethod) {
        session.pairingMethod = method
        _uiState.value = _uiState.value.copy(pairingMethod = method)
    }

    fun refreshBluetoothState() {
        _uiState.value = _uiState.value.copy(bluetoothEnabled = adapter?.isEnabled == true)
        refreshBondedDevices()
    }

    fun refreshBondedDevices() {
        val bonded = runCatching { adapter?.bondedDevices.orEmpty() }.getOrDefault(emptySet())
        val existing = _uiState.value.devices.associateBy { it.address }.toMutableMap()
        for (dev in bonded) {
            val name = dev.name.orEmpty()
            val isHuawei = looksLikeHuaweiWatch(name)
            Log.i(CLI_TAG, "BONDED name=$name addr=${dev.address} huawei=$isHuawei")
            existing[dev.address] = DiscoveredWatch(
                name = name.ifBlank { dev.address },
                address = dev.address,
                rssi = existing[dev.address]?.rssi,
                isBonded = true,
                device = dev
            )
        }
        _uiState.value = _uiState.value.copy(
            devices = existing.values.sortedWith(
                compareByDescending<DiscoveredWatch> { looksLikeHuaweiWatch(it.name) }
                    .thenByDescending { it.isBonded }
            )
        )
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val dev = result.device ?: return
            val name = dev.name ?: result.scanRecord?.deviceName ?: ""
            val uuids = result.scanRecord?.serviceUuids
            if (!looksLikeHuaweiWatch(name, uuids)) return
            val displayName = name.ifBlank { "Huawei Watch (${dev.address})" }
            Log.i(CLI_TAG, "SCANNED name=$displayName addr=${dev.address} rssi=${result.rssi}")
            val cur = _uiState.value.devices.toMutableList()
            val idx = cur.indexOfFirst { it.address == dev.address }
            val entry = DiscoveredWatch(
                name = displayName,
                address = dev.address,
                rssi = result.rssi,
                isBonded = dev.bondState == BluetoothDevice.BOND_BONDED,
                device = dev
            )
            if (idx >= 0) cur[idx] = entry else cur.add(entry)
            _uiState.value = _uiState.value.copy(
                devices = cur.sortedWith(
                    compareByDescending<DiscoveredWatch> { looksLikeHuaweiWatch(it.name) }
                        .thenByDescending { it.isBonded }
                )
            )
            if (autoConnectPending) {
                val target = autoConnectTargetAddress
                if (target == null || target.equals(dev.address, ignoreCase = true)) {
                    autoConnectPending = false
                    autoConnectTargetAddress = null
                    connectAndPair(entry)
                }
            }
        }
    }

    fun autoConnectFirstHuaweiWatch(targetAddress: String? = null) {
        manualReleaseForHuaweiHealth = false
        reconnectJob?.cancel()
        if (_uiState.value.isPaired || _uiState.value.isConnecting) {
            appendLog(LogKind.INFO, "Verbindung läuft bereits oder ist aktiv")
            return
        }
        refreshBluetoothState()
        val devices = _uiState.value.devices
        val matched = if (!targetAddress.isNullOrBlank()) {
            devices.firstOrNull { it.address.equals(targetAddress, ignoreCase = true) }
        } else {
            devices.firstOrNull { looksLikeHuaweiWatch(it.name) }
        }
        if (matched != null) {
            connectAndPair(matched)
            return
        }
        autoConnectPending = true
        autoConnectTargetAddress = targetAddress
        startScan()
    }

    fun startScan() {
        val bleAdapter = adapter
        if (bleAdapter == null || !bleAdapter.isEnabled) {
            appendLog(LogKind.ERROR, "Bluetooth ist deaktiviert")
            return
        }
        refreshBondedDevices()
        val scanner = bleAdapter.bluetoothLeScanner ?: return
        _uiState.value = _uiState.value.copy(isScanning = true)
        appendLog(LogKind.INFO, "Suche nach Huawei Watch GT 2 Pro…")
        runCatching {
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
            scanner.startScan(null, settings, scanCallback)
        }
        scope.launch {
            delay(10_000L)
            stopScan()
        }
    }

    fun stopScan() {
        if (!_uiState.value.isScanning) return
        runCatching { adapter?.bluetoothLeScanner?.stopScan(scanCallback) }
        _uiState.value = _uiState.value.copy(isScanning = false)
    }

    fun connectAndPair(watch: DiscoveredWatch, fromAutoReconnect: Boolean = false) {
        manualReleaseForHuaweiHealth = false
        if (!fromAutoReconnect) {
            reconnectJob?.cancel()
            reconnectJob = null
        }
        stopScan()
        disconnectInternal(keepKeys = true)
        _uiState.value = _uiState.value.copy(
            isConnecting = true,
            isPaired = false,
            pairingStage = PairingStage.CONNECTING,
            connectedName = watch.name,
            connectedAddress = watch.address
        )
        if (hubStore.state.value.lastWatchAddress != watch.address) lastFullHealthSyncMs = 0L
        hubStore.saveLastWatch(watch.address, watch.name)
        appendLog(LogKind.INFO, "Verbinde mit ${watch.name} (${watch.address})…")

        connectJob = scope.launch {
            val trySpp = watch.isBonded || watch.device.type != BluetoothDevice.DEVICE_TYPE_LE
            val sppOk = if (trySpp) tryConnectSpp(watch) else false
            if (!sppOk && isActive) {
                if (trySpp) {
                    appendLog(LogKind.INFO, "SPP nicht verfügbar — versuche BLE GATT…")
                }
                val gattConn = watch.device.connectGatt(context, false, createGattCallback(watch), BluetoothDevice.TRANSPORT_LE)
                gatt = gattConn
                if (gattConn == null) {
                    appendLog(LogKind.ERROR, "GATT-Start fehlgeschlagen")
                    disconnectInternal(keepKeys = true)
                    if (!manualReleaseForHuaweiHealth) {
                        scheduleAutoReconnect()
                    }
                    return@launch
                }
                // Guard against hanging GATT connect when watch is out of range
                delay(20_000L)
                if (isActive && _uiState.value.isConnecting && !session.isPaired) {
                    appendLog(LogKind.INFO, "Verbindungs-Timeout (Uhr außer Reichweite)")
                    disconnectInternal(keepKeys = true)
                    if (!manualReleaseForHuaweiHealth) {
                        scheduleAutoReconnect()
                    }
                }
            }
        }
    }

    private suspend fun tryConnectSpp(watch: DiscoveredWatch): Boolean {
        runCatching { adapter?.cancelDiscovery() }
        val candidates = listOf(
            { watch.device.createRfcommSocketToServiceRecord(HuaweiUUID.SPP) },
            { watch.device.createInsecureRfcommSocketToServiceRecord(HuaweiUUID.SPP) }
        )
        for (factory in candidates) {
            val socket = runCatching { factory() }.getOrNull() ?: continue
            val connected = withContext(Dispatchers.IO) {
                withTimeoutOrNull(8_000L) {
                    runCatching {
                        socket.connect()
                        true
                    }.onFailure { err ->
                        runCatching { socket.close() }
                        appendLog(LogKind.INFO, "SPP-Versuch: ${err.message}")
                    }.getOrDefault(false)
                } ?: run {
                    runCatching { socket.close() }
                    appendLog(LogKind.INFO, "SPP-Timeout")
                    false
                }
            }

            if (connected) {
                rfcommSocket = socket
                negotiatedMtu = 247
                appendLog(LogKind.SUCCESS, "Bluetooth Classic SPP verbunden!")
                rfcommReadJob = scope.launch(Dispatchers.IO) {
                    val buf = ByteArray(1024)
                    try {
                        val input = socket.inputStream
                        while (isActive) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            if (rfcommSocket === socket) onIncomingBytes(buf.copyOf(n))
                        }
                    } catch (e: Exception) {
                        if (isActive) {
                            appendLog(LogKind.ERROR, "SPP getrennt: ${e.message}")
                        }
                    } finally {
                        if (rfcommSocket === socket) {
                            disconnectInternal(keepKeys = true)
                            if (!manualReleaseForHuaweiHealth) {
                                scheduleAutoReconnect()
                            }
                        }
                    }
                }
                runPairingAndLoadWatchInfo(watch)
                return true
            }
        }
        return false
    }

    fun connectLastWatchIfPossible() {
        if (manualReleaseForHuaweiHealth) return
        val addr = hubStore.state.value.lastWatchAddress
        if (addr.isBlank() || _uiState.value.isPaired || _uiState.value.isConnecting) return
        val dev = runCatching { adapter?.getRemoteDevice(addr) }.getOrNull() ?: return
        val name = runCatching { dev.name }.getOrNull() ?: hubStore.state.value.lastWatchName.ifBlank { addr }
        connectAndPair(DiscoveredWatch(name, addr, null, dev.bondState == BluetoothDevice.BOND_BONDED, dev))
    }

    fun connectOnForeground() {
        if (manualReleaseForHuaweiHealth || _uiState.value.isPaired || _uiState.value.isConnecting) return
        if (adapter?.isEnabled != true) return
        if (hubStore.state.value.lastWatchAddress.isNotBlank()) {
            connectLastWatchIfPossible()
        } else {
            autoConnectFirstHuaweiWatch()
        }
    }

    fun disconnectAndReleaseForHuaweiHealth() {
        manualReleaseForHuaweiHealth = true
        reconnectJob?.cancel()
        appendLog(LogKind.INFO, "Verbindung getrennt — Uhr ist für Huawei Health freigegeben")
        disconnectInternal(keepKeys = true)
    }

    fun forgetPairing() {
        manualReleaseForHuaweiHealth = true
        reconnectJob?.cancel()
        val addr = _uiState.value.connectedAddress ?: hubStore.state.value.lastWatchAddress
        if (addr.isNotBlank()) {
            session.forgetWatch(addr)
        }
        disconnectInternal(keepKeys = true)
        appendLog(LogKind.INFO, "Gespeicherte Pairing-Schlüssel gelöscht")
    }

    fun setAutoReconnectEnabled(enabled: Boolean) {
        hubStore.setAutoReconnectEnabled(enabled)
        if (!enabled) {
            reconnectJob?.cancel()
            reconnectJob = null
        } else if (!session.isPaired && !_uiState.value.isConnecting && !manualReleaseForHuaweiHealth) {
            scheduleAutoReconnect()
        }
    }

    private fun scheduleAutoReconnect() {
        if (manualReleaseForHuaweiHealth || !hubStore.state.value.autoReconnectEnabled) return
        val targetAddr = hubStore.state.value.lastWatchAddress
        if (targetAddr.isBlank()) return
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            val delays = longArrayOf(5_000L, 15_000L, 30_000L, 120_000L, 300_000L)
            var attempt = 0
            while (isActive && !manualReleaseForHuaweiHealth && hubStore.state.value.autoReconnectEnabled && !session.isPaired) {
                if (_uiState.value.isConnecting) {
                    delay(4_000L)
                    continue
                }
                if (adapter?.isEnabled != true) {
                    delay(10_000L)
                    continue
                }
                val waitMs = delays[minOf(attempt, delays.lastIndex)]
                appendLog(LogKind.INFO, "Auto-Reconnect #${attempt + 1} in ${waitMs / 1000}s…")
                delay(waitMs)
                if (!isActive || manualReleaseForHuaweiHealth || !hubStore.state.value.autoReconnectEnabled || session.isPaired) break
                if (_uiState.value.isConnecting) continue
                val dev = runCatching { adapter?.getRemoteDevice(targetAddr) }.getOrNull()
                if (dev != null) {
                    val name = runCatching { dev.name }.getOrNull() ?: hubStore.state.value.lastWatchName.ifBlank { targetAddr }
                    connectAndPair(
                        DiscoveredWatch(name, targetAddr, null, dev.bondState == BluetoothDevice.BOND_BONDED, dev),
                        fromAutoReconnect = true
                    )
                }
                attempt++
                delay(12_000L)
            }
            reconnectJob = null
        }
    }

    private fun disconnectInternal(keepKeys: Boolean) {
        connectJob?.cancel()
        connectJob = null
        presenceJob?.cancel()
        presenceJob = null
        watchActivityProbeJob?.cancel()
        watchActivityProbeJob = null
        marstekWasOpenOnWatch = false
        libreWasOpenOnWatch = false
        periodicRefreshJob?.cancel()
        periodicRefreshJob = null
        rfcommReadJob?.cancel()
        rfcommReadJob = null
        runCatching { rfcommSocket?.close() }
        rfcommSocket = null
        synchronized(healthLock) {
            healthJob?.cancel()
            healthJob = null
            lastHealthRefreshStartedMs = 0
            session.reset()
        }
        parser.reset()
        writeDeferred?.complete(false)
        writeDeferred = null
        descriptorDeferred?.complete(false)
        descriptorDeferred = null
        val previousGatt = gatt
        gatt = null
        runCatching { previousGatt?.disconnect() }
        runCatching { previousGatt?.close() }
        writeChar = null
        _uiState.value = _uiState.value.copy(
            isConnecting = false,
            isPaired = false,
            pairingStage = PairingStage.NONE,
            connectedName = null,
            batteryLevel = null,
            uploadProgress = null
        )
    }

    private fun createGattCallback(watch: DiscoveredWatch): BluetoothGattCallback {
        return object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
                if (gatt !== g) return
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    appendLog(LogKind.SUCCESS, "GATT verbunden, fordere MTU 517 an…")
                    g.requestMtu(517)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    appendLog(LogKind.ERROR, "GATT getrennt (Status $status)")
                    disconnectInternal(keepKeys = true)
                    if (!manualReleaseForHuaweiHealth) {
                        scheduleAutoReconnect()
                    }
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                if (gatt !== g) return
                negotiatedMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 185
                appendLog(LogKind.INFO, "MTU: $negotiatedMtu — suche Services…")
                g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
                if (gatt !== g) return
                if (status != BluetoothGatt.GATT_SUCCESS) {
                    appendLog(LogKind.ERROR, "Service-Discovery fehlgeschlagen ($status)")
                    disconnectInternal(keepKeys = true)
                    return
                }
                val svc = g.getService(HuaweiUUID.SERVICE)
                val wChar = svc?.getCharacteristic(HuaweiUUID.WRITE)
                val nChar = svc?.getCharacteristic(HuaweiUUID.NOTIFY)
                if (svc == null || wChar == null || nChar == null) {
                    appendLog(LogKind.ERROR, "Huawei FE86 Service nicht gefunden")
                    disconnectInternal(keepKeys = true)
                    return
                }
                writeChar = wChar
                g.setCharacteristicNotification(nChar, true)
                val cccd = nChar.getDescriptor(HuaweiUUID.CCCD)
                if (cccd == null) {
                    appendLog(LogKind.ERROR, "Notify-CCCD fehlt")
                    disconnectInternal(keepKeys = true)
                    return
                }
                scope.launch {
                    val ok = writeDescriptorAwait(g, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                    if (!ok) {
                        appendLog(LogKind.ERROR, "Notify-Aktivierung fehlgeschlagen")
                        disconnectInternal(keepKeys = true)
                        return@launch
                    }
                    runPairingAndLoadWatchInfo(watch)
                }
            }

            override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
                if (gatt !== g) return
                descriptorDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                if (gatt !== g) return
                writeDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                if (gatt === g) onIncomingBytes(value)
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                if (gatt === g) onIncomingBytes(value)
            }
        }
    }

    private fun onIncomingBytes(data: ByteArray) {
        for (res in parser.feed(data)) {
            when (res) {
                is ParseResult.Ok -> session.receive(res.packet)
                is ParseResult.Err -> appendLog(LogKind.ERROR, "Paketfehler: ${res.message}")
            }
        }
    }

    private suspend fun writeDescriptorAwait(
        g: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray
    ): Boolean {
        val def = CompletableDeferred<Boolean>()
        descriptorDeferred = def
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            g.writeDescriptor(descriptor)
        }
        if (!started) return false
        return runCatching { withTimeout(5_000L) { def.await() } }.getOrDefault(false)
    }

    private suspend fun writeCharacteristicSequential(bytes: ByteArray) {
        writeMutex.withLock {
            val sock = rfcommSocket
            if (sock != null && sock.isConnected) {
                sock.outputStream.write(bytes)
                sock.outputStream.flush()
                return
            }
            val g = gatt ?: error("GATT getrennt")
            val c = writeChar ?: error("GATT nicht bereit")
            val def = CompletableDeferred<Boolean>()
            writeDeferred = def
            try {
                val writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                val okStart = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeCharacteristic(c, bytes, writeType) == BluetoothGatt.GATT_SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    c.writeType = writeType
                    @Suppress("DEPRECATION")
                    c.value = bytes
                    @Suppress("DEPRECATION")
                    g.writeCharacteristic(c)
                }
                check(okStart && withTimeoutOrNull(4_000L) { def.await() } == true) { "GATT-Schreibfehler" }
            } finally {
                writeDeferred = null
            }
        }
    }

    private suspend fun runPairingAndLoadWatchInfo(watch: DiscoveredWatch) {
        try {
            session.pair(watch.address, watch.address)
            val battery = runCatching { session.batteryLevel() }.getOrNull()
            if (battery != null && battery >= 100) {
                hubStore.recordFullCharge()
            }
            val info = runCatching { session.productInfo() }.getOrDefault(emptyList())
            if (session.watchUdid == null) {
                runCatching { session.probeUdidInProductInfo() }
            }
            val platform = runCatching { session.appPlatform() }.getOrDefault("")
            val apps = runCatching { session.installedApps() }.getOrDefault(emptyList())
            val mergedApps = mergeConfirmedInstalledApps(apps)
            appendLog(LogKind.INFO, "Akku=$battery%, Info=$info, Plattform=$platform, Apps=${mergedApps.size} (${mergedApps.joinToString { it.packageName }})")
            _uiState.value = _uiState.value.copy(
                isConnecting = false,
                isPaired = true,
                watchUdid = session.watchUdid,
                batteryLevel = battery,
                watchInfoLines = info,
                appPlatformText = platform,
                installedApps = mergedApps
            )
            // Notify watch on connect/reconnect when Auto-Reconnect and Connected Notification are enabled (quiet hours 21:00-07:00)
            val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
            val isQuietHours = hour >= 21 || hour < 7
            if (hubStore.state.value.autoReconnectEnabled &&
                hubStore.state.value.connectedNotificationEnabled &&
                !isQuietHours
            ) {
                val strings = resolveStrings(hubStore.state.value.appLanguage)
                runCatching {
                    session.sendWatchNotification(
                        title = strings.watchConnectedNotificationTitle,
                        text = strings.watchConnectedNotificationBody,
                        appId = WatchBinParser.PHONE_PACKAGE,
                        sender = strings.watchConnectedNotificationTitle,
                        vibrate = true
                    )
                }
            }
            // Sync time, capabilities, WearEngine handshake, health, weather, watchfaces, and switches
            runCatching { session.syncTime() }
            runCatching { session.consultWeatherCapabilities() }
            runCatching { session.sendWearEngineHandshake() }
            val needFullHealth = hubStore.state.value.health.historyDays.isEmpty() ||
                (System.currentTimeMillis() - lastFullHealthSyncMs >= 15L * 60_000L)
            refreshHealthFromWatchInternal(fullHistory = needFullHealth)
            refreshAndPushWeatherInternal()
            refreshInstalledWatchFacesInternal()
            pushActiveMediaToWatchInternal()
            scope.launch { applyHealthSensorSwitchesInternal() }
            startWatchAppPresenceLoop()
            startPeriodicSourceRefreshLoop()
            refreshInstalledApps()
        } catch (e: Exception) {
            appendLog(LogKind.ERROR, "Pairing fehlgeschlagen: ${e.message}")
            disconnectInternal(keepKeys = true)
            if (!manualReleaseForHuaweiHealth && hubStore.state.value.autoReconnectEnabled) {
                scheduleAutoReconnect()
            }
        }
    }

    private fun loadConfirmedInstalledAppsFromPrefs() {
        val saved = watchAppsPrefs.getString(KEY_CONFIRMED_WATCH_APPS, null).orEmpty()
        saved.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach { pkg ->
            p2pConfirmedPackages.add(resolveFullWatchPackageName(pkg))
        }
        val savedVersions = watchAppsPrefs.getString(KEY_INSTALLED_WATCH_VERSIONS, null).orEmpty()
        savedVersions.split(",").map { it.trim() }.filter { "=" in it }.forEach { entry ->
            val idx = entry.indexOf('=')
            val pkg = resolveFullWatchPackageName(entry.substring(0, idx))
            val ver = entry.substring(idx + 1).trim()
            if (pkg.isNotEmpty() && ver.isNotEmpty()) {
                installedVersionByPkg[pkg] = ver
            }
        }
        if (p2pConfirmedPackages.isNotEmpty()) {
            _uiState.value = _uiState.value.copy(
                installedApps = mergeConfirmedInstalledApps(_uiState.value.installedApps)
            )
        }
    }

    private fun persistConfirmedInstalledApps() {
        val versionsCsv = installedVersionByPkg.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }
        watchAppsPrefs.edit()
            .putString(KEY_CONFIRMED_WATCH_APPS, p2pConfirmedPackages.sorted().joinToString(","))
            .putString(KEY_INSTALLED_WATCH_VERSIONS, versionsCsv)
            .apply()
    }

    private fun resolveFullWatchPackageName(rawPkg: String, rawAppName: String = ""): String {
        val clean = rawPkg.trimEnd('\u0000').trim()
        val cleanName = rawAppName.trimEnd('\u0000').trim()
        val bundled = _uiState.value.bundledApps
        if (clean.isEmpty()) {
            if (cleanName.isEmpty()) return ""
            bundled.firstOrNull { it.appName.equals(cleanName, ignoreCase = true) }?.let { return it.packageName }
            return when (cleanName.lowercase(Locale.ROOT)) {
                "marstek" -> WatchBinParser.MARSTEK_WATCH_PACKAGE
                "libre" -> WatchBinParser.LIBRE_WATCH_PACKAGE
                "sleep", "schlaf" -> WatchBinParser.SLEEP_WATCH_PACKAGE
                "market", "markt", "maerkte" -> WatchBinParser.MARKET_WATCH_PACKAGE
                "beyondglance" -> WatchBinParser.DEFAULT_WATCH_PACKAGE
                else -> ""
            }
        }
        val known = listOf(
            WatchBinParser.LIBRE_WATCH_PACKAGE,
            WatchBinParser.MARSTEK_WATCH_PACKAGE,
            WatchBinParser.SLEEP_WATCH_PACKAGE,
            WatchBinParser.MARKET_WATCH_PACKAGE,
            WatchBinParser.DEFAULT_WATCH_PACKAGE
        ) + bundled.map { it.packageName }
        // GT 2 Pro LiteOS truncates package names in 0x2A/0x02 & 0x2A/0x03 to 30 characters
        return known.firstOrNull { full ->
            full == clean || (full.length > 30 && clean.length == 30 && full.startsWith(clean))
        } ?: clean
    }

    private fun markWatchAppConfirmedInstalled(rawPkg: String, versionName: String? = null) {
        val pkg = resolveFullWatchPackageName(rawPkg)
        if (pkg.isEmpty()) return
        val added = p2pConfirmedPackages.add(pkg)
        val cleanVer = versionName?.trim().orEmpty()
        val verChanged = cleanVer.isNotEmpty() && installedVersionByPkg[pkg] != cleanVer
        if (verChanged) {
            installedVersionByPkg[pkg] = cleanVer
        }
        if (added || verChanged) persistConfirmedInstalledApps()
        val cur = _uiState.value.installedApps
        if (added || verChanged || cur.none { it.packageName == pkg }) {
            _uiState.value = _uiState.value.copy(installedApps = mergeConfirmedInstalledApps(cur))
        }
    }

    private fun markWatchAppRemoved(rawPkg: String) {
        val pkg = resolveFullWatchPackageName(rawPkg)
        if (pkg.isEmpty()) return
        val removedPkg = p2pConfirmedPackages.remove(pkg)
        val removedVer = installedVersionByPkg.remove(pkg) != null
        if (removedPkg || removedVer) persistConfirmedInstalledApps()
        val filtered = _uiState.value.installedApps.filterNot { it.packageName == pkg }
        _uiState.value = _uiState.value.copy(installedApps = filtered)
    }

    private fun mergeConfirmedInstalledApps(raw: List<WatchApps.InstalledApp>): List<WatchApps.InstalledApp> {
        val byPkg = LinkedHashMap<String, WatchApps.InstalledApp>()
        var versionsUpdated = false
        for (app in raw) {
            val cleanPkg = resolveFullWatchPackageName(app.packageName, app.name)
            if (cleanPkg.isNotEmpty()) {
                val rawVer = app.version.trim().takeIf { it.isNotEmpty() && it != "aktiv" }
                if (rawVer != null && installedVersionByPkg[cleanPkg] != rawVer) {
                    installedVersionByPkg[cleanPkg] = rawVer
                    versionsUpdated = true
                }
                val bestVer = rawVer ?: installedVersionByPkg[cleanPkg].orEmpty()
                byPkg[cleanPkg] = app.copy(packageName = cleanPkg, version = bestVer)
            }
        }
        if (versionsUpdated) persistConfirmedInstalledApps()
        for (pkg in p2pConfirmedPackages) {
            if (pkg !in byPkg) {
                val label = when (pkg) {
                    WatchBinParser.MARSTEK_WATCH_PACKAGE -> "Marstek"
                    WatchBinParser.LIBRE_WATCH_PACKAGE -> "Libre"
                    WatchBinParser.SLEEP_WATCH_PACKAGE -> "Sleep"
                    WatchBinParser.MARKET_WATCH_PACKAGE -> "Market"
                    else -> pkg.substringAfterLast('.')
                }
                byPkg[pkg] = WatchApps.InstalledApp(
                    packageName = pkg,
                    name = label,
                    version = installedVersionByPkg[pkg].orEmpty()
                )
            }
        }
        return byPkg.values.toList()
    }

    fun refreshInstalledApps() {
        if (!session.isPaired) return
        scope.launch {
            val apps = runCatching { session.installedApps() }.getOrNull()
            // Do NOT send P2P.Kind.PING probes here: on GT 2 Pro (LiteOS 2.0), P2P.PING
            // wakes the watch and auto-launches the target watch app!
            apps?.forEach {
                val resolved = resolveFullWatchPackageName(it.packageName, it.name)
                if (resolved.isNotEmpty()) {
                    markWatchAppConfirmedInstalled(resolved, it.version)
                }
            }
            if (apps != null && (apps.isNotEmpty() || _uiState.value.installedApps.isEmpty() || p2pConfirmedPackages.isNotEmpty())) {
                val merged = mergeConfirmedInstalledApps(apps)
                _uiState.value = _uiState.value.copy(installedApps = merged)
            }
        }
    }

    fun installBundledOrSelectedApp() {
        val target = _uiState.value.selectedApp ?: _uiState.value.bundledApp
        if (target == null) {
            appendLog(LogKind.ERROR, "Keine Watch-App (.bin) gefunden")
            return
        }
        installWatchApp(target)
    }

    fun installWatchApp(parsed: ParsedWatchBin) {
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Bitte zuerst mit der Watch GT 2 Pro verbinden")
            return
        }
        if (!parsed.isSigned) {
            appendLog(LogKind.ERROR, "${parsed.fileName} ist unsigniert. Bitte zuerst mit AppGallery Connect .p7b signieren.")
            return
        }
        parsed.fingerprint?.let { knownFingerprints[parsed.packageName] = it }
        if (parsed.versionName.isNotBlank()) {
            pendingInstallVersionByPkg[parsed.packageName] = parsed.versionName
        }
        scope.launch {
            _uiState.value = _uiState.value.copy(uploadProgress = 0.0, installStatusText = "Starte Upload…")
            try {
                session.uploadFile(
                    data = parsed.bytes,
                    name = "${parsed.packageName}_INSTALL",
                    type = FileUpload.FileType.APP,
                    progress = { p -> _uiState.value = _uiState.value.copy(uploadProgress = p) }
                )
                _uiState.value = _uiState.value.copy(installStatusText = "Übertragen, warte auf Installation…")
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(uploadProgress = null, installStatusText = "Fehler: ${e.message}")
                appendLog(LogKind.ERROR, "App-Installation fehlgeschlagen: ${e.message}")
            }
        }
    }

    fun installWatchFace(archiveBytes: ByteArray, fileName: String) {
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Bitte zuerst mit der Watch verbinden")
            return
        }
        val bin = WatchBinParser.extractWatchfaceBin(archiveBytes)
        if (bin == null) {
            appendLog(LogKind.ERROR, "Keine watchface.bin in $fileName gefunden")
            return
        }
        val cleanName = fileName.substringBeforeLast('.') + "_1.0.0"
        scope.launch {
            _uiState.value = _uiState.value.copy(uploadProgress = 0.0, installStatusText = "Übertrage Watchface…")
            try {
                session.uploadFile(
                    data = bin,
                    name = cleanName,
                    type = FileUpload.FileType.WATCHFACE,
                    progress = { p -> _uiState.value = _uiState.value.copy(uploadProgress = p) }
                )
                runCatching {
                    session.request(WatchFaceService.SERVICE_ID, WatchFaceService.OPERATION_COMMAND, WatchFaceService.activate(cleanName), "Watchface aktivieren")
                }
                _uiState.value = _uiState.value.copy(uploadProgress = null, installStatusText = "Watchface installiert")
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(uploadProgress = null, installStatusText = "Fehler: ${e.message}")
                appendLog(LogKind.ERROR, "Watchface-Fehler: ${e.message}")
            }
        }
    }

    fun deleteWatchApp(packageName: String) {
        if (!session.isPaired) return
        scope.launch {
            _uiState.value = _uiState.value.copy(installStatusText = "Deinstallation angefordert ($packageName)…")
            session.deleteApp(packageName)
            // Do NOT blindly call markWatchAppRemoved(): wait for 0x2A/0x02 status 105 (removed)
            // or 106 (failed) in session.onAppInstallStatus so the UI always reflects the real state.
            refreshInstalledApps()
        }
    }

    fun isWatchAppRecentlyActive(packageName: String? = null, windowMs: Long = 90_000L): Boolean {
        val ts = if (packageName != null) {
            lastWatchAppContactByPkg[packageName] ?: 0L
        } else {
            lastWatchAppContactMs
        }
        return ts > 0L && (System.currentTimeMillis() - ts) <= windowMs
    }

    private fun handleWatchP2pPing(sourcePkg: String) {
        val cleanPkg = resolveFullWatchPackageName(sourcePkg)
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        if (cleanPkg.isNotEmpty()) {
            lastWatchAppContactByPkg[cleanPkg] = now
            markWatchAppConfirmedInstalled(cleanPkg)
        }
        appendLog(LogKind.RECEIVED, "⌚ P2P-Ping von $cleanPkg -> Live-Sync")
        when (cleanPkg) {
            WatchBinParser.MARSTEK_WATCH_PACKAGE -> {
                if (hubStore.state.value.marstekAppEnabled) {
                    requestMarstekRefresh(forceNetwork = true)
                    scheduleFallbackPushIfNoUpdate(cleanPkg, now)
                }
            }
            WatchBinParser.LIBRE_WATCH_PACKAGE -> {
                if (hubStore.state.value.libreAppEnabled) {
                    requestLibreRefresh(forceNetwork = true)
                    scheduleFallbackPushIfNoUpdate(cleanPkg, now)
                }
            }
            else -> {
                if (hubStore.state.value.marstekAppEnabled) requestMarstekRefresh(forceNetwork = true)
                if (hubStore.state.value.libreAppEnabled) requestLibreRefresh(forceNetwork = true)
                if (cleanPkg.isNotEmpty()) scheduleFallbackPushIfNoUpdate(cleanPkg, now)
            }
        }
    }

    fun manualSyncMarstekToWatch() {
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        lastWatchAppContactByPkg[WatchBinParser.MARSTEK_WATCH_PACKAGE] = now
        requestMarstekRefresh(forceNetwork = true)
        if (session.isPaired) {
            scheduleFallbackPushIfNoUpdate(WatchBinParser.MARSTEK_WATCH_PACKAGE, now, allowWake = true)
        }
    }

    /**
     * Explicit manual sync for Market watch app: asks MarketWatch Pro for a fresh 6-instrument
     * snapshot (zero network logic inside BeyondGlance) and pushes to the GT 2 Pro (with wake
     * for this explicit user action so `last_market.json` is immediately cached on the watch).
     */
    fun manualSyncMarketToWatch() {
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        lastWatchAppContactByPkg[WatchBinParser.MARKET_WATCH_PACKAGE] = now
        requestMarketRefresh(forceNetwork = true)
        if (!session.isPaired) {
            appendLog(LogKind.INFO, "Sync-Anfrage an MarketWatch Pro gesendet (Uhr derzeit nicht verbunden)")
            return
        }
        if (hubStore.state.value.marketOverview.hasValue) {
            pushSnapshotToWatch(
                destinationPkg = WatchBinParser.MARKET_WATCH_PACKAGE,
                forceIfInactive = true,
                allowWake = true
            )
        } else {
            scheduleFallbackPushIfNoUpdate(
                pkg = WatchBinParser.MARKET_WATCH_PACKAGE,
                triggerTs = now,
                allowWake = true,
                delayMs = 6_000L
            )
        }
    }

    fun manualSyncSleepToWatch() {
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        lastWatchAppContactByPkg[WatchBinParser.SLEEP_WATCH_PACKAGE] = now
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Bitte zuerst mit der Watch verbinden")
            return
        }
        scope.launch {
            val h = hubStore.state.value.health
            val hasTodaySleep = h.today("sleep", h.sleepMinutes)?.let { it > 0 } == true
            if (!hasTodaySleep) {
                refreshHealthFromWatchInternal(fullHistory = true)
            }
            pushSnapshotToWatch(
                destinationPkg = WatchBinParser.SLEEP_WATCH_PACKAGE,
                forceIfInactive = true,
                allowWake = true
            )
        }
    }

    private suspend fun maybePushDailySleepToWatch(fromWakeHealthSync: Boolean) {
        if (!session.isPaired) return
        val st = hubStore.state.value
        if (!st.sleepAppEnabled) return
        val sleepPkg = WatchBinParser.SLEEP_WATCH_PACKAGE
        val installedPkgs = _uiState.value.installedApps.map { it.packageName }.toSet()
        if (sleepPkg !in knownFingerprints && sleepPkg !in installedPkgs) return

        val nowMs = System.currentTimeMillis()
        val zone = java.time.ZoneId.systemDefault()
        val nowZdt = java.time.Instant.ofEpochMilli(nowMs).atZone(zone)
        val todayIso = nowZdt.toLocalDate().toString()
        // Strictly once per day: once sent today, do nothing until tomorrow (zero battery waste).
        if (st.sleepLastPushedDateIso == todayIso) return

        when (st.sleepSyncMode) {
            0 -> {
                // Default: send once as soon as the person is awake and today's sleep is available.
                if (!fromWakeHealthSync) return
                val h = st.health
                val hasTodaySleep = h.today("sleep", h.sleepMinutes)?.let { it > 0 } == true
                if (!hasTodaySleep) return
                val nowSec = nowMs / 1000L
                val awakeConfirmed = (h.nightEnd > 0L && nowSec >= h.nightEnd + 300L) ||
                    (h.nightEnd == 0L && nowZdt.hour >= 5)
                if (!awakeConfirmed) return
                appendLog(LogKind.INFO, "😴 Morgendlicher Schlaf-Push (aufgewacht) → $sleepPkg")
                pushSnapshotToWatch(destinationPkg = sleepPkg, forceIfInactive = true, allowWake = true)
            }
            1 -> {
                // Fixed morning time (HH:MM, default 10:00): always fetch fresh sleep data from
                // the watch before pushing so partial early morning readings are never sent.
                if (fromWakeHealthSync) return
                val nowMin = nowZdt.hour * 60 + nowZdt.minute
                val targetMin = st.sleepSyncHour * 60 + st.sleepSyncMinute
                if (nowMin < targetMin) return
                refreshHealthFromWatchInternal(fullHistory = true)
                val updated = hubStore.state.value.health
                if (updated.sleepMinutes > 0 || updated.historyDays.isNotEmpty()) {
                    appendLog(
                        LogKind.INFO,
                        "😴 Geplanter Schlaf-Push (%02d:%02d) → %s".format(st.sleepSyncHour, st.sleepSyncMinute, sleepPkg)
                    )
                    pushSnapshotToWatch(destinationPkg = sleepPkg, forceIfInactive = true, allowWake = true)
                }
            }
            else -> return // 2 = manual only
        }
    }

    fun manualSyncLibreToWatch() {
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        lastWatchAppContactByPkg[WatchBinParser.LIBRE_WATCH_PACKAGE] = now
        requestLibreRefresh(forceNetwork = true)
        if (session.isPaired) {
            scheduleFallbackPushIfNoUpdate(WatchBinParser.LIBRE_WATCH_PACKAGE, now, allowWake = true)
        }
    }

    private fun scheduleFallbackPushIfNoUpdate(
        pkg: String,
        triggerTs: Long,
        allowWake: Boolean = false,
        delayMs: Long = 6_000L
    ) {
        scope.launch {
            delay(delayMs)
            val lastPush = lastWatchPushSentMsByPkg[pkg] ?: 0L
            if (session.isPaired && lastPush < triggerTs && isWatchAppRecentlyActive(pkg, windowMs = 25_000L)) {
                pushSnapshotToWatch(destinationPkg = pkg, forceIfInactive = true, allowWake = allowWake)
            }
        }
    }

    /**
     * GT 2 Pro (LiteOS 2.0, v303) fails Watch->Phone FeatureAbility.sendMsg with 2060,
     * but automatically sends 0x09/0x0F whenever the user wakes/interacts with the watch.
     * Probing with P2P.Kind.DATA (never PING!) does NOT wake a closed app (returns 0xCE silently),
     * and returns 0xCF as soon as the user actually opens the Marstek watch app.
     */
    private fun onWatchActivityDetected() {
        // Presence loop already runs every 3s using silent P2P.Kind.DATA; nothing extra needed.
    }

    fun consumeScheduledMarstekWake(): Boolean {
        val until = pendingMarstekWakeUntilMs
        if (until <= 0L) return false
        pendingMarstekWakeUntilMs = 0L
        return System.currentTimeMillis() <= until
    }

    private fun isQuietHoursNow(): Boolean {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        return hour >= 21 || hour < 7
    }

    private suspend fun checkOpenWatchAppsOnce() {
        if (!session.isPaired) return
        if (_uiState.value.uploadProgress != null) return
        val curSt = hubStore.state.value
        val librePkg = WatchBinParser.LIBRE_WATCH_PACKAGE

        // Marstek no longer uses 3-second P2P.DATA polling to preserve watch battery.
        // Instead, startPeriodicSourceRefreshLoop() refreshes & wakes Marstek on the user's
        // configured 0.5h..24h schedule (outside quiet hours).

        if (curSt.libreAppEnabled && _uiState.value.installedApps.any { it.packageName == librePkg }) {
            val isOpen = probeWatchAppOpenSilent(librePkg)
            val ts = System.currentTimeMillis()
            if (isOpen) {
                lastWatchAppContactMs = ts
                lastWatchAppContactByPkg[librePkg] = ts
                if (!libreWasOpenOnWatch || (ts - lastLibreOpenSyncMs) >= 15_000L) {
                    libreWasOpenOnWatch = true
                    lastLibreOpenSyncMs = ts
                    appendLog(LogKind.INFO, "⌚ Libre auf Uhr geöffnet erkannt (0xCF) — hole Live-Daten…")
                    requestLibreRefresh(forceNetwork = true)
                    scheduleFallbackPushIfNoUpdate(librePkg, ts, allowWake = false, delayMs = 4_000L)
                }
            } else if (libreWasOpenOnWatch) {
                libreWasOpenOnWatch = false
            }
        }
    }

    private suspend fun probeWatchAppOpenSilent(pkg: String): Boolean {
        val fingerprint = knownFingerprints[pkg]
            ?: _uiState.value.bundledApps.firstOrNull { it.packageName == pkg }?.fingerprint
            ?: _uiState.value.selectedApp?.takeIf { it.packageName == pkg }?.fingerprint
            ?: _uiState.value.bundledApp?.takeIf { it.packageName == pkg }?.fingerprint
            ?: return false
        return p2pMutex.withLock {
            val reply = runCatching {
                session.p2p(
                    kind = P2P.Kind.DATA,
                    source = WatchBinParser.PHONE_PACKAGE,
                    destination = pkg,
                    sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                    destinationFingerprint = fingerprint,
                    data = """{"t":"p"}""".toByteArray(Charsets.UTF_8),
                    timeoutMs = 2_000L
                )
            }.getOrNull()
            reply != null && (reply.code == null || reply.code == P2P.Code.OK)
        }
    }

    private fun handleWatchP2pMessage(sourcePkg: String, data: ByteArray) {
        val cleanPkg = resolveFullWatchPackageName(sourcePkg)
        val now = System.currentTimeMillis()
        lastWatchAppContactMs = now
        if (cleanPkg.isNotEmpty()) {
            lastWatchAppContactByPkg[cleanPkg] = now
            markWatchAppConfirmedInstalled(cleanPkg)
        }
        val text = data.toString(Charsets.UTF_8)
        appendLog(LogKind.RECEIVED, "⌚ P2P von $cleanPkg: $text")
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        val reportedVer = json.optString("ver", "").trim()
        if (cleanPkg.isNotEmpty() && reportedVer.isNotEmpty()) {
            markWatchAppConfirmedInstalled(cleanPkg, reportedVer)
        }
        val appHint = json.optString("app", "").lowercase(Locale.ROOT)
        when (json.optString("t")) {
            "sync", "hello" -> {
                val force = json.optInt("f", 0) == 1
                scope.launch {
                    pushSnapshotToWatch(destinationPkg = cleanPkg, forceIfInactive = true)
                }
                when {
                    cleanPkg == WatchBinParser.LIBRE_WATCH_PACKAGE || appHint == "libre" -> {
                        // Libre opened on watch -> sync immediately
                        requestLibreRefresh(forceNetwork = true)
                    }
                    cleanPkg == WatchBinParser.MARSTEK_WATCH_PACKAGE || appHint == "marstek" -> {
                        requestMarstekRefresh(forceNetwork = force || true)
                    }
                    cleanPkg == WatchBinParser.SLEEP_WATCH_PACKAGE || appHint == "sleep" -> {
                        if (force) {
                            scope.launch {
                                refreshHealthFromWatchInternal(fullHistory = true)
                                pushSnapshotToWatch(destinationPkg = WatchBinParser.SLEEP_WATCH_PACKAGE, forceIfInactive = true, allowWake = false)
                            }
                        }
                    }
                    cleanPkg == WatchBinParser.MARKET_WATCH_PACKAGE || appHint == "market" -> {
                        // Pull-only: reply immediately with the persisted MarketWatch cache (no network call in BeyondGlance, no wake)
                        scope.launch {
                            pushSnapshotToWatch(destinationPkg = WatchBinParser.MARKET_WATCH_PACKAGE, forceIfInactive = true, allowWake = false)
                        }
                    }
                    else -> {
                        // Legacy combined BeyondGlance app
                        if (hubStore.state.value.libreAppEnabled) requestLibreRefresh(forceNetwork = true)
                        if (hubStore.state.value.marstekAppEnabled && force) requestMarstekRefresh(forceNetwork = true)
                    }
                }
            }
            "reply" -> {
                // A template index alone cannot identify the original notification.
                appendLog(LogKind.INFO, "Schnellantwort bitte am Telefon auswählen und bestätigen")
            }
            "findPhone" -> startPhoneRinging()
        }
    }

    fun requestLibreRefresh(forceNetwork: Boolean) {
        if (!hubStore.state.value.libreAppEnabled) return
        val libreIntent = Intent("com.libreglance.app.ACTION_WATCH_HUB_REQUEST").apply {
            setPackage("com.libreglance.app")
            putExtra("forceNetwork", forceNetwork)
        }
        runCatching { context.sendBroadcast(libreIntent) }
        appendLog(LogKind.INFO, "Sync-Anfrage an LibreGlance gesendet (force=$forceNetwork)")
    }

    fun requestMarstekRefresh(forceNetwork: Boolean) {
        if (!hubStore.state.value.marstekAppEnabled) return
        val marstekIntent = Intent("de.rapsland.marstekbeyond.ACTION_WATCH_HUB_REQUEST").apply {
            setPackage("de.rapsland.marstekbeyond")
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra("forceNetwork", forceNetwork)
        }
        runCatching { context.sendBroadcast(marstekIntent) }
        appendLog(LogKind.INFO, "Sync-Anfrage an MarstekBeyond gesendet (force=$forceNetwork)")
    }

    fun requestMarketRefresh(forceNetwork: Boolean) {
        if (!hubStore.state.value.marketOverviewEnabled) return
        val marketIntent = Intent(de.rapsland.huaweiwatch.service.MarketDataReceiver.ACTION_REQUEST_MARKET_REFRESH).apply {
            setPackage(de.rapsland.huaweiwatch.service.MarketDataReceiver.MARKETWATCH_PACKAGE)
            addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
            putExtra("forceNetwork", forceNetwork)
        }
        runCatching {
            context.sendBroadcast(
                marketIntent,
                de.rapsland.huaweiwatch.service.MarketDataReceiver.PERMISSION_PUSH_MARKET_DATA
            )
        }
        appendLog(LogKind.INFO, "Sync-Anfrage an MarketWatch Pro gesendet (force=$forceNetwork)")
    }

    fun requestSourceAppRefresh(forceNetwork: Boolean) {
        val st = hubStore.state.value
        if (st.libreAppEnabled) requestLibreRefresh(forceNetwork)
        if (st.marstekAppEnabled) requestMarstekRefresh(forceNetwork)
        if (st.marketOverviewEnabled) requestMarketRefresh(forceNetwork)
    }

    private fun startPeriodicSourceRefreshLoop() {
        periodicRefreshJob?.cancel()
        periodicRefreshJob = scope.launch {
            // Clear any leftover silent Marstek notification from previous version
            val leftoverId = watchAppsPrefs.getInt(KEY_SILENT_MARSTEK_NOTIF_ID, -1)
            if (leftoverId > 0) {
                session.dismissWatchNotification(leftoverId, WatchNotification.TYPE_OTHER_APP)
                watchAppsPrefs.edit().remove(KEY_SILENT_MARSTEK_NOTIF_ID).apply()
            }
            var lastLibreSyncMs = System.currentTimeMillis()
            var lastMarstekSyncMs = System.currentTimeMillis()
            var lastWeatherSyncMs = System.currentTimeMillis()
            var lastHealthSyncMs = System.currentTimeMillis()
            var lastBatteryCheckElapsedMs = SystemClock.elapsedRealtime()
            // Initial cached refresh on connect (no network burst)
            if (hubStore.state.value.libreAppEnabled) requestLibreRefresh(forceNetwork = false)
            if (hubStore.state.value.marstekAppEnabled && hubStore.state.value.marstekSyncIntervalMinutes > 0) {
                requestMarstekRefresh(forceNetwork = false)
            }
            // Catch up daily 10:00 Sleep push and any due Market slot immediately on connect
            if (hubStore.state.value.sleepAppEnabled && hubStore.state.value.sleepSyncMode == 1) {
                maybePushDailySleepToWatch(fromWakeHealthSync = false)
            }
            maybeSyncDueMarketSlotToWatch()
            while (session.isPaired) {
                delay(5L * 60L * 1000L) // Power-optimized 5-minute scheduler tick
                if (!session.isPaired) break
                val now = System.currentTimeMillis()
                val st = hubStore.state.value

                // Market Watch App: deliver unpushed snapshots on reconnect and catch up missed slots
                maybeSyncDueMarketSlotToWatch()

                // Libre: default every 20 min in background (or immediately when watch app is opened)
                if (st.libreAppEnabled && st.libreSyncIntervalMinutes > 0) {
                    val libreMs = st.libreSyncIntervalMinutes * 60_000L
                    if (now - lastLibreSyncMs >= libreMs) {
                        lastLibreSyncMs = now
                        requestLibreRefresh(forceNetwork = true)
                    }
                }

                // Marstek: user-configured 0.5h..24h scheduled wake push (or 0 = manual only).
                // Skipped during quiet hours (21:00–07:00) so the watch stays undisturbed at night.
                if (st.marstekAppEnabled && st.marstekSyncIntervalMinutes > 0 && !isQuietHoursNow()) {
                    val marstekMs = st.marstekSyncIntervalMinutes * 60_000L
                    if (now - lastMarstekSyncMs >= marstekMs) {
                        lastMarstekSyncMs = now
                        pendingMarstekWakeUntilMs = now + 20_000L
                        lastWatchAppContactByPkg[WatchBinParser.MARSTEK_WATCH_PACKAGE] = now
                        appendLog(LogKind.INFO, "⌚ Geplanter Marstek-Sync (${st.marstekSyncIntervalMinutes} Min.)")
                        requestMarstekRefresh(forceNetwork = true)
                        scheduleFallbackPushIfNoUpdate(
                            pkg = WatchBinParser.MARSTEK_WATCH_PACKAGE,
                            triggerTs = now,
                            allowWake = true,
                            delayMs = 6_000L
                        )
                    }
                }

                // Sleep Watch App: at most ONCE per morning (piggybacks on existing 5-min loop; zero extra wakeups)
                if (st.sleepAppEnabled && st.sleepSyncMode == 1) {
                    maybePushDailySleepToWatch(fromWakeHealthSync = false)
                }

                // Weather: every 60 min (skipped in Power Saver >= 2)
                if (st.powerSaverLevel < 2 && now - lastWeatherSyncMs >= 60L * 60_000L) {
                    lastWeatherSyncMs = now
                    refreshAndPushWeatherInternal()
                }

                // Battery check every 30 min (tracks last 100% full charge)
                val healthIntervalMs = when (st.powerSaverLevel) {
                    2 -> 120L * 60_000L
                    3 -> Long.MAX_VALUE
                    else -> 30L * 60_000L
                }
                if (now - lastHealthSyncMs >= healthIntervalMs) {
                    lastHealthSyncMs = now
                    lastBatteryCheckElapsedMs = SystemClock.elapsedRealtime()
                    refreshHealthFromWatchInternal(fullHistory = true)
                } else if (st.powerSaverLevel >= 2 && SystemClock.elapsedRealtime() - lastBatteryCheckElapsedMs >= 30L * 60_000L) {
                    lastBatteryCheckElapsedMs = SystemClock.elapsedRealtime()
                    val bat = runCatching { session.batteryLevel() }.getOrNull()
                    if (bat != null) {
                        _uiState.value = _uiState.value.copy(batteryLevel = bat)
                        if (bat >= 100) hubStore.recordFullCharge()
                    }
                }
            }
        }
    }

    private fun maybeSyncDueMarketSlotToWatch() {
        if (!session.isPaired) return
        val st = hubStore.state.value
        if (!st.marketOverviewEnabled) return
        val berlin = java.time.ZoneId.of("Europe/Berlin")
        val dayOfWeek = java.time.ZonedDateTime.now(berlin).dayOfWeek
        // Weekends completely disabled (zero Saturday/Sunday wakeups)
        if (dayOfWeek == java.time.DayOfWeek.SATURDAY || dayOfWeek == java.time.DayOfWeek.SUNDAY) return
        val snap = st.marketOverview
        // Deliver any snapshot received from MarketWatch Pro while the watch was disconnected
        if (snap.hasValue && snap.slot.isNotBlank() && st.marketLastPushedSlot != snap.slot) {
            pushSnapshotToWatch(
                destinationPkg = WatchBinParser.MARKET_WATCH_PACKAGE,
                forceIfInactive = true,
                allowWake = true
            )
        }
    }

    private fun startWatchAppPresenceLoop() {
        // Uses strictly P2P.Kind.DATA ({"t":"p"}) — NEVER P2P.Kind.PING!
        // On GT 2 Pro (LiteOS 2.0), Kind.DATA returns 0xCE silently when the watch app is closed
        // without launching it, and returns 0xCF as soon as the user opens the watch app.
        presenceJob?.cancel()
        presenceJob = scope.launch {
            delay(3_000L)
            while (session.isPaired) {
                runCatching { checkOpenWatchAppsOnce() }
                delay(3_000L)
            }
        }
    }

    fun pushSnapshotToWatch(
        destinationPkg: String? = null,
        forceIfInactive: Boolean = false,
        allowWake: Boolean = false
    ) {
        if (!session.isPaired) return
        val targets = if (destinationPkg != null) {
            listOf(destinationPkg)
        } else {
            val st = hubStore.state.value
            val installedPkgs = _uiState.value.installedApps.map { it.packageName }.toSet()
            buildList {
                if (st.libreAppEnabled && (WatchBinParser.LIBRE_WATCH_PACKAGE in knownFingerprints || WatchBinParser.LIBRE_WATCH_PACKAGE in installedPkgs)) {
                    add(WatchBinParser.LIBRE_WATCH_PACKAGE)
                }
                if (st.marstekAppEnabled && (WatchBinParser.MARSTEK_WATCH_PACKAGE in knownFingerprints || WatchBinParser.MARSTEK_WATCH_PACKAGE in installedPkgs)) {
                    add(WatchBinParser.MARSTEK_WATCH_PACKAGE)
                }
                if (isEmpty()) {
                    add(
                        _uiState.value.selectedApp?.packageName
                            ?: _uiState.value.bundledApp?.packageName
                            ?: WatchBinParser.DEFAULT_WATCH_PACKAGE
                    )
                }
            }
        }

        val defaultPayload = hubStore.buildWatchPayloadJson().toString().toByteArray(Charsets.UTF_8)
        scope.launch {
            for (pkg in targets) {
                if (!forceIfInactive && !isWatchAppRecentlyActive(pkg, windowMs = 25_000L)) {
                    continue
                }
                val bytes = when (pkg) {
                    WatchBinParser.SLEEP_WATCH_PACKAGE ->
                        hubStore.buildSleepWatchPayloadJson().toString().toByteArray(Charsets.UTF_8)
                    WatchBinParser.MARKET_WATCH_PACKAGE ->
                        de.rapsland.huaweiwatch.data.MarketOverviewParser
                            .buildWatchP2pPayloadJson(hubStore.state.value.marketOverview)
                            .toString()
                            .toByteArray(Charsets.UTF_8)
                    else -> defaultPayload
                }
                val fingerprint = knownFingerprints[pkg]
                    ?: _uiState.value.bundledApps.firstOrNull { it.packageName == pkg }?.fingerprint
                    ?: _uiState.value.selectedApp?.takeIf { it.packageName == pkg }?.fingerprint
                    ?: _uiState.value.bundledApp?.takeIf { it.packageName == pkg }?.fingerprint
                if (fingerprint == null) {
                    if (forceIfInactive) {
                        appendLog(LogKind.INFO, "Kein Watch-App-Fingerprint für $pkg vorhanden (bitte signierte .bin laden)")
                    }
                    continue
                }
                p2pMutex.withLock {
                    runCatching {
                        var reply = session.p2p(
                            kind = P2P.Kind.DATA,
                            source = WatchBinParser.PHONE_PACKAGE,
                            destination = pkg,
                            sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                            destinationFingerprint = fingerprint,
                            data = bytes,
                            timeoutMs = 5_000L
                        )
                        // On GT 2 Pro (LiteOS 2.0), P2P.DATA returns 0xCE (206) when the watch app
                        // is closed. Only for explicit smartphone manual sync (allowWake=true),
                        // send a single P2P.PING to wake the watch app and retry P2P.DATA once.
                        if (allowWake && reply.code == 0xCE) {
                            appendLog(LogKind.INFO, "⌚ Wecke Uhr-App ($pkg) für manuellen Sync…")
                            runCatching {
                                session.p2p(
                                    kind = P2P.Kind.PING,
                                    source = WatchBinParser.PHONE_PACKAGE,
                                    destination = pkg,
                                    sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                                    destinationFingerprint = fingerprint,
                                    timeoutMs = 2_500L
                                )
                            }
                            delay(2_500L)
                            reply = session.p2p(
                                kind = P2P.Kind.DATA,
                                source = WatchBinParser.PHONE_PACKAGE,
                                destination = pkg,
                                sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                                destinationFingerprint = fingerprint,
                                data = bytes,
                                timeoutMs = 5_000L
                            )
                        }
                        if (reply.code == null || reply.code == P2P.Code.OK) {
                            markWatchAppConfirmedInstalled(pkg)
                            lastWatchPushSentMsByPkg[pkg] = System.currentTimeMillis()
                            hubStore.recordWatchPush()
                            if (pkg == WatchBinParser.SLEEP_WATCH_PACKAGE) {
                                val todayIso = java.time.LocalDate.now().toString()
                                hubStore.recordSleepWatchPush(todayIso)
                            }
                            if (pkg == WatchBinParser.MARKET_WATCH_PACKAGE) {
                                val slot = hubStore.state.value.marketOverview.slot
                                if (slot.isNotBlank()) hubStore.recordMarketWatchPush(slot)
                            }
                            appendLog(LogKind.SENT, "P2P -> $pkg (${bytes.size} B)")
                        } else {
                            if (reply.code == 0xC8) markWatchAppRemoved(pkg)
                            appendLog(LogKind.INFO, "Uhr-App ($pkg) geschlossen oder Code 0x%X".format(reply.code))
                        }
                    }.onFailure { err ->
                        appendLog(LogKind.INFO, "P2P nicht zugestellt ($pkg): ${err.message}")
                    }
                }
            }
        }
    }

    fun forwardPhoneNotification(
        packageName: String,
        title: String,
        sender: String,
        text: String,
        timestampSec: Int,
        onSent: (watchId: Int, msgType: Int) -> Unit = { _, _ -> }
    ) {
        if (!session.isPaired) return
        val queuedAt = SystemClock.elapsedRealtime()
        val postAge = (System.currentTimeMillis() - timestampSec * 1000L).coerceAtLeast(0)
        scope.launch {
            val (id, msgType) = try {
                session.sendWatchNotification(
                    title = title,
                    text = text,
                    appId = packageName,
                    sender = sender,
                    vibrate = true,
                    timestampSec = timestampSec
                )
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                appendLog(LogKind.ERROR, "Mitteilung nicht gesendet: $packageName (${e.javaClass.simpleName})")
                return@launch
            }
            val elapsed = SystemClock.elapsedRealtime() - queuedAt
            hubStore.incrementNotificationsForwarded()
            appendLog(LogKind.SENT, "Mitteilung geschrieben: $packageName (#$id), seit Android-Post ~${postAge}ms, Versand ${elapsed}ms")
            onSent(id, msgType)
        }
    }

    fun dismissPhoneNotification(watchId: Int, msgType: Int) {
        if (!session.isPaired) return
        scope.launch {
            session.dismissWatchNotification(watchId, msgType)
        }
    }

    fun sendTestWhatsAppNotification() {
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Nicht verbunden — Test-Nachricht nicht gesendet")
            return
        }
        forwardPhoneNotification(
            packageName = "com.whatsapp",
            title = "BeyondGlance Test",
            sender = "WhatsApp",
            text = "WhatsApp-Benachrichtigungen über BeyondGlance Watch sind aktiv.",
            timestampSec = (System.currentTimeMillis() / 1000L).toInt()
        )
    }

    fun refreshAndPushWeather() {
        scope.launch {
            refreshAndPushWeatherInternal()
        }
    }

    private suspend fun refreshAndPushWeatherInternal(): Unit = weatherSyncMutex.withLock {
        val state = hubStore.state.value
        if (!state.weatherEnabled) return@withLock
        runCatchingCancellable {
            val result = if (state.weatherUseGps) {
                val coords = WeatherProvider.resolveDeviceLocation(context)
                if (coords != null) {
                    hubStore.updateWeatherCoords(coords.first, coords.second)
                    WeatherProvider.fetchForCoordinates(context, coords.first, coords.second)
                } else if (state.weatherLat != 0.0 || state.weatherLon != 0.0) {
                    WeatherProvider.fetchForCoordinates(context, state.weatherLat, state.weatherLon)
                } else {
                    WeatherProvider.fetchForCity(state.weatherCity)
                }
            } else {
                WeatherProvider.fetchForCity(state.weatherCity)
            }
            hubStore.updateWeather(result.snapshot)
            if (!session.isPaired) appendLog(LogKind.INFO, "Wetter geladen · Uhr getrennt")
            if (session.isPaired) {
                val push = session.pushWeather(
                    current = result.current,
                    forecast = result.forecast,
                    hourly = result.hourly,
                    latitude = result.latitude,
                    longitude = result.longitude
                )
                if (push.currentSent && push.forecastSent && push.gpsSent == true) {
                    appendLog(
                        LogKind.SUCCESS,
                        "Wetter geladen und von Uhr bestätigt: ${result.snapshot.city} ${result.snapshot.temperatureC}°C (${result.hourly.take(24).size}h / ${result.forecast.take(8).size} Tage)"
                    )
                } else {
                    appendLog(LogKind.ERROR, "Wetter geladen · Uhr: aktuell=${push.currentSent}, Standort=${push.gpsSent ?: "ausgelassen"}, Vorhersage=${push.forecastSent}")
                }
            }
        }.onFailure { err ->
            appendLog(LogKind.ERROR, "Wetter-Sync fehlgeschlagen: ${err.message}")
        }
    }

    fun refreshHealthFromWatch() {
        if (!session.isPaired) return
        scope.launch {
            refreshHealthFromWatchInternal(fullHistory = true)
        }
    }

    fun refreshHealthIfStale(maxAgeMs: Long = 2L * 60_000L) {
        if (!session.isPaired) return
        if (synchronized(healthLock) { healthJob?.isActive == true }) return
        val now = System.currentTimeMillis()
        if (now - lastFullHealthSyncMs < maxAgeMs) return
        if (now - lastHealthRefreshStartedMs < 30_000L) return
        lastHealthRefreshStartedMs = now
        scope.launch {
            refreshHealthFromWatchInternal(fullHistory = true)
        }
    }

    private suspend fun refreshHealthFromWatchInternal(fullHistory: Boolean = true) {
        val job = synchronized(healthLock) {
            if (!session.isPaired) return
            val running = healthJob
            if (running != null && !running.isCompleted) {
                if (fullHistory) fullRequested = true
                running
            } else {
                val epoch = session.connectionEpoch
                fullRequested = fullHistory
                lastHealthRefreshStartedMs = System.currentTimeMillis()
                scope.launch {
                    try {
                        var full = fullHistory
                        while (true) {
                            syncHealth(full, epoch)
                            synchronized(healthLock) {
                                if (healthJob !== coroutineContext[Job]) return@launch
                                if (full || !fullRequested) {
                                    healthJob = null
                                    return@launch
                                }
                                full = true
                            }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        appendLog(LogKind.ERROR, "Health-Sync abgebrochen: ${e.message}")
                    }
                }.also { healthJob = it }
            }
        }
        job.join()
    }

    private suspend fun syncHealth(fullHistory: Boolean, syncEpoch: Long) {
        if (!session.isPaired || session.connectionEpoch != syncEpoch) return
        val started = java.time.LocalDate.now()
        val state = hubStore.state.value
        runCatchingCancellable { session.batteryLevel() }.getOrNull()?.let { bat ->
            _uiState.value = _uiState.value.copy(batteryLevel = bat)
            if (bat >= 100) hubStore.recordFullCharge()
        }
        val health = session.fetchTodayHealth()
        val detailed = runCatchingCancellable {
            session.fetchHistoricalHealthDetailed(days = if (fullHistory) 7 else 1)
        }.getOrNull()
        val history = detailed?.daily.orEmpty()
        val stressReadings = if (fullHistory) {
            runCatchingCancellable { session.fetchStressHistory(days = 7) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val workouts0x17 = if (fullHistory) {
            runCatchingCancellable { session.fetchWorkouts(days = 14) }.getOrDefault(emptyList())
        } else {
            emptyList()
        }
        val stateBin = if (fullHistory && state.coreSleepEnabled) {
            runCatchingCancellable { session.pullTruSleepStateBin(days = 3) }.getOrDefault(ByteArray(0))
        } else {
            ByteArray(0)
        }
        if (!session.isPaired || session.connectionEpoch != syncEpoch) {
            appendLog(LogKind.INFO, "Health-Sync verworfen: Verbindung wurde während des Abrufs gewechselt")
            return
        }
        currentCoroutineContext().ensureActive()
        if (started != java.time.LocalDate.now()) {
            appendLog(LogKind.INFO, "Health-Sync über Mitternacht verworfen")
            return
        }
        val stateSessions = TruSleepAnalyzer.parseStateBinSessions(stateBin)
        val stateByDate = stateSessions.groupBy { it.wakeDateIso }

        val dayFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val stressByDate = stressReadings.groupBy { r ->
            dayFmt.format(Date(r.timestampSec * 1000L))
        }

        val previous = state.health.takeIf { it.deviceAddress.isEmpty() || it.deviceAddress == state.lastWatchAddress }
            ?: HealthSummarySnapshot()
        val samples = detailed?.samples.orEmpty()
        val typesByDay = samples.groupBy { dayFmt.format(Date(it.timestampSec * 1000L)) }
            .mapValues { (_, points) -> points.map { it.type }.toSet() }
        val records = history.map { d ->
            val old = previous.historyDays.find { it.dateIso == d.dateIso } ?: DailyHealthRecord()
            val types = typesByDay[d.dateIso].orEmpty()
            val dayStress = stressByDate[d.dateIso].orEmpty()
            val avgDayStress = if (dayStress.isNotEmpty()) dayStress.map { it.score }.average().toInt() else 0
            val dayBinSessions = stateByDate[d.dateIso].orEmpty()
            val binSession = dayBinSessions.maxByOrNull { it.totalSleepMinutes }
            val binNaps = dayBinSessions
                .filter { it !== binSession && it.totalSleepMinutes >= 10 }
                .map { SleepNapSnapshot(it.startTimeSec, it.endTimeSec, it.totalSleepMinutes) }
            val statusNaps = d.naps.map { (s, e) ->
                SleepNapSnapshot(s, e, ((e - s) / 60L).toInt().coerceAtLeast(1))
            }
            val mergedDayNaps = (statusNaps + binNaps)
                .sortedBy { it.startTimeSec }
                .fold(mutableListOf<SleepNapSnapshot>()) { acc, nap ->
                    val prev = acc.lastOrNull()
                    if (prev != null && nap.startTimeSec <= prev.endTimeSec + 15L * 60L) {
                        val mergedStart = minOf(prev.startTimeSec, nap.startTimeSec)
                        val mergedEnd = maxOf(prev.endTimeSec, nap.endTimeSec)
                        acc[acc.lastIndex] = SleepNapSnapshot(
                            startTimeSec = mergedStart,
                            endTimeSec = mergedEnd,
                            durationMinutes = maxOf(prev.durationMinutes, nap.durationMinutes, ((mergedEnd - mergedStart) / 60L).toInt())
                        )
                    } else {
                        acc.add(nap)
                    }
                    acc
                }
            val effNapMin = mergedDayNaps.sumOf { it.durationMinutes }
            val baseNightSleep = maxOf((d.totalSleepMinutes - d.napMinutes).coerceAtLeast(0), binSession?.totalSleepMinutes ?: 0)
            val effTotalSleep = baseNightSleep + effNapMin
            val effDeep = if (d.deepSleepMinutes > 0) d.deepSleepMinutes else (binSession?.deepMinutes ?: 0)
            val effLight = if (d.deepSleepMinutes > 0 && d.lightSleepMinutes > 0) {
                d.lightSleepMinutes
            } else if (binSession != null && binSession.totalSleepMinutes >= baseNightSleep) {
                (baseNightSleep - effDeep - binSession.remMinutes).coerceAtLeast(0)
            } else {
                d.lightSleepMinutes
            }
            val effAwake = if (d.awakeMinutes > 0) d.awakeMinutes else (binSession?.awakeMinutes ?: 0)
            val sleepInfo = TruSleepAnalyzer.analyze(
                deepMin = effDeep,
                lightMin = effLight,
                awakeMin = effAwake,
                minSpo2Pct = d.minSpo2Pct
            )
            val effRem = binSession?.remMinutes ?: sleepInfo.remMinutes
            val inBed = baseNightSleep + effAwake
            val effPct = if (d.sleepEfficiencyPct > 0) d.sleepEfficiencyPct else if (inBed > 0) ((baseNightSleep * 100.0) / inBed).toInt().coerceIn(0, 100) else 0
            val fresh = DailyHealthRecord(
                dateIso = d.dateIso,
                dayStartSec = d.dayStartSec,
                steps = d.steps,
                caloriesKcal = d.caloriesKcal,
                distanceMeters = d.distanceMeters,
                avgHeartRateBpm = d.avgHeartRateBpm,
                minHeartRateBpm = d.minHeartRateBpm,
                maxHeartRateBpm = d.maxHeartRateBpm,
                restingHrBpm = d.restingHeartRateBpm,
                avgSpo2Pct = d.avgSpo2Pct,
                minSpo2Pct = d.minSpo2Pct,
                skinTempC = d.skinTempC,
                avgStress = avgDayStress,
                deepSleepMinutes = effDeep,
                lightSleepMinutes = effLight,
                remSleepMinutes = effRem,
                awakeMinutes = effAwake,
                napMinutes = effNapMin,
                naps = mergedDayNaps,
                totalSleepMinutes = effTotalSleep,
                sleepEfficiencyPct = effPct,
                sleepScore = sleepInfo.sleepScore,
                sleepStartSec = if (d.sleepStartSec > 0L) d.sleepStartSec else (binSession?.startTimeSec ?: 0L),
                sleepEndSec = if (d.sleepEndSec > 0L) d.sleepEndSec else (binSession?.endTimeSec ?: 0L)
            )
            val base = if (fresh.totalSleepMinutes > 0) fresh else old.copy(dateIso = d.dateIso, dayStartSec = d.dayStartSec)
            base.copy(
                steps = if (WatchHealth.SAMPLE_STEPS in types) fresh.steps else old.steps,
                caloriesKcal = if (WatchHealth.SAMPLE_CALORIES in types) fresh.caloriesKcal else old.caloriesKcal,
                distanceMeters = if (WatchHealth.SAMPLE_DISTANCE in types) fresh.distanceMeters else old.distanceMeters,
                avgHeartRateBpm = if (fresh.avgHeartRateBpm > 0) fresh.avgHeartRateBpm else old.avgHeartRateBpm,
                minHeartRateBpm = if (fresh.minHeartRateBpm > 0) fresh.minHeartRateBpm else old.minHeartRateBpm,
                maxHeartRateBpm = if (fresh.maxHeartRateBpm > 0) fresh.maxHeartRateBpm else old.maxHeartRateBpm,
                restingHrBpm = if (fresh.restingHrBpm > 0) fresh.restingHrBpm else old.restingHrBpm,
                avgSpo2Pct = if (fresh.avgSpo2Pct > 0) fresh.avgSpo2Pct else old.avgSpo2Pct,
                minSpo2Pct = if (fresh.minSpo2Pct > 0) fresh.minSpo2Pct else old.minSpo2Pct,
                skinTempC = if (fresh.skinTempC > 0) fresh.skinTempC else old.skinTempC,
                avgStress = if (fresh.avgStress > 0) fresh.avgStress else old.avgStress
            )
        }

        val fallbackWorkouts = WatchWorkouts.fromStatusSegments(detailed?.statusSegments.orEmpty())
        val mergedWorkouts = (workouts0x17 + fallbackWorkouts)
            .sortedByDescending { it.startTimeSec }
            .map { w ->
                WorkoutSummaryRecord(
                    recordId = w.recordId,
                    workoutType = w.workoutType,
                    typeNameDe = w.typeNameDe,
                    startTimeSec = w.startTimeSec,
                    endTimeSec = w.endTimeSec,
                    durationSec = w.durationSec,
                    distanceMeters = w.distanceMeters,
                    caloriesKcal = w.caloriesKcal,
                    steps = w.steps,
                    hrMin = w.hrMin,
                    hrMax = w.hrMax,
                    deviceAddress = state.lastWatchAddress,
                    source = w.source
                )
            }
        val todayIso = dayFmt.format(Date())
        val mergedRecords = (records + previous.historyDays.filter { old -> records.none { it.dateIso == old.dateIso } })
            .sortedByDescending { it.dateIso }
            .take(14)

        val todayTypes = typesByDay[todayIso].orEmpty()
        val reported = health?.reported.orEmpty()
        val now = System.currentTimeMillis()
        val times = previous.syncedAt.toMutableMap()
        fun mark(key: String) { times[key] = now }
        if (mergedWorkouts.isNotEmpty() && fullHistory) mark("workouts")
        if (records.isNotEmpty()) mark("history")
        if (stressReadings.isNotEmpty()) mark("stress")
        val latestDayWithSleep = records.firstOrNull { it.dateIso == todayIso && it.totalSleepMinutes > 0 }
        val latestStateSession = stateByDate[todayIso]?.maxByOrNull { it.totalSleepMinutes }
        if (health != null || records.isNotEmpty() || stressReadings.isNotEmpty() || latestStateSession != null || mergedWorkouts.isNotEmpty()) {
            val todayNaps = latestDayWithSleep?.naps.orEmpty()
            val todayNapMinutes = latestDayWithSleep?.napMinutes ?: 0
            val todayTotalSleep = when {
                (health?.sleepMinutes ?: 0) > 0 -> maxOf(
                    health!!.sleepMinutes + todayNapMinutes,
                    latestDayWithSleep?.totalSleepMinutes ?: 0,
                    if (latestStateSession != null && latestStateSession.wakeDateIso >= todayIso) latestStateSession.totalSleepMinutes + todayNapMinutes else 0
                )
                latestDayWithSleep != null -> latestDayWithSleep.totalSleepMinutes
                latestStateSession != null -> latestStateSession.totalSleepMinutes
                else -> 0
            }
            val todayDeepSleep = when {
                (health?.deepSleepMinutes ?: 0) > 0 -> health!!.deepSleepMinutes
                (latestDayWithSleep?.deepSleepMinutes ?: 0) > 0 -> latestDayWithSleep!!.deepSleepMinutes
                else -> latestStateSession?.deepMinutes ?: 0
            }
            val todayLightSleep = when {
                (health?.deepSleepMinutes ?: 0) > 0 && (health?.shallowSleepMinutes ?: 0) > 0 -> health!!.shallowSleepMinutes
                (latestDayWithSleep?.lightSleepMinutes ?: 0) > 0 && (latestDayWithSleep?.totalSleepMinutes ?: 0) >= todayTotalSleep -> latestDayWithSleep!!.lightSleepMinutes
                latestStateSession != null -> (todayTotalSleep - todayDeepSleep - latestStateSession.remMinutes).coerceAtLeast(0)
                else -> health?.shallowSleepMinutes ?: 0
            }
            val todayAwakeSleep = if ((latestDayWithSleep?.awakeMinutes ?: 0) > 0) latestDayWithSleep!!.awakeMinutes else (latestStateSession?.awakeMinutes ?: 0)
            val todayEfficiency = if ((latestDayWithSleep?.sleepEfficiencyPct ?: 0) > 0) {
                latestDayWithSleep!!.sleepEfficiencyPct
            } else {
                val inBed = todayTotalSleep + todayAwakeSleep
                if (inBed > 0) ((todayTotalSleep * 100.0) / inBed).toInt().coerceIn(0, 100) else 0
            }
            val todayRecord = history.firstOrNull { it.dateIso == todayIso }
            fun total(key: String, type: Int, direct: Int?, daily: Int?, cached: Int): Int {
                val value = when (type) {
                    in reported -> direct
                    in todayTypes -> daily
                    else -> null
                } ?: return cached
                mark(key)
                return value
            }
            val todaySteps = total("steps", WatchHealth.SAMPLE_STEPS, health?.steps, todayRecord?.steps, previous.steps)
            val todayCal = total("calories", WatchHealth.SAMPLE_CALORIES, health?.caloriesKcal, todayRecord?.caloriesKcal, previous.caloriesKcal)
            val todayDist = total("distance", WatchHealth.SAMPLE_DISTANCE, health?.distanceMeters, todayRecord?.distanceMeters, previous.distanceMeters)
            val latestSampleHr = detailed?.samples
                ?.filter { it.type == WatchHealth.SAMPLE_HEART_RATE && it.value in 25..240 && dayFmt.format(Date(it.timestampSec * 1000L)) == todayIso }
                ?.maxByOrNull { it.timestampSec }
            val directHr = health?.takeIf { it.heartRateBpm > 0 &&
                dayFmt.format(Date(it.heartRateTimestampSec * 1000L)) == todayIso }
            val todayHr = when {
                directHr != null -> directHr.heartRateBpm
                latestSampleHr != null -> latestSampleHr.value
                else -> todayRecord?.avgHeartRateBpm ?: 0
            }
            val todayHrTs = when {
                directHr != null -> directHr.heartRateTimestampSec
                latestSampleHr != null -> latestSampleHr.timestampSec
                else -> 0L
            }
            val todayRestingHr = if ((health?.restingHeartRateBpm ?: 0) > 0) health!!.restingHeartRateBpm else (todayRecord?.restingHeartRateBpm ?: 0)
            val latestSampleSpo2 = detailed?.samples
                ?.filter { it.type == WatchHealth.SAMPLE_SPO2 && it.value in 70..100 && dayFmt.format(Date(it.timestampSec * 1000L)) == todayIso }
                ?.maxByOrNull { it.timestampSec }
            val todaySpo2 = when {
                (health?.latestSpo2Pct ?: 0) > 0 -> health!!.latestSpo2Pct
                latestSampleSpo2 != null -> latestSampleSpo2.value
                else -> todayRecord?.avgSpo2Pct ?: 0
            }
            val todayMinSpo2 = health?.minSpo2Pct?.takeIf { it > 0 } ?: todayRecord?.minSpo2Pct ?: 0
            val todaySkinTemp = if ((health?.skinTempC ?: 0f) > 20f) health!!.skinTempC else (todayRecord?.skinTempC ?: 0f)

            val nightStart = latestDayWithSleep?.sleepStartSec ?: latestStateSession?.startTimeSec ?: 0L
            val nightEnd = latestDayWithSleep?.sleepEndSec ?: latestStateSession?.endTimeSec ?: 0L
            val nightMin = samples.filter { nightStart > 0 && it.timestampSec in nightStart..nightEnd &&
                it.type == WatchHealth.SAMPLE_SPO2 && it.value in 70..100 }.minOfOrNull { it.value } ?: 0
            val sleepAnalysis = TruSleepAnalyzer.analyze(
                deepMin = todayDeepSleep,
                lightMin = todayLightSleep,
                awakeMin = todayAwakeSleep,
                minSpo2Pct = nightMin
            )

            val statusSleepSegs = detailed?.statusSegments.orEmpty()
                .filter { seg ->
                    val inWindow = nightStart > 0 && seg.startTimeSec in (nightStart - 300L)..(nightEnd + 300L) && seg.endTimeSec > seg.startTimeSec
                    inWindow && (seg.type == WatchHealth.STATUS_DEEP_SLEEP || seg.type == WatchHealth.STATUS_LIGHT_SLEEP || seg.type == WatchHealth.STATUS_AWAKE_OR_STAND)
                }
                .sortedBy { it.startTimeSec }
                .map { seg ->
                    val stage = when (seg.type) {
                        WatchHealth.STATUS_DEEP_SLEEP -> 4
                        WatchHealth.STATUS_LIGHT_SLEEP -> 3
                        else -> 1
                    }
                    SleepSegmentSnapshot(seg.startTimeSec, seg.endTimeSec, stage)
                }
            val sleepSegs = if (statusSleepSegs.isNotEmpty()) {
                statusSleepSegs
            } else if (
                nightStart > 0 &&
                previous.nightStart == nightStart &&
                previous.nightEnd == nightEnd &&
                previous.sleepSegments.isNotEmpty() &&
                kotlin.math.abs(previous.sleepSegments.first().startTimeSec - nightStart) <= 300L
            ) {
                previous.sleepSegments
            } else {
                synthesizeHypnogram(
                    deepMin = todayDeepSleep,
                    lightMin = todayLightSleep,
                    remMin = sleepAnalysis.remMinutes,
                    awakeMin = todayAwakeSleep,
                    startSec = nightStart,
                    endSec = nightEnd.takeIf { it > 0L } ?: (System.currentTimeMillis() / 1000L)
                )
            }
            val latestStress = stressReadings.lastOrNull()?.score ?: previous.latestStressScore
            val avgStress = if (stressReadings.isNotEmpty()) stressReadings.map { it.score }.average().toInt() else previous.avgStressScore
            val stressSnapshots = if (stressReadings.isNotEmpty()) {
                stressReadings.takeLast(48).map { s ->
                    StressPointSnapshot(timestampSec = s.timestampSec, score = s.score, testType = s.testType)
                }
            } else {
                previous.stressPoints
            }

            val hrDayStartSec = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0)
                set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis / 1000L
            val rawTodayHrPoints = detailed?.samples
                ?.filter { it.type == WatchHealth.SAMPLE_HEART_RATE && it.value in 25..240 && it.timestampSec >= hrDayStartSec }
                ?.sortedBy { it.timestampSec }
                ?.map { HeartRatePointSnapshot(timestampSec = it.timestampSec, bpm = it.value) }
                .orEmpty()
            val todayHrPoints = when {
                rawTodayHrPoints.isNotEmpty() -> {
                    // Downsample gently if > 144 points so JSON stays compact
                    val step = (rawTodayHrPoints.size / 144).coerceAtLeast(1)
                    rawTodayHrPoints.filterIndexed { idx, _ -> idx % step == 0 || idx == rawTodayHrPoints.lastIndex }
                }
                else -> previous.heartRatePoints.filter { it.timestampSec >= hrDayStartSec }
            }

            if (todayHr > 0) mark("pulse")
            if (todayRestingHr > 0) mark("resting")
            if (todaySpo2 > 0) mark("spo2")
            if (todaySkinTemp > 20f) mark("temperature")
            var snapshot = previous.copy(
                    deviceAddress = state.lastWatchAddress,
                    steps = todaySteps,
                    caloriesKcal = todayCal,
                    distanceMeters = todayDist,
                    heartRateBpm = if (todayHr > 0) todayHr else previous.heartRateBpm,
                    heartRateTimestampSec = if (todayHrTs > 0) todayHrTs else previous.heartRateTimestampSec,
                    restingHrBpm = if (todayRestingHr > 0) todayRestingHr else previous.restingHrBpm,
                    heartRatePoints = todayHrPoints,
                    latestSpo2Pct = if (todaySpo2 > 0) todaySpo2 else previous.latestSpo2Pct,
                    minSpo2Pct = if (todayMinSpo2 > 0) todayMinSpo2 else previous.minSpo2Pct,
                    skinTempC = if (todaySkinTemp > 0) todaySkinTemp else previous.skinTempC,
                    latestStressScore = latestStress,
                    avgStressScore = avgStress,
                    stressPoints = stressSnapshots,
                    historyDays = mergedRecords,
                    updatedAtMs = now
            )
            val hasSleepDetail = latestDayWithSleep != null || latestStateSession != null
            val previousSleepToday = previous.today("sleep", previous.sleepMinutes) != null
            if (todayTotalSleep > 0 && (hasSleepDetail || !previousSleepToday)) {
                mark("sleep")
                snapshot = snapshot.copy(
                    sleepMinutes = todayTotalSleep,
                    shallowSleepMinutes = todayLightSleep,
                    deepSleepMinutes = todayDeepSleep,
                    remSleepMinutes = latestStateSession?.remMinutes ?: sleepAnalysis.remMinutes,
                    awakeSleepMinutes = todayAwakeSleep,
                    napMinutes = todayNapMinutes,
                    naps = todayNaps,
                    sleepEfficiencyPct = todayEfficiency,
                    sleepScore = sleepAnalysis.sleepScore,
                    breathingScore = if (nightMin == 0 && previousSleepToday && previous.nightStart == nightStart &&
                        previous.nightEnd == nightEnd && nightStart > 0) previous.breathingScore else sleepAnalysis.breathingScore,
                    nightStart = nightStart,
                    nightEnd = nightEnd,
                    isRemEstimated = sleepAnalysis.isRemEstimated,
                    truSleepStateBytes = stateBin.size,
                    sleepSegments = sleepSegs
                )
            }
            currentCoroutineContext().ensureActive()
            val changed = times.filterValues { it == now }.keys
            if (changed.isEmpty()) return
            synchronized(healthLock) {
                if (!session.isPaired || session.connectionEpoch != syncEpoch) return
                if (fullHistory && mergedWorkouts.isNotEmpty()) hubStore.updateWorkouts(mergedWorkouts)
                hubStore.updateHealth(snapshot.copy(syncedAt = times))
                if (fullHistory && changed.containsAll(listOf("steps", "history", "stress"))) lastFullHealthSyncMs = now
            }
            appendLog(LogKind.INFO, "Health aktualisiert: ${changed.joinToString()} · ${workouts0x17.size} Trainings, ${fallbackWorkouts.size} Aktivitäten")
            if ("sleep" in changed) {
                maybePushDailySleepToWatch(fromWakeHealthSync = true)
            }
        } else {
            appendLog(LogKind.ERROR, "Keine Gesundheitsdaten empfangen. Letzter Stand bleibt erhalten.")
        }
    }

    fun syncWatchTimeNow() {
        if (!session.isPaired) return
        scope.launch {
            val ok = session.syncTime()
            appendLog(if (ok) LogKind.SUCCESS else LogKind.ERROR, "Uhrzeit-Sync: ${if (ok) "OK" else "Fehlgeschlagen"}")
        }
    }

    fun applyHealthSensorSwitches() {
        if (!session.isPaired) return
        scope.launch {
            applyHealthSensorSwitchesInternal()
        }
    }

    fun setPowerSaverLevel(level: Int) {
        hubStore.applyPowerSaverLevel(level)
        if (session.isPaired) {
            scope.launch {
                applyHealthSensorSwitchesInternal()
                val label = when (level.coerceIn(0, 3)) {
                    0 -> "Aus (Normal)"
                    1 -> "Leicht (+25%)"
                    2 -> "Stark (+55%)"
                    else -> "Ultra (+90%)"
                }
                appendLog(LogKind.SUCCESS, "Energiesparmodus: $label auf Uhr angewendet")
            }
        }
    }

    private suspend fun applyHealthSensorSwitchesInternal() {
        if (!session.isPaired) return
        val state = hubStore.state.value
        session.setCoreSleepEnabled(state.coreSleepEnabled)
        session.setContinuousHrEnabled(state.continuousHrEnabled)
        session.setSpo2AutoEnabled(state.spo2AutoEnabled)
        session.setStressAutoEnabled(state.stressAutoEnabled)
        session.sendDndConfig(
            enabled = state.dndEnabled,
            allDay = state.dndAllDay,
            startHour = state.dndStartHour,
            startMin = state.dndStartMin,
            endHour = state.dndEndHour,
            endMin = state.dndEndMin
        )
        session.setRaiseToWakeEnabled(state.raiseToWakeEnabled)
        session.setSedentaryReminderEnabled(state.sedentaryReminderEnabled)
        session.setBtLostAlertEnabled(state.btLostRemindEnabled)
        if (state.alarms.isNotEmpty()) {
            session.sendAlarms(
                state.alarms.map {
                    WatchAlarms.AlarmEntry(
                        hour = it.hour,
                        minute = it.minute,
                        repeatMask = it.repeatMask,
                        name = it.label,
                        enabled = it.enabled
                    )
                }
            )
        }
        if (state.contacts.isNotEmpty()) {
            session.sendContacts(
                state.contacts.map {
                    WatchContacts.ContactEntry(name = it.name, phoneNumber = it.phoneNumber, tag = it.tag)
                }
            )
        }
    }

    fun findWatch(start: Boolean) {
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Bitte zuerst mit der Watch verbinden")
            return
        }
        scope.launch {
            val ok = session.sendFindWatch(start)
            if (!ok) {
                appendLog(LogKind.ERROR, "Uhr-Suchen-Befehl nicht bestätigt")
            }
        }
    }

    private fun startPhoneRinging() {
        hubStore.setPhoneRinging(true)
        PhoneRinger.startFindPhoneRing(context) {
            hubStore.setPhoneRinging(false)
        }
    }

    fun stopPhoneRinging() {
        PhoneRinger.stopFindPhoneRing()
        hubStore.setPhoneRinging(false)
    }

    fun syncAlarmsNow(items: List<WatchAlarmItem>) {
        hubStore.updateAlarms(items)
        if (!session.isPaired) return
        scope.launch {
            val ok = session.sendAlarms(
                items.map {
                    WatchAlarms.AlarmEntry(
                        hour = it.hour,
                        minute = it.minute,
                        repeatMask = it.repeatMask,
                        name = it.label,
                        enabled = it.enabled
                    )
                }
            )
            appendLog(
                if (ok) LogKind.SUCCESS else LogKind.ERROR,
                if (ok) "Wecker an Watch gesendet (${items.size})" else "Wecker-Sync fehlgeschlagen"
            )
        }
    }

    fun syncContactsNow(items: List<FavoriteContact>) {
        hubStore.updateContacts(items)
        if (!session.isPaired) return
        scope.launch {
            val ok = session.sendContacts(
                items.map {
                    WatchContacts.ContactEntry(name = it.name, phoneNumber = it.phoneNumber, tag = it.tag)
                }
            )
            appendLog(
                if (ok) LogKind.SUCCESS else LogKind.ERROR,
                if (ok) "Kontakte an Watch gesendet (${items.size})" else "Kontakt-Sync fehlgeschlagen"
            )
        }
    }

    fun applyDndNow(
        enabled: Boolean,
        allDay: Boolean,
        startHour: Int,
        startMin: Int,
        endHour: Int,
        endMin: Int,
        syncFromPhone: Boolean
    ) {
        hubStore.updateDndSettings(enabled, allDay, startHour, startMin, endHour, endMin, syncFromPhone)
        if (!session.isPaired) return
        scope.launch {
            session.sendDndConfig(enabled, allDay, startHour, startMin, endHour, endMin)
        }
    }

    fun applyDndFromSystem(dndActive: Boolean) {
        val st = hubStore.state.value
        if (!st.dndSyncFromPhone) return
        hubStore.updateDndSettings(
            enabled = dndActive,
            allDay = if (dndActive) true else st.dndAllDay,
            startHour = st.dndStartHour,
            startMin = st.dndStartMin,
            endHour = st.dndEndHour,
            endMin = st.dndEndMin,
            syncFromPhone = true
        )
        if (!session.isPaired) return
        scope.launch {
            session.sendDndConfig(
                enabled = dndActive,
                allDay = if (dndActive) true else st.dndAllDay,
                startHour = st.dndStartHour,
                startMin = st.dndStartMin,
                endHour = st.dndEndHour,
                endMin = st.dndEndMin
            )
        }
    }

    fun applyDndSettings() {
        if (!session.isPaired) return
        val st = hubStore.state.value
        scope.launch {
            session.sendDndConfig(st.dndEnabled, st.dndAllDay, st.dndStartHour, st.dndStartMin, st.dndEndHour, st.dndEndMin)
        }
    }

    fun applyDeviceGestureAndAlertsNow() {
        if (!session.isPaired) return
        val st = hubStore.state.value
        scope.launch {
            session.setRaiseToWakeEnabled(st.raiseToWakeEnabled)
            session.setSedentaryReminderEnabled(st.sedentaryReminderEnabled)
            session.setBtLostAlertEnabled(st.btLostRemindEnabled)
        }
    }

    fun refreshInstalledWatchFaces() {
        if (!session.isPaired) return
        scope.launch {
            refreshInstalledWatchFacesInternal()
        }
    }

    private suspend fun refreshInstalledWatchFacesInternal() {
        if (!session.isPaired) return
        val list = runCatching { session.listWatchFaces() }.getOrDefault(emptyList())
        _uiState.value = _uiState.value.copy(installedWatchFaces = list)
        if (list.isNotEmpty()) {
            appendLog(LogKind.INFO, "Watchfaces auf Uhr: ${list.size}")
        }
    }

    fun installBundledWatchFace(assetFileName: String) {
        runCatching {
            val bytes = context.assets.open("watchfaces/$assetFileName").use { it.readBytes() }
            installWatchFace(bytes, assetFileName)
        }.onFailure { err ->
            appendLog(LogKind.ERROR, "Watchface-Asset $assetFileName konnte nicht geladen werden: ${err.message}")
        }
    }

    fun activateWatchFaceOnWatch(fileName: String) {
        if (!session.isPaired) return
        scope.launch {
            val ok = session.activateWatchFace(fileName)
            appendLog(if (ok) LogKind.SUCCESS else LogKind.ERROR, "Watchface aktiviert ($fileName): ${if (ok) "OK" else "Fehler"}")
            refreshInstalledWatchFacesInternal()
        }
    }

    fun deleteWatchFaceOnWatch(fileName: String) {
        if (!session.isPaired) return
        scope.launch {
            val ok = session.deleteWatchFace(fileName)
            appendLog(if (ok) LogKind.SUCCESS else LogKind.ERROR, "Watchface gelöscht ($fileName): ${if (ok) "OK" else "Fehler"}")
            refreshInstalledWatchFacesInternal()
        }
    }

    fun refreshMusicStorageAndState() {
        val info = PhoneRinger.readActiveMediaInfo(context)
        _uiState.value = _uiState.value.copy(
            activeMediaTitle = info.title,
            activeMediaArtist = info.artist,
            activeMediaPlaying = info.playing
        )
        if (!session.isPaired) return
        scope.launch {
            val storage = session.queryMusicStorage()
            if (storage != null) {
                _uiState.value = _uiState.value.copy(musicStorage = storage)
            }
            pushActiveMediaToWatchInternal()
        }
    }

    fun pushActiveMediaToWatch() {
        if (!session.isPaired) return
        scope.launch {
            pushActiveMediaToWatchInternal()
        }
    }

    private suspend fun pushActiveMediaToWatchInternal() {
        val info = PhoneRinger.readActiveMediaInfo(context)
        _uiState.value = _uiState.value.copy(
            activeMediaTitle = info.title,
            activeMediaArtist = info.artist,
            activeMediaPlaying = info.playing
        )
        if (session.isPaired) {
            session.sendMusicInfo(
                artist = info.artist,
                title = info.title,
                playing = info.playing,
                volume = info.volume,
                maxVolume = info.maxVolume
            )
        }
    }

    private fun handleMusicControlFromWatch(ctrl: WatchMusic.ControlEvent) {
        PhoneRinger.dispatchWatchMediaAction(context, ctrl.button, ctrl.volume)
        scope.launch {
            delay(250L)
            pushActiveMediaToWatchInternal()
        }
    }

    private fun handleMusicUploadInfoReq(req: WatchMusic.UploadInfoRequest) {
        val meta = uploadedMusicMeta[req.fileName]
            ?: lastUploadedMusicMeta
            ?: (req.fileName.substringBeforeLast('.').ifBlank { "Titel ${req.index}" } to "")
        scope.launch {
            session.replyMusicUploadInfo(req.index, meta.first, meta.second)
        }
    }

    fun uploadMusicTrack(bytes: ByteArray, fileName: String) {
        if (!session.isPaired) {
            appendLog(LogKind.ERROR, "Bitte zuerst mit der Watch verbinden")
            return
        }
        val ext = fileName.substringAfterLast('.', "").lowercase(Locale.ROOT)
        if (ext !in WatchMusic.SUPPORTED_FORMATS) {
            appendLog(LogKind.ERROR, "Format .$ext nicht unterstützt (erlaubt: MP3/WAV/AAC/M4A/FLAC/OPUS)")
            return
        }
        val meta = PhoneRinger.extractAudioMetadata(context, bytes, fileName)
        uploadedMusicMeta[fileName] = meta
        lastUploadedMusicMeta = meta
        scope.launch {
            _uiState.value = _uiState.value.copy(uploadProgress = 0.0, installStatusText = "Übertrage Musik: ${meta.first}…")
            try {
                session.uploadMusicFile(
                    data = bytes,
                    fileName = fileName,
                    progress = { p -> _uiState.value = _uiState.value.copy(uploadProgress = p) }
                )
                _uiState.value = _uiState.value.copy(
                    uploadProgress = null,
                    installStatusText = "Musik übertragen: ${meta.first}",
                    musicUploadCount = _uiState.value.musicUploadCount + 1
                )
                refreshMusicStorageAndState()
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(uploadProgress = null, installStatusText = "Musik-Fehler: ${e.message}")
                appendLog(LogKind.ERROR, "Musik-Upload fehlgeschlagen: ${e.message}")
            }
        }
    }

    fun refreshWorkoutsNow() {
        if (!session.isPaired) return
        scope.launch {
            refreshHealthFromWatchInternal()
        }
    }

    fun sendQuickReply(replyText: String, target: WatchNotificationListenerService.ReplyTarget): String? =
        WatchNotificationListenerService.sendQuickReply(context, replyText, target)

    fun clearLogs() {
        _uiState.value = _uiState.value.copy(logs = emptyList())
    }

    fun appendLog(kind: LogKind, text: String) {
        Log.i(CLI_TAG, "[${kind.name}] $text")
        val entry = LogLine(timeFmt.format(Date()), kind, text)
        val updated = (_uiState.value.logs + entry).takeLast(250)
        _uiState.value = _uiState.value.copy(logs = updated)
    }

    private fun looksLikeHuaweiWatch(name: String, serviceUuids: List<ParcelUuid>? = null): Boolean {
        if (serviceUuids?.any { it.uuid == HuaweiUUID.SERVICE } == true) return true
        val up = name.uppercase()
        return up.contains("HUAWEI") ||
            up.contains("WATCH") ||
            up.contains("HONOR") ||
            up.contains("GT") ||
            up.contains("VID-")
    }

    private fun synthesizeHypnogram(
        deepMin: Int,
        lightMin: Int,
        remMin: Int,
        awakeMin: Int,
        startSec: Long,
        endSec: Long
    ): List<SleepSegmentSnapshot> {
        val totalMin = deepMin + lightMin + remMin + awakeMin
        if (totalMin <= 0) return emptyList()
        val effectiveStartSec = if (startSec > 0L && endSec > startSec) startSec else (endSec - totalMin * 60L)
        val effectiveEndSec = if (endSec > effectiveStartSec) endSec else (effectiveStartSec + totalMin * 60L)
        val spanSec = effectiveEndSec - effectiveStartSec

        // Distribute measured durations across 4 realistic sleep cycles (deep early, REM late)
        val rawUnits = mutableListOf<Pair<Int, Int>>()
        val cycles = 4
        val lightShares = listOf(1, 1, 1, 1, 1, 1, 1, 1) // 8 equal half-cycle slices
        val deepWeights = listOf(3, 3, 1, 1)
        val remWeights = listOf(1, 1, 3, 3)
        val awakeWeights = List(cycles) { if (awakeMin > 0) 1 else 0 }

        fun splitByWeights(total: Int, weights: List<Int>): List<Int> {
            val wSum = weights.sum()
            if (total <= 0 || wSum <= 0) return List(weights.size) { 0 }
            val result = MutableList(weights.size) { i -> (total * weights[i]) / wSum }
            var rem = total - result.sum()
            var idx = 0
            while (rem > 0) {
                if (weights[idx % weights.size] > 0) {
                    result[idx % weights.size] += 1
                    rem--
                }
                idx++
            }
            return result
        }

        val lightParts = splitByWeights(lightMin, lightShares)
        val deepParts = splitByWeights(deepMin, deepWeights)
        val remParts = splitByWeights(remMin, remWeights)
        val awakeParts = splitByWeights(awakeMin, awakeWeights)

        for (c in 0 until cycles) {
            rawUnits.add(3 to lightParts[c * 2])
            rawUnits.add(4 to deepParts[c])
            rawUnits.add(3 to lightParts[c * 2 + 1])
            rawUnits.add(2 to remParts[c])
            rawUnits.add(1 to awakeParts[c])
        }

        val nonZero = rawUnits.filter { it.second > 0 }
        if (nonZero.isEmpty()) return emptyList()
        val sumMin = nonZero.sumOf { it.second }.toDouble()
        val out = mutableListOf<SleepSegmentSnapshot>()
        var cursor = effectiveStartSec
        nonZero.forEachIndexed { idx, (stage, mins) ->
            val segEnd = if (idx == nonZero.lastIndex) {
                effectiveEndSec
            } else {
                (cursor + ((mins / sumMin) * spanSec).toLong()).coerceAtMost(effectiveEndSec)
            }
            if (segEnd > cursor) {
                out.add(SleepSegmentSnapshot(cursor, segEnd, stage))
                cursor = segEnd
            }
        }
        return out
    }

    companion object {
        private const val CLI_TAG = "BeyondGlanceCLI"
        private const val KEY_CONFIRMED_WATCH_APPS = "confirmed_watch_apps_csv"
        private const val KEY_INSTALLED_WATCH_VERSIONS = "installed_watch_versions_csv"
        private const val KEY_SILENT_MARSTEK_NOTIF_ID = "silent_marstek_notif_id"
    }
}
