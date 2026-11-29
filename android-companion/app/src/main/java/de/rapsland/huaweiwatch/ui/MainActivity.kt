package de.rapsland.huaweiwatch.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.BuildConfig
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.protocol.LogKind
import de.rapsland.huaweiwatch.protocol.PairingMethod
import de.rapsland.huaweiwatch.service.WatchBridgeService
import de.rapsland.huaweiwatch.ui.theme.BeyondGlanceTheme
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as BeyondGlanceApp
        handleAutomationIntent(intent, app)
        setContent {
            BeyondGlanceTheme {
                BeyondGlanceWatchRoot(app = app)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleAutomationIntent(intent, application as BeyondGlanceApp)
    }

    private fun handleAutomationIntent(intent: Intent?, app: BeyondGlanceApp) {
        when (intent?.action) {
            ACTION_AUTO_CONNECT -> {
                WatchBridgeService.start(this)
                app.bleManager.autoConnectFirstHuaweiWatch(intent.getStringExtra("address"))
            }
            ACTION_INSTALL_BUNDLED -> {
                app.bleManager.loadBundledWatchApp()
                app.bleManager.installBundledOrSelectedApp()
            }
        }
    }

    companion object {
        const val ACTION_AUTO_CONNECT = "de.rapsland.huaweiwatch.ACTION_AUTO_CONNECT"
        const val ACTION_INSTALL_BUNDLED = "de.rapsland.huaweiwatch.ACTION_INSTALL_BUNDLED"
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BeyondGlanceWatchRoot(app: BeyondGlanceApp) {
    val hubState by app.hubStore.state.collectAsState()
    val bleState by app.bleManager.uiState.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }

    val tabs = listOf(
        "Übersicht" to Icons.Default.Dashboard,
        "GT 2 Pro" to Icons.Default.Watch,
        "Installer" to Icons.Default.Download,
        "Protokoll" to Icons.Default.Terminal
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("BeyondGlance Watch", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            text = if (bleState.isPaired) {
                                "Verbunden: ${bleState.connectedName ?: "GT 2 Pro"}"
                            } else {
                                "v${BuildConfig.VERSION_NAME} · ${bleState.pairingStage.labelDe}"
                            },
                            fontSize = 12.sp,
                            color = if (bleState.isPaired) Color(0xFF34D399) else Color(0xFF9CA3AF)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B1220))
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Color(0xFF0B1220)) {
                tabs.forEachIndexed { idx, (label, icon) ->
                    NavigationBarItem(
                        selected = selectedTab == idx,
                        onClick = { selectedTab = idx },
                        icon = { Icon(icon, contentDescription = label) },
                        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF070B14))
        ) {
            when (selectedTab) {
                0 -> OverviewTab(hubState, bleState, app.hubStore, app.bleManager, app)
                1 -> WatchTab(bleState, app.bleManager)
                2 -> InstallerTab(bleState, app.bleManager)
                3 -> LogTab(bleState, app.bleManager)
            }
        }
    }
}

