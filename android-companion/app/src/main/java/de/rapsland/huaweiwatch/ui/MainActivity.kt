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
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.BuildConfig
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.WorkoutSummaryRecord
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

    override fun onResume() {
        super.onResume()
        val app = application as BeyondGlanceApp
        val hasBt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        if (hasBt) {
            WatchBridgeService.start(this)
            app.bleManager.connectOnForeground()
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

enum class Screen(val title: String) {
    SLEEP("Schlaf"),
    ACTIVITY("Aktivität"),
    HEART("Herzfrequenz"),
    SPO2_TEMP("SpO2 & Hauttemperatur"),
    STRESS("Stress"),
    WORKOUT_DETAIL("Trainingsdetails"),
    LIBRE("Glukose (Libre)"),
    MARSTEK("Energie (Marstek)"),
    MARKET("Börsenübersicht"),
    NOTIFICATIONS("Benachrichtigungen"),
    HEALTH_MONITORING("Gesundheitsüberwachung"),
    WEATHER("Wetterbericht"),
    WATCH_APP("BeyondGlance Watch-App"),
    ALARMS("Wecker"),
    DND_GESTURES("Nicht stören & Gesten"),
    POWER_SAVER("Energiesparmodus"),
    FIND_DEVICE("Gerät suchen"),
    MUSIC("Musik & Mediensteuerung"),
    CONTACTS("Favoriten-Kontakte"),
    QUICK_REPLIES("Schnellantworten"),
    FIRMWARE("Firmware & Systeminfo"),
    CONNECTION("Verbindung & Kopplung"),
    INSTALLER("Uhr-Apps & Zifferblätter"),
    LOG("Protokoll"),
    ABOUT("Über"),
    LANGUAGE("Sprache")
}

private fun Screen.localizedTitle(s: AppStrings): String = when (this) {
    Screen.SLEEP -> s.screenSleep
    Screen.ACTIVITY -> s.screenActivity
    Screen.HEART -> s.screenHeart
    Screen.SPO2_TEMP -> s.screenSpo2Temp
    Screen.STRESS -> s.screenStress
    Screen.WORKOUT_DETAIL -> s.screenWorkoutDetail
    Screen.LIBRE -> s.screenLibre
    Screen.MARSTEK -> s.screenMarstek
    Screen.NOTIFICATIONS -> s.screenNotifications
    Screen.HEALTH_MONITORING -> s.screenHealthMonitoring
    Screen.WEATHER -> s.screenWeather
    Screen.WATCH_APP -> s.screenWatchApps
    Screen.ALARMS -> s.screenAlarms
    Screen.DND_GESTURES -> s.screenDndGestures
    Screen.FIND_DEVICE -> s.screenFindDevice
    Screen.MUSIC -> s.screenMusic
    Screen.CONTACTS -> s.screenContacts
    Screen.QUICK_REPLIES -> s.screenQuickReplies
    Screen.FIRMWARE -> s.screenFirmware
    Screen.CONNECTION -> s.screenConnection
    Screen.INSTALLER -> s.screenInstaller
    Screen.LOG -> s.screenLog
    Screen.ABOUT -> s.screenAbout
    Screen.LANGUAGE -> s.screenLanguage
    else -> title
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BeyondGlanceWatchRoot(app: BeyondGlanceApp) {
    val hubState by app.hubStore.state.collectAsState()
    val bleState by app.bleManager.uiState.collectAsState()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var screen by rememberSaveable { mutableStateOf<Screen?>(null) }
    var selectedWorkout by remember { mutableStateOf<WorkoutSummaryRecord?>(null) }

    BackHandler(enabled = screen != null) {
        screen = null
    }

    val strings = remember(hubState.appLanguage) { resolveStrings(hubState.appLanguage) }
    val tabs = listOf(
        strings.tabHealth to Icons.Default.Favorite,
        strings.tabWorkouts to Icons.AutoMirrored.Filled.DirectionsRun,
        strings.tabDevice to Icons.Default.Watch,
        strings.tabMe to Icons.Default.Person
    )

    val activeScreen = screen
    CompositionLocalProvider(LocalStrings provides strings) {
    Scaffold(
        topBar = {
            if (activeScreen != null) {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = { screen = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    title = {
                        Text(activeScreen.localizedTitle(strings), fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B1220))
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text(tabs[selectedTab].first, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                            Text(
                                text = if (bleState.isPaired) {
                                    "${strings.connected}: ${bleState.connectedName ?: "GT 2 Pro"}"
                                } else {
                                    "v${BuildConfig.VERSION_NAME} · ${if (bleState.isConnecting) strings.connecting else strings.disconnected}"
                                },
                                fontSize = 12.sp,
                                color = if (bleState.isPaired) Color(0xFF34D399) else Color(0xFF9CA3AF)
                            )
                        }
                    },
                    actions = {
                        if (selectedTab == 0 || selectedTab == 1) {
                            IconButton(onClick = {
                                app.bleManager.refreshHealthFromWatch()
                                app.bleManager.requestSourceAppRefresh(true)
                            }) {
                                Icon(Icons.Default.Refresh, contentDescription = "Aktualisieren")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0B1220))
                )
            }
        },
        bottomBar = {
            if (activeScreen == null) {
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
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color(0xFF070B14))
        ) {
            if (hubState.isPhoneRinging) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF7F1D1D))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Telefon-Suchalarm von GT 2 Pro aktiv!",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { app.bleManager.stopPhoneRinging() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFBBF24), contentColor = Color.Black)
                    ) {
                        Text("Stopp", fontWeight = FontWeight.Bold)
                    }
                }
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (activeScreen) {
                    Screen.SLEEP -> SleepDetailScreen(hubState, bleState, app.bleManager)
                    Screen.ACTIVITY -> ActivityDetailScreen(hubState, bleState, app.bleManager)
                    Screen.HEART -> HeartRateDetailScreen(hubState, bleState, app.bleManager)
                    Screen.SPO2_TEMP -> Spo2TempDetailScreen(hubState, bleState, app.bleManager)
                    Screen.STRESS -> StressDetailScreen(hubState, bleState, app.bleManager)
                    Screen.WORKOUT_DETAIL -> {
                        val w = selectedWorkout ?: hubState.workouts.firstOrNull()
                        if (w != null) WorkoutDetailScreen(w)
                    }
                    Screen.LIBRE -> LibreDetailScreen(hubState, app.bleManager)
                    Screen.MARSTEK -> MarstekDetailScreen(hubState, app.bleManager)
                    Screen.MARKET -> MarketDetailScreen(hubState, bleState, app.bleManager)
                    Screen.NOTIFICATIONS -> NotificationsScreen(hubState, bleState, app.hubStore, app.bleManager)
                    Screen.HEALTH_MONITORING -> HealthMonitoringScreen(hubState, bleState, app.hubStore, app.bleManager)
                    Screen.WEATHER -> WeatherSettingsScreen(hubState, app.hubStore, app.bleManager)
                    Screen.WATCH_APP -> WatchAppSettingsScreen(hubState, bleState, app.hubStore, app.bleManager, app)
                    Screen.ALARMS -> AlarmsScreen(hubState, bleState, app.bleManager)
                    Screen.DND_GESTURES -> DndAndGesturesScreen(hubState, bleState, app.hubStore, app.bleManager)
                    Screen.POWER_SAVER -> PowerSaverScreen(hubState, bleState, app.bleManager)
                    Screen.FIND_DEVICE -> FindDeviceScreen(hubState, bleState, app.bleManager)
                    Screen.MUSIC -> MusicScreen(bleState, app.bleManager)
                    Screen.CONTACTS -> ContactsScreen(hubState, bleState, app.bleManager)
                    Screen.QUICK_REPLIES -> QuickRepliesScreen(hubState, app.hubStore, app.bleManager)
                    Screen.FIRMWARE -> FirmwareScreen(bleState, app.bleManager)
                    Screen.CONNECTION -> WatchTab(bleState, app.bleManager)
                    Screen.INSTALLER -> InstallerTab(bleState, app.bleManager)
                    Screen.LOG -> LogTab(bleState, app.bleManager)
                    Screen.ABOUT -> AboutScreen()
                    Screen.LANGUAGE -> LanguageScreen(hubState, app.hubStore)
                    null -> when (selectedTab) {
                        0 -> HealthHomeTab(hubState, bleState, onOpen = { screen = it })
                        1 -> TrainingTab(hubState, bleState, app.bleManager, onSelectWorkout = {
                            selectedWorkout = it
                            screen = Screen.WORKOUT_DETAIL
                        })
                        2 -> DevicesTab(hubState, bleState, app.hubStore, app.bleManager, onOpen = { screen = it })
                        3 -> MeTab(hubState, onOpen = { screen = it })
                    }
                }
            }
        }
    }
    }
}

