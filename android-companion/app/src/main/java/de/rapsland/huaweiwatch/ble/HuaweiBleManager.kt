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
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.data.SecurePrefs
import de.rapsland.huaweiwatch.protocol.FileUpload
import de.rapsland.huaweiwatch.protocol.HuaweiPacketParser
import de.rapsland.huaweiwatch.protocol.HuaweiUUID
import de.rapsland.huaweiwatch.protocol.LogKind
import de.rapsland.huaweiwatch.protocol.P2P
import de.rapsland.huaweiwatch.protocol.PairingMethod
import de.rapsland.huaweiwatch.protocol.PairingStage
import de.rapsland.huaweiwatch.protocol.ParseResult
import de.rapsland.huaweiwatch.protocol.ParsedWatchBin
import de.rapsland.huaweiwatch.protocol.WatchApps
import de.rapsland.huaweiwatch.protocol.WatchBinParser
import de.rapsland.huaweiwatch.protocol.WatchFaceService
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
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val selectedApp: ParsedWatchBin? = null,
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
    private val writeMutex = Mutex()
    private val p2pMutex = Mutex()
    private var presenceJob: Job? = null
    private var periodicRefreshJob: Job? = null
    private val parser = HuaweiPacketParser()
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.GERMANY)

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? get() = bluetoothManager?.adapter

    private val _uiState = MutableStateFlow(BleUiState(bluetoothEnabled = adapter?.isEnabled == true))
    val uiState: StateFlow<BleUiState> = _uiState.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var rfcommSocket: BluetoothSocket? = null
    private var rfcommReadJob: Job? = null
    private var connectJob: Job? = null
    private var negotiatedMtu = 185
    private var writeDeferred: CompletableDeferred<Boolean>? = null
    private var descriptorDeferred: CompletableDeferred<Boolean>? = null
    private var lastWatchAppContactMs = 0L
    @Volatile private var autoConnectPending = false
    @Volatile private var autoConnectTargetAddress: String? = null

    private val knownFingerprints = mutableMapOf<String, String>()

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
            val msg = WatchApps.describeStatus(status)
            _uiState.value = _uiState.value.copy(
                installStatusText = "$msg ($pkg)",
                uploadProgress = if (status in listOf(102, 103)) null else _uiState.value.uploadProgress
            )
            if (status == 102) {
                scope.launch { refreshInstalledApps() }
            }
        }
        session.onAppMessage = { sourcePkg, data ->
            handleWatchP2pMessage(sourcePkg, data)
        }
        loadBundledWatchApp()
        refreshBondedDevices()
    }

    fun loadBundledWatchApp() {
        runCatching {
            val names = context.assets.list("").orEmpty()
            val binName = names.firstOrNull { it.endsWith(".bin", ignoreCase = true) } ?: return
            val bytes = context.assets.open(binName).use { it.readBytes() }
            val parsed = WatchBinParser.parseBin(bytes, binName)
            if (parsed != null) {
                parsed.fingerprint?.let { knownFingerprints[parsed.packageName] = it }
                _uiState.value = _uiState.value.copy(
                    bundledApp = parsed,
                    selectedApp = _uiState.value.selectedApp ?: parsed
                )
                appendLog(LogKind.INFO, "Gebündelte Watch-App geladen: ${parsed.appName} (${parsed.packageName})")
            }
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

    fun connectAndPair(watch: DiscoveredWatch) {
        stopScan()
        disconnectInternal(keepKeys = true)
        _uiState.value = _uiState.value.copy(
            isConnecting = true,
            isPaired = false,
            pairingStage = PairingStage.CONNECTING,
            connectedName = watch.name,
            connectedAddress = watch.address
        )
        hubStore.saveLastWatch(watch.address, watch.name)
        appendLog(LogKind.INFO, "Verbinde mit ${watch.name} (${watch.address})…")

        if (watch.isBonded || watch.device.type != BluetoothDevice.DEVICE_TYPE_LE) {
            connectJob = scope.launch {
                val sppOk = tryConnectSpp(watch)
                if (!sppOk && isActive) {
                    appendLog(LogKind.INFO, "SPP nicht verfügbar — versuche BLE GATT…")
                    gatt = watch.device.connectGatt(context, false, createGattCallback(watch), BluetoothDevice.TRANSPORT_LE)
                }
            }
        } else {
            gatt = watch.device.connectGatt(context, false, createGattCallback(watch), BluetoothDevice.TRANSPORT_LE)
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
            val connected = runCatching {
                socket.connect()
                true
            }.onFailure { err ->
                runCatching { socket.close() }
                appendLog(LogKind.INFO, "SPP-Versuch: ${err.message}")
            }.getOrDefault(false)

            if (connected) {
                rfcommSocket = socket
                negotiatedMtu = 247
                appendLog(LogKind.SUCCESS, "Bluetooth Classic SPP verbunden!")
                rfcommReadJob = scope.launch {
                    val buf = ByteArray(1024)
                    try {
                        val input = socket.inputStream
                        while (isActive) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            onIncomingBytes(buf.copyOf(n))
                        }
                    } catch (e: Exception) {
                        if (isActive) {
                            appendLog(LogKind.ERROR, "SPP getrennt: ${e.message}")
                        }
                    } finally {
                        if (rfcommSocket === socket) {
                            disconnectInternal(keepKeys = true)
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
        val addr = hubStore.state.value.lastWatchAddress
        if (addr.isBlank() || _uiState.value.isPaired || _uiState.value.isConnecting) return
        val dev = runCatching { adapter?.getRemoteDevice(addr) }.getOrNull() ?: return
        val name = runCatching { dev.name }.getOrNull() ?: hubStore.state.value.lastWatchName.ifBlank { addr }
        connectAndPair(DiscoveredWatch(name, addr, null, dev.bondState == BluetoothDevice.BOND_BONDED, dev))
    }

    fun disconnectAndReleaseForHuaweiHealth() {
        appendLog(LogKind.INFO, "Verbindung getrennt — Uhr ist für Huawei Health freigegeben")
        disconnectInternal(keepKeys = true)
    }

    fun forgetPairing() {
        val addr = _uiState.value.connectedAddress ?: hubStore.state.value.lastWatchAddress
        if (addr.isNotBlank()) {
            session.forgetWatch(addr)
        }
        disconnectInternal(keepKeys = true)
        appendLog(LogKind.INFO, "Gespeicherte Pairing-Schlüssel gelöscht")
    }

    private fun disconnectInternal(keepKeys: Boolean) {
        connectJob?.cancel()
        connectJob = null
        presenceJob?.cancel()
        presenceJob = null
        periodicRefreshJob?.cancel()
        periodicRefreshJob = null
        rfcommReadJob?.cancel()
        rfcommReadJob = null
        runCatching { rfcommSocket?.close() }
        rfcommSocket = null
        session.reset()
        parser.reset()
        writeDeferred?.complete(false)
        writeDeferred = null
        descriptorDeferred?.complete(false)
        descriptorDeferred = null
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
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
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    appendLog(LogKind.SUCCESS, "GATT verbunden, fordere MTU 517 an…")
                    g.requestMtu(517)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    appendLog(LogKind.ERROR, "GATT getrennt (Status $status)")
                    disconnectInternal(keepKeys = true)
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
                negotiatedMtu = if (status == BluetoothGatt.GATT_SUCCESS) mtu else 185
                appendLog(LogKind.INFO, "MTU: $negotiatedMtu — suche Services…")
                g.discoverServices()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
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
                descriptorDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
                writeDeferred?.complete(status == BluetoothGatt.GATT_SUCCESS)
            }

            @Deprecated("Deprecated in API 33")
            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: return
                onIncomingBytes(value)
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
                onIncomingBytes(value)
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
                runCatching {
                    sock.outputStream.write(bytes)
                    sock.outputStream.flush()
                }.onFailure { err ->
                    appendLog(LogKind.ERROR, "SPP-Schreibfehler: ${err.message}")
                }
                return
            }
            val g = gatt ?: return
            val c = writeChar ?: return
            val def = CompletableDeferred<Boolean>()
            writeDeferred = def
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
            if (!okStart) {
                writeDeferred = null
                return
            }
            runCatching { withTimeout(4_000L) { def.await() } }
            writeDeferred = null
        }
    }

    private suspend fun runPairingAndLoadWatchInfo(watch: DiscoveredWatch) {
        try {
            session.pair(watch.address, watch.address)
            val battery = runCatching { session.batteryLevel() }.getOrNull()
            val info = runCatching { session.productInfo() }.getOrDefault(emptyList())
            if (session.watchUdid == null) {
                runCatching { session.probeUdidInProductInfo() }
            }
            val platform = runCatching { session.appPlatform() }.getOrDefault("")
            val apps = runCatching { session.installedApps() }.getOrDefault(emptyList())
            appendLog(LogKind.INFO, "Akku=$battery%, Info=$info, Plattform=$platform, Apps=${apps.size}")
            _uiState.value = _uiState.value.copy(
                isConnecting = false,
                isPaired = true,
                watchUdid = session.watchUdid,
                batteryLevel = battery,
                watchInfoLines = info,
                appPlatformText = platform,
                installedApps = apps
            )
            // Send an initial P2P snapshot right away if the watch app is open
            pushSnapshotToWatch(forceIfInactive = true)
            startWatchAppPresenceLoop()
            startPeriodicSourceRefreshLoop()
        } catch (e: Exception) {
            appendLog(LogKind.ERROR, "Pairing fehlgeschlagen: ${e.message}")
            disconnectInternal(keepKeys = true)
        }
    }

    fun refreshInstalledApps() {
        if (!session.isPaired) return
        scope.launch {
            val apps = runCatching { session.installedApps() }.getOrDefault(emptyList())
            _uiState.value = _uiState.value.copy(installedApps = apps)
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
            session.deleteApp(packageName)
            refreshInstalledApps()
        }
    }

    private fun handleWatchP2pMessage(sourcePkg: String, data: ByteArray) {
        lastWatchAppContactMs = System.currentTimeMillis()
        val text = data.toString(Charsets.UTF_8)
        appendLog(LogKind.RECEIVED, "⌚ P2P von $sourcePkg: $text")
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return
        val type = json.optString("t")
        if (type == "sync" || type == "hello") {
            val force = json.optInt("f", 0) == 1
            scope.launch {
                pushSnapshotToWatch(destinationPkg = sourcePkg, forceIfInactive = true)
            }
            requestSourceAppRefresh(forceNetwork = force)
        }
    }

    fun requestSourceAppRefresh(forceNetwork: Boolean) {
        val libreIntent = Intent("com.libreglance.app.ACTION_WATCH_HUB_REQUEST").apply {
            setPackage("com.libreglance.app")
            putExtra("forceNetwork", forceNetwork)
        }
        val marstekIntent = Intent("de.rapsland.marstekbeyond.ACTION_WATCH_HUB_REQUEST").apply {
            setPackage("de.rapsland.marstekbeyond")
            putExtra("forceNetwork", forceNetwork)
        }
        runCatching { context.sendBroadcast(libreIntent) }
        runCatching { context.sendBroadcast(marstekIntent) }
        appendLog(LogKind.INFO, "Sync-Anfrage an LibreGlance & MarstekBeyond gesendet (force=$forceNetwork)")
    }

    private fun startPeriodicSourceRefreshLoop() {
        periodicRefreshJob?.cancel()
        periodicRefreshJob = scope.launch {
            requestSourceAppRefresh(forceNetwork = false)
            while (session.isPaired) {
                delay(15L * 60L * 1000L)
                if (!session.isPaired) break
                requestSourceAppRefresh(forceNetwork = true)
                delay(8_000L)
                if (session.isPaired) {
                    pushSnapshotToWatch(forceIfInactive = false)
                }
            }
        }
    }

    private fun startWatchAppPresenceLoop() {
        presenceJob?.cancel()
        presenceJob = scope.launch {
            var wasOpen = false
            var lastPushMs = 0L
            while (session.isPaired) {
                delay(3_000L)
                if (!session.isPaired) break
                val destinationPkg = _uiState.value.selectedApp?.packageName
                    ?: _uiState.value.bundledApp?.packageName
                    ?: WatchBinParser.DEFAULT_WATCH_PACKAGE
                val fingerprint = knownFingerprints[destinationPkg]
                    ?: _uiState.value.selectedApp?.takeIf { it.packageName == destinationPkg }?.fingerprint
                    ?: _uiState.value.bundledApp?.takeIf { it.packageName == destinationPkg }?.fingerprint
                    ?: continue

                val isOpen = p2pMutex.withLock {
                    runCatching {
                        val reply = session.p2p(
                            kind = P2P.Kind.PING,
                            source = WatchBinParser.PHONE_PACKAGE,
                            destination = destinationPkg,
                            sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                            destinationFingerprint = fingerprint,
                            timeoutMs = 2_000L
                        )
                        reply.code == P2P.Code.PING_REPLY
                    }.getOrDefault(false)
                }

                val now = System.currentTimeMillis()
                if (isOpen) {
                    if (!wasOpen) {
                        wasOpen = true
                        lastPushMs = now
                        requestSourceAppRefresh(forceNetwork = false)
                        pushSnapshotToWatch(destinationPkg = destinationPkg, forceIfInactive = false)
                    } else if (now - lastPushMs >= 15_000L) {
                        lastPushMs = now
                        pushSnapshotToWatch(destinationPkg = destinationPkg, forceIfInactive = false)
                    }
                } else {
                    wasOpen = false
                }
            }
        }
    }

    fun pushSnapshotToWatch(
        destinationPkg: String = _uiState.value.selectedApp?.packageName
            ?: _uiState.value.bundledApp?.packageName
            ?: WatchBinParser.DEFAULT_WATCH_PACKAGE,
        forceIfInactive: Boolean = false
    ) {
        if (!session.isPaired) return

        val fingerprint = knownFingerprints[destinationPkg]
            ?: _uiState.value.selectedApp?.takeIf { it.packageName == destinationPkg }?.fingerprint
            ?: _uiState.value.bundledApp?.takeIf { it.packageName == destinationPkg }?.fingerprint
        if (fingerprint == null) {
            if (forceIfInactive) {
                appendLog(LogKind.INFO, "Kein Watch-App-Fingerprint für $destinationPkg vorhanden (bitte signierte .bin laden)")
            }
            return
        }

        val payload = hubStore.buildWatchPayloadJson().toString()
        val bytes = payload.toByteArray(Charsets.UTF_8)
        scope.launch {
            p2pMutex.withLock {
                runCatching {
                    val reply = session.p2p(
                        kind = P2P.Kind.DATA,
                        source = WatchBinParser.PHONE_PACKAGE,
                        destination = destinationPkg,
                        sourceFingerprint = WatchBinParser.PHONE_FINGERPRINT,
                        destinationFingerprint = fingerprint,
                        data = bytes,
                        timeoutMs = 5_000L
                    )
                    if (reply.code == null || reply.code == P2P.Code.OK) {
                        hubStore.recordWatchPush()
                        appendLog(LogKind.SENT, "P2P -> Uhr (${bytes.size} B)")
                    } else {
                        appendLog(LogKind.INFO, "Uhr-App geschlossen oder Code 0x%X".format(reply.code))
                    }
                }.onFailure { err ->
                    appendLog(LogKind.INFO, "P2P nicht zugestellt: ${err.message}")
                }
            }
        }
    }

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

    companion object {
        private const val CLI_TAG = "BeyondGlanceCLI"
    }
}