@Composable
private fun OverviewTab(
    hub: HubState,
    ble: BleUiState,
    store: HubStore,
    bleManager: HuaweiBleManager,
    app: BeyondGlanceApp
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        WatchRoundPreviewCard(hub)

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("LibreGlance", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                if (hub.libre.hasValue) {
                    val delta = hub.libre.deltaMgDl?.let { if (it >= 0) "+$it" else "$it" } ?: "--"
                    Text(
                        "${hub.libre.mgDl} mg/dL ${hub.libre.trendSymbol} ($delta)",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = glucoseColor(hub.libre.alertLevel())
                    )
                    Text(
                        "${hub.libre.statusLabel()} · ${hub.libre.formattedAgeDe()} · Ziel ${hub.libre.lowMgDl}–${hub.libre.highMgDl}",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                } else {
                    Text("Noch keine LibreGlance-Daten empfangen.", color = Color(0xFF9CA3AF))
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("MarstekBeyond", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                if (hub.marstek.hasValue) {
                    val socInt = hub.marstek.socPercent.roundToInt().coerceIn(0, 100)
                    Text(
                        "$socInt% SoC · PV ${hub.marstek.pvPowerW} W · Out ${hub.marstek.outPowerW} W",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF34D399)
                    )
                    val gridText = if (hub.marstek.smartMeterConnected) {
                        if (hub.marstek.gridPowerW < 0) "Einspeisung ${-hub.marstek.gridPowerW} W" else "Netzbezug +${hub.marstek.gridPowerW} W"
                    } else {
                        "Akku Netto ${if (hub.marstek.netBatteryW >= 0) "+" else ""}${hub.marstek.netBatteryW} W"
                    }
                    Text(
                        "$gridText · Haus ${hub.marstek.houseLoadW} W · Heute PV ${String.format("%.1f", hub.marstek.dailyPvWh / 1000.0)} kWh",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                } else {
                    Text("Noch keine MarstekBeyond-Daten empfangen.", color = Color(0xFF9CA3AF))
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { bleManager.requestSourceAppRefresh(forceNetwork = true) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Apps abfragen")
            }
            Button(
                onClick = {
                    if (ble.isPaired) {
                        bleManager.pushSnapshotToWatch(forceIfInactive = true)
                    } else {
                        Toast.makeText(context, "Bitte zuerst GT 2 Pro verbinden", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color.Black)
            ) {
                Text("An Uhr senden", fontWeight = FontWeight.Bold)
            }
        }

        OutlinedButton(
            onClick = {
                store.loadDemoData()
                if (ble.isPaired) bleManager.pushSnapshotToWatch(forceIfInactive = true)
                app.updateMirrorNotificationIfEnabled()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Demo-Daten laden & Vorschau testen")
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Kombi-Benachrichtigung (Huawei Health)", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Schreibt Glukose + Marstek als Sammel-Notification, falls Huawei Health aktiv gekoppelt ist.",
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
                Switch(
                    checked = hub.mirrorNotificationEnabled,
                    onCheckedChange = { enabled ->
                        store.setMirrorNotificationEnabled(enabled)
                        if (enabled) app.updateMirrorNotificationIfEnabled()
                    }
                )
            }
        }
    }
}

@Composable
private fun WatchRoundPreviewCard(hub: HubState) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(230.dp)
                .clip(CircleShape)
                .background(Color.Black)
                .border(3.dp, Color(0xFF1F2937), CircleShape)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF111827))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LIBRE · ${hub.libre.formattedAgeDe()}", fontSize = 10.sp, color = Color(0xFF38BDF8))
                        val bgTxt = if (hub.libre.hasValue) "${hub.libre.mgDl} ${hub.libre.trendSymbol}" else "-- →"
                        Text(bgTxt, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = glucoseColor(hub.libre.alertLevel()))
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color(0xFF111827))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val socInt = if (hub.marstek.hasValue) hub.marstek.socPercent.roundToInt().coerceIn(0, 100) else 0
                        Text("MARSTEK · PV ${hub.marstek.pvPowerW}W", fontSize = 10.sp, color = Color(0xFF34D399))
                        Canvas(modifier = Modifier.fillMaxWidth().height(6.dp).padding(vertical = 1.dp)) {
                            drawRoundRect(Color(0xFF1F2937), cornerRadius = CornerRadius(6f, 6f))
                            drawRoundRect(
                                color = Color(0xFF34D399),
                                size = Size(size.width * (socInt / 100f), size.height),
                                cornerRadius = CornerRadius(6f, 6f)
                            )
                        }
                        Text(
                            if (hub.marstek.hasValue) "$socInt% · Out ${hub.marstek.outPowerW}W" else "--% · Out --W",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF9FAFB)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchTab(ble: BleUiState, bleManager: HuaweiBleManager) {
    val context = LocalContext.current
    val requiredPermissions = remember {
        buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            } else {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        bleManager.refreshBluetoothState()
        WatchBridgeService.start(context)
    }

    val missingPermissions = requiredPermissions.any {
        ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (missingPermissions) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF3B1D1D))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Bluetooth- & Benachrichtigungsrechte fehlen", fontWeight = FontWeight.Bold, color = Color(0xFFFCA5A5))
                    Button(onClick = { permLauncher.launch(requiredPermissions) }) {
                        Text("Berechtigungen jetzt erteilen")
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Verbindungsstatus", fontWeight = FontWeight.Bold)
                    ble.batteryLevel?.let { lvl ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.BatteryStd, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(18.dp))
                            Text("$lvl%", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Text(ble.pairingStage.labelDe, color = Color(0xFF38BDF8))
                ble.watchInfoLines.forEach { Text(it, fontSize = 12.sp, color = Color(0xFFD1D5DB)) }
                if (ble.appPlatformText.isNotBlank()) {
                    Text("Plattform: ${ble.appPlatformText}", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                }

                ble.watchUdid?.let { udid ->
                    Spacer(Modifier.height(4.dp))
                    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF0B1220))) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Watch UDID (für AppGallery Connect)", fontSize = 11.sp, color = Color(0xFF38BDF8))
                                Text(udid, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                            }
                            IconButton(onClick = { copyToClipboard(context, "Watch UDID", udid) }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = "UDID kopieren")
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { bleManager.disconnectAndReleaseForHuaweiHealth() },
                        modifier = Modifier.weight(1f),
                        enabled = ble.isPaired || ble.isConnecting
                    ) {
                        Text("Für Huawei Health freigeben", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { bleManager.forgetPairing() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171))
                    ) {
                        Text("Reset", fontSize = 12.sp)
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Pairing-Methode", fontWeight = FontWeight.Bold)
                PairingMethod.entries.forEach { method ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { bleManager.setPairingMethod(method) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = ble.pairingMethod == method,
                            onClick = { bleManager.setPairingMethod(method) }
                        )
                        Column {
                            Text(method.labelDe, fontSize = 14.sp)
                            Text(method.subtitleDe, fontSize = 11.sp, color = Color(0xFF9CA3AF))
                        }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    WatchBridgeService.start(context)
                    bleManager.startScan()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (ble.isScanning) "Suche läuft…" else "GT 2 Pro suchen")
            }
            OutlinedButton(onClick = { bleManager.refreshBondedDevices() }) {
                Text("Gekoppelte")
            }
        }

        ble.devices.forEach { watch ->
            Card(
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        WatchBridgeService.start(context)
                        bleManager.connectAndPair(watch)
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(watch.name, fontWeight = FontWeight.Bold)
                        Text(
                            "${watch.address} · ${if (watch.isBonded) "System-gekoppelt" else "BLE Scan"}",
                            fontSize = 12.sp,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                    Text("Verbinden", color = Color(0xFF38BDF8), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun InstallerTab(ble: BleUiState, bleManager: HuaweiBleManager) {
    val context = LocalContext.current
    val binPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = readUriBytes(context, uri)
            val name = queryFileName(context, uri) ?: "app.bin"
            if (bytes != null) {
                bleManager.selectImportedBin(bytes, name)
            }
        }
    }
    val hwtPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = readUriBytes(context, uri)
            val name = queryFileName(context, uri) ?: "watchface.hwt"
            if (bytes != null) {
                bleManager.installWatchFace(bytes, name)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Watch-App (.bin) installieren", fontWeight = FontWeight.Bold)
                val appBin = ble.selectedApp ?: ble.bundledApp
                if (appBin != null) {
                    Text("${appBin.appName} (${appBin.packageName})", color = Color(0xFF38BDF8), fontWeight = FontWeight.SemiBold)
                    Text(
                        "Version: ${appBin.versionName.ifBlank { "-" }} · Signiert: ${if (appBin.isSigned) "Ja (${appBin.deviceIds.size} UDID)" else "NEIN (unsigniert)"}",
                        fontSize = 12.sp,
                        color = if (appBin.isSigned) Color(0xFF34D399) else Color(0xFFFBBF24)
                    )
                    appBin.fingerprint?.let { fp ->
                        Text("P2P-ID: ${fp.take(36)}…", fontSize = 11.sp, fontFamily = FontFamily.Monospace, color = Color(0xFF9CA3AF))
                    }
                    Button(
                        onClick = { bleManager.installWatchApp(appBin) },
                        enabled = ble.isPaired && appBin.isSigned && ble.uploadProgress == null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Auf GT 2 Pro installieren")
                    }
                } else {
                    Text(
                        "Noch keine signierte BeyondGlance.bin gebündelt. Erstelle sie am PC nach dem AppGallery-Connect-Signing mit 'python tools/build_watch_app.py' oder wähle sie hier direkt aus.",
                        fontSize = 12.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }

                ble.uploadProgress?.let { p ->
                    LinearProgressIndicator(progress = { p.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
                if (ble.installStatusText.isNotBlank()) {
                    Text(ble.installStatusText, fontSize = 12.sp, color = Color(0xFFE5E7EB))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { binPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(".bin wählen…")
                    }
                    OutlinedButton(
                        onClick = { hwtPicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(".hwt Watchface…")
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Auf der Watch installiert", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { bleManager.refreshInstalledApps() }, enabled = ble.isPaired) {
                        Text("Neu laden", fontSize = 12.sp)
                    }
                }
                if (ble.installedApps.isEmpty()) {
                    Text("Keine Drittanbieter-Apps gemeldet (oder Uhr nicht verbunden).", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                } else {
                    ble.installedApps.forEach { inst ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(inst.name, fontWeight = FontWeight.SemiBold)
                                Text("${inst.packageName} · v${inst.version}", fontSize = 11.sp, color = Color(0xFF9CA3AF))
                            }
                            IconButton(onClick = { bleManager.deleteWatchApp(inst.packageName) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color(0xFFF87171))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogTab(ble: BleUiState, bleManager: HuaweiBleManager) {
    val context = LocalContext.current
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    val all = ble.logs.joinToString("\n") { "[${it.timestamp}] ${it.text}" }
                    copyToClipboard(context, "BeyondGlance Log", all)
                },
                modifier = Modifier.weight(1f)
            ) {
                Text("Log kopieren")
            }
            OutlinedButton(onClick = { bleManager.clearLogs() }, modifier = Modifier.weight(1f)) {
                Text("Leeren")
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF0B1220))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            items(ble.logs) { line ->
                val color = when (line.kind) {
                    LogKind.SUCCESS -> Color(0xFF34D399)
                    LogKind.ERROR -> Color(0xFFF87171)
                    LogKind.SENT -> Color(0xFF38BDF8)
                    LogKind.RECEIVED -> Color(0xFFFBBF24)
                    LogKind.INFO -> Color(0xFFD1D5DB)
                }
                Text(
                    "[${line.timestamp}] ${line.text}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = color
                )
            }
        }
    }
}

private fun glucoseColor(alertLevel: Int): Color = when (alertLevel) {
    2 -> Color(0xFFF87171)
    1 -> Color(0xFFFBBF24)
    else -> Color(0xFF34D399)
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label kopiert", Toast.LENGTH_SHORT).show()
}

private fun readUriBytes(context: Context, uri: Uri): ByteArray? =
    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()

private fun queryFileName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
    }
}.getOrNull()