@Composable
internal fun WatchRoundPreviewCard(hub: HubState) {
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
internal fun WatchTab(ble: BleUiState, bleManager: HuaweiBleManager) {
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
            add(Manifest.permission.READ_CONTACTS)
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
                    val strings = LocalStrings.current
                Text(strings.connectionStatusTitle, fontWeight = FontWeight.Bold)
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
internal fun InstallerTab(ble: BleUiState, bleManager: HuaweiBleManager) {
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
                Text("Integrierte Watchface-Galerie", fontWeight = FontWeight.Bold, color = Color(0xFF38BDF8))
                if (ble.bundledWatchFaces.isEmpty()) {
                    Text("Keine Watchface-Assets (.hwt) gefunden.", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                } else {
                    ble.bundledWatchFaces.forEach { assetFile ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(assetFile.removeSuffix(".hwt"), fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
                            Button(
                                onClick = { bleManager.installBundledWatchFace(assetFile) },
                                enabled = ble.isPaired && ble.uploadProgress == null
                            ) {
                                Text("Installieren", fontSize = 12.sp)
                            }
                        }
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
                    Text("Watchfaces auf der Uhr (0x27)", fontWeight = FontWeight.Bold)
                    OutlinedButton(onClick = { bleManager.refreshInstalledWatchFaces() }, enabled = ble.isPaired) {
                        Text("Neu laden", fontSize = 12.sp)
                    }
                }
                if (ble.installedWatchFaces.isEmpty()) {
                    Text("Noch keine Watchfaces von der Uhr geladen.", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                } else {
                    ble.installedWatchFaces.forEach { face ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(face.displayTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
                                val tags = buildList {
                                    if (face.version.isNotEmpty()) add("v${face.version}")
                                    if (face.isCurrent) add("Aktiv")
                                    if (face.isFactory) add("System")
                                }
                                Text(tags.joinToString(" · "), fontSize = 11.sp, color = if (face.isCurrent) Color(0xFF34D399) else Color(0xFF9CA3AF))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!face.isCurrent) {
                                    OutlinedButton(onClick = { bleManager.activateWatchFaceOnWatch(face.fileName) }) {
                                        Text("Aktivieren", fontSize = 11.sp)
                                    }
                                }
                                if (!face.isFactory) {
                                    IconButton(onClick = { bleManager.deleteWatchFaceOnWatch(face.fileName) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color(0xFFF87171))
                                    }
                                }
                            }
                        }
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
internal fun LogTab(ble: BleUiState, bleManager: HuaweiBleManager) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    val all = ble.logs.joinToString("\n") { "[${it.timestamp}] ${it.text}" }
                    copyToClipboard(context, "BeyondGlance Log", all)
                },
                modifier = Modifier.weight(1f)
            ) {
                Text(strings.copyLog)
            }
            OutlinedButton(onClick = { bleManager.clearLogs() }, modifier = Modifier.weight(1f)) {
                Text(strings.clearLog)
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

internal fun glucoseColor(alertLevel: Int): Color = when (alertLevel) {
    2 -> Color(0xFFF87171)
    1 -> Color(0xFFFBBF24)
    else -> Color(0xFF34D399)
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cb.setPrimaryClip(ClipData.newPlainText(label, text))
    Toast.makeText(context, "$label kopiert", Toast.LENGTH_SHORT).show()
}

internal fun readUriBytes(context: Context, uri: Uri): ByteArray? =
    runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()

internal fun queryFileName(context: Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
    }
}.getOrNull()
