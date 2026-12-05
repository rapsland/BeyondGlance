package de.rapsland.huaweiwatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.BatteryStd
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhonelinkRing
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.data.NotificationAppEntry
import de.rapsland.huaweiwatch.data.NotificationAppRepository
import de.rapsland.huaweiwatch.service.WatchNotificationListenerService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun DevicesTab(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager,
    onOpen: (Screen) -> Unit
) {
    val context = LocalContext.current
    val apps by produceState<List<NotificationAppEntry>?>(null, hub.seenNotificationPackages.size) {
        value = withContext(Dispatchers.IO) {
            NotificationAppRepository.load(context, hub.seenNotificationPackages)
        }
    }
    val notifySubtitle = remember(apps, hub.notificationBridgeEnabled, hub.notificationAppOverrides) {
        if (!hub.notificationBridgeEnabled) {
            "Ausgeschaltet"
        } else {
            val list = apps
            if (list == null) "App-Liste wird geladen..." else "${list.count { hub.isAppNotificationEnabled(it.packageName) }} Apps aktiv"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(if (ble.isPaired) Color(0xFF34D399).copy(alpha = 0.16f) else Color(0xFF1F2937)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Default.Watch,
                            contentDescription = null,
                            tint = if (ble.isPaired) Color(0xFF34D399) else Color(0xFF9CA3AF),
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = ble.connectedName ?: hub.lastWatchName.ifBlank { "GT 2 Pro" },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFF9FAFB)
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = if (ble.isPaired) "Verbunden" else "Getrennt",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (ble.isPaired) Color(0xFF34D399) else Color(0xFF9CA3AF)
                            )
                            if (ble.batteryLevel != null) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.BatteryStd,
                                        contentDescription = null,
                                        tint = Color(0xFF34D399),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("${ble.batteryLevel}%", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                                }
                            }
                        }
                    }
                }
                if (!ble.isPaired) {
                    Button(
                        onClick = { bleManager.connectLastWatchIfPossible() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Verbinden")
                    }
                }
            }
        }

        SectionHeader("GERÄTE-EINSTELLUNGEN")
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column {
                MenuRow(
                    icon = Icons.Default.Notifications,
                    title = "Benachrichtigungen",
                    subtitle = notifySubtitle,
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.NOTIFICATIONS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Favorite,
                    title = "Gesundheitsüberwachung",
                    subtitle = "TruSleep, 24h-Puls, Auto-SpO2 & Stress",
                    iconTint = Color(0xFFF87171),
                    onClick = { onOpen(Screen.HEALTH_MONITORING) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.WbSunny,
                    title = "Wetterbericht",
                    subtitle = if (!hub.weatherEnabled) {
                        "Ausgeschaltet"
                    } else if (hub.weatherUseGps) {
                        "${hub.weather.city.ifBlank { "GPS" }} · Automatisch (GPS)"
                    } else {
                        "${hub.weatherCity} · Open-Meteo"
                    },
                    iconTint = Color(0xFFFBBF24),
                    onClick = { onOpen(Screen.WEATHER) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Tune,
                    title = "BeyondGlance Watch-App",
                    subtitle = if (hub.watchPushIntervalSeconds <= 0) "Sende-Intervall: Aus (Manuell)" else "Sende-Intervall: ${hub.watchPushIntervalSeconds} s",
                    iconTint = Color(0xFF34D399),
                    onClick = { onOpen(Screen.WATCH_APP) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Alarm,
                    title = "Wecker",
                    subtitle = "${hub.alarms.size}/5 Wecker konfiguriert",
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.ALARMS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    title = "Nicht stören & Gesten",
                    subtitle = if (hub.dndEnabled) "DND aktiv · Handgelenk heben" else "DND, Bewegung & BT-Warnung",
                    iconTint = Color(0xFF818CF8),
                    onClick = { onOpen(Screen.DND_GESTURES) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.PhonelinkRing,
                    title = "Gerät suchen",
                    subtitle = "Uhr klingeln lassen / Telefon finden",
                    iconTint = Color(0xFFFBBF24),
                    onClick = { onOpen(Screen.FIND_DEVICE) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.MusicNote,
                    title = "Musik & Mediensteuerung",
                    subtitle = ble.activeMediaTitle.ifBlank { "MP3-Upload & Medien-Bridge" },
                    iconTint = Color(0xFF34D399),
                    onClick = { onOpen(Screen.MUSIC) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Contacts,
                    title = "Favoriten-Kontakte",
                    subtitle = "${hub.contacts.size}/10 Kontakte synchronisiert",
                    iconTint = Color(0xFF60A5FA),
                    onClick = { onOpen(Screen.CONTACTS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.AutoMirrored.Filled.Reply,
                    title = "Schnellantworten",
                    subtitle = "${hub.quickReplies.size} Vorlagen für WhatsApp/SMS",
                    iconTint = Color(0xFFA78BFA),
                    onClick = { onOpen(Screen.QUICK_REPLIES) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Download,
                    title = "Uhr-Apps & Zifferblätter",
                    subtitle = "${ble.installedApps.size} Apps · ${ble.installedWatchFaces.size} Watchfaces",
                    iconTint = Color(0xFFA78BFA),
                    onClick = { onOpen(Screen.INSTALLER) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.SystemUpdate,
                    title = "Firmware & Systeminfo",
                    subtitle = ble.appPlatformText.ifBlank { "Hardware-Info & OTA-Hinweis" },
                    iconTint = Color(0xFF9CA3AF),
                    onClick = { onOpen(Screen.FIRMWARE) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Schedule,
                    title = "Uhrzeit synchronisieren",
                    subtitle = "Aktuelle Handy-Zeit & Zeitzone senden",
                    iconTint = Color(0xFF60A5FA),
                    onClick = {
                        if (ble.isPaired) {
                            bleManager.syncWatchTimeNow()
                            Toast.makeText(context, "Uhrzeit synchronisiert", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Bitte zuerst GT 2 Pro verbinden", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Bluetooth,
                    title = "Verbindung & Kopplung",
                    subtitle = ble.pairingStage.labelDe,
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.CONNECTION) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.BluetoothDisabled,
                    title = "Für Huawei Health freigeben",
                    subtitle = "BLE-Verbindung & Auto-Reconnect pausieren",
                    iconTint = Color(0xFFFBBF24),
                    onClick = {
                        bleManager.disconnectAndReleaseForHuaweiHealth()
                        Toast.makeText(context, "GT 2 Pro für Huawei Health freigegeben", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }
}

@Composable
internal fun NotificationsScreen(
    hub: HubState,
    ble: BleUiState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var notifyAccessGranted by remember {
        mutableStateOf(WatchNotificationListenerService.isNotificationAccessGranted(context))
    }
    var searchQuery by remember { mutableStateOf("") }
    val iconCache = remember { HashMap<String, ImageBitmap?>() }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifyAccessGranted = WatchNotificationListenerService.isNotificationAccessGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val loadedApps by produceState<List<NotificationAppEntry>?>(null, hub.seenNotificationPackages.size) {
        value = withContext(Dispatchers.IO) {
            NotificationAppRepository.load(context, hub.seenNotificationPackages)
        }
    }

    // Sort once per load: enabled apps first (snapshot at load time), then keep alphabetical order.
    val sortedApps = remember(loadedApps) {
        val raw = loadedApps ?: return@remember null
        val snapshotOverrides = hub.notificationAppOverrides
        val (enabledList, disabledList) = raw.partition {
            de.rapsland.huaweiwatch.data.NotificationDefaults.isEnabled(it.packageName, snapshotOverrides)
        }
        enabledList + disabledList
    }

    val filteredApps = remember(sortedApps, searchQuery) {
        val list = sortedApps ?: emptyList()
        val q = searchQuery.trim().lowercase(Locale.GERMANY)
        if (q.isEmpty()) {
            list
        } else {
            list.filter {
                it.label.lowercase(Locale.GERMANY).contains(q) ||
                    it.packageName.lowercase(Locale.GERMANY).contains(q)
            }
        }
    }

    val activeCount = remember(sortedApps, hub.notificationAppOverrides) {
        sortedApps?.count { hub.isAppNotificationEnabled(it.packageName) } ?: 0
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Berechtigung", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                        Text(
                            text = if (notifyAccessGranted) "Freigabe OK" else "Freigabe fehlt",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (notifyAccessGranted) Color(0xFF34D399) else Color(0xFFF87171)
                        )
                    }
                    SwitchRow(
                        title = "Benachrichtigungen",
                        subtitle = "Leitet Benachrichtigungen gewählter Apps an die GT 2 Pro weiter.",
                        checked = hub.notificationBridgeEnabled,
                        onCheckedChange = { store.setNotificationBridgeEnabled(it) }
                    )
                    if (!notifyAccessGranted) {
                        Button(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Benachrichtigungszugriff aktivieren")
                        }
                        Text(
                            "Bei per APK installierten Apps: App-Info → ⋮ → Eingeschränkte Einstellungen zulassen",
                            fontSize = 12.sp,
                            color = Color(0xFFFBBF24)
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                            data = Uri.fromParts("package", context.packageName, null)
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("App-Info öffnen")
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    label = { Text("App suchen") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = if (sortedApps != null) "$activeCount von ${sortedApps.size} aktiv" else "Lade Apps...",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFD1D5DB)
                    )
                    Row {
                        TextButton(
                            onClick = {
                                store.setAppNotificationsEnabled(filteredApps.map { it.packageName }, true)
                            },
                            enabled = filteredApps.isNotEmpty()
                        ) {
                            Text("Alle an")
                        }
                        TextButton(
                            onClick = {
                                store.setAppNotificationsEnabled(filteredApps.map { it.packageName }, false)
                            },
                            enabled = filteredApps.isNotEmpty()
                        ) {
                            Text("Alle aus")
                        }
                    }
                }
            }
        }

        if (sortedApps == null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { entry ->
                NotificationAppRow(
                    entry = entry,
                    checked = hub.isAppNotificationEnabled(entry.packageName),
                    bridgeEnabled = hub.notificationBridgeEnabled,
                    iconCache = iconCache,
                    onToggle = { enabled ->
                        store.setAppNotificationEnabled(entry.packageName, enabled)
                    }
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Text(
                    "Weitergeleitet: ${hub.notificationsForwardedCount} · Inhalte werden nicht protokolliert",
                    fontSize = 11.sp,
                    color = Color(0xFF9CA3AF)
                )
                OutlinedButton(
                    onClick = { bleManager.sendTestWhatsAppNotification() },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Test-Nachricht (WhatsApp) an Uhr senden")
                }
            }
        }
    }
}

@Composable
private fun NotificationAppRow(
    entry: NotificationAppEntry,
    checked: Boolean,
    bridgeEnabled: Boolean,
    iconCache: MutableMap<String, ImageBitmap?>,
    onToggle: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val bmp by produceState<ImageBitmap?>(iconCache[entry.packageName], entry.packageName) {
        if (iconCache.containsKey(entry.packageName)) {
            value = iconCache[entry.packageName]
        } else {
            val loaded = withContext(Dispatchers.IO) {
                runCatching {
                    context.packageManager.getApplicationIcon(entry.packageName)
                        .toBitmap(96, 96)
                        .asImageBitmap()
                }.getOrNull()
            }
            iconCache[entry.packageName] = loaded
            value = loaded
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!,
                    contentDescription = entry.label,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF1F2937)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Apps, contentDescription = null, tint = Color(0xFF9CA3AF))
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    entry.label,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color(0xFFF9FAFB),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    entry.packageName,
                    fontSize = 11.sp,
                    color = Color(0xFF9CA3AF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Switch(
                checked = checked,
                enabled = bridgeEnabled,
                onCheckedChange = onToggle
            )
        }
    }
}

@Composable
internal fun HealthMonitoringScreen(
    hub: HubState,
    ble: BleUiState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Sensoren auf der GT 2 Pro (0x07)", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                SwitchRow(
                    title = "TruSleep Schlafanalyse (0x07/0x16)",
                    subtitle = "Schlafphasen-Tracking auf der Uhr aktivieren",
                    checked = hub.coreSleepEnabled,
                    onCheckedChange = {
                        store.setCoreSleepEnabled(it)
                        bleManager.applyHealthSensorSwitches()
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                SwitchRow(
                    title = "24h-Herzfrequenz (0x07/0x1C)",
                    subtitle = "Kontinuierliche Pulsmessung auf der Uhr aktivieren",
                    checked = hub.continuousHrEnabled,
                    onCheckedChange = {
                        store.setContinuousHrEnabled(it)
                        bleManager.applyHealthSensorSwitches()
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                SwitchRow(
                    title = "Automatische SpO2-Messung (0x07/0x22)",
                    subtitle = "Regelmäßige Blutsauerstoff-Messung auf der GT 2 Pro",
                    checked = hub.spo2AutoEnabled,
                    onCheckedChange = {
                        store.setSpo2AutoEnabled(it)
                        bleManager.applyHealthSensorSwitches()
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                SwitchRow(
                    title = "Automatischer Stresstest (0x20/0x06)",
                    subtitle = "Ganztägige HRV-Stressüberwachung aktivieren",
                    checked = hub.stressAutoEnabled,
                    onCheckedChange = {
                        store.setStressAutoEnabled(it)
                        bleManager.applyHealthSensorSwitches()
                    }
                )
                Button(
                    onClick = {
                        bleManager.syncWatchTimeNow()
                        bleManager.applyHealthSensorSwitches()
                        bleManager.refreshHealthFromWatch()
                    },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Health & Uhrzeit synchronisieren")
                }
            }
        }
    }
}

@Composable
internal fun WeatherSettingsScreen(
    hub: HubState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    var cityInput by remember(hub.weatherCity) { mutableStateOf(hub.weatherCity) }
    val timeFmt = remember { SimpleDateFormat("HH:mm", Locale.GERMANY) }
    val dateFmt = remember { SimpleDateFormat("dd.MM.yyyy", Locale.GERMANY) }
    val locationPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (ok) {
            store.setWeatherUseGps(true)
            bleManager.refreshAndPushWeather()
        } else {
            store.setWeatherUseGps(false)
            Toast.makeText(context, "Standortberechtigung nicht erteilt", Toast.LENGTH_SHORT).show()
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
                Text("Wetter-Sync (0x0F · Open-Meteo)", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
                if (hub.weather.hasValue) {
                    Text(
                        "${hub.weather.city}: ${hub.weather.temperatureC}°C (Max ${hub.weather.highC}° / Min ${hub.weather.lowC}°)",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFF9FAFB)
                    )
                    Text(
                        "Wind ${hub.weather.windKmh.roundToInt()} km/h · Vorhersage ${hub.weather.forecastDays.size} Tage · ${timeFmt.format(Date(hub.weather.updatedAtMs))}",
                        fontSize = 12.sp,
                        color = Color(0xFFD1D5DB)
                    )
                } else {
                    Text("Noch kein Wetter abgerufen.", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                }
                OutlinedTextField(
                    value = cityInput,
                    onValueChange = { cityInput = it },
                    label = { Text("Stadt für Wetter-Sync (Fallback)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                SwitchRow(
                    title = "Automatischer GPS-Standort",
                    subtitle = "Ermittelt den aktuellen Standort automatisch statt fester Stadt",
                    checked = hub.weatherUseGps,
                    onCheckedChange = { enabled ->
                        if (enabled) {
                            val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                            if (hasFine || hasCoarse) {
                                store.setWeatherUseGps(true)
                                bleManager.refreshAndPushWeather()
                            } else {
                                locationPermLauncher.launch(
                                    arrayOf(
                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                    )
                                )
                            }
                        } else {
                            store.setWeatherUseGps(false)
                        }
                    }
                )
                SwitchRow(
                    title = "Automatischer Wetter-Sync",
                    subtitle = "Aktualisiert regelmäßig Wetter & 7-Tage-Vorhersage auf der Uhr",
                    checked = hub.weatherEnabled,
                    onCheckedChange = { store.setWeatherEnabled(it) }
                )
                Button(
                    onClick = {
                        store.setWeatherCity(cityInput)
                        bleManager.refreshAndPushWeather()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Wetter jetzt aktualisieren & senden")
                }
                Text(
                    "Quelle: Open-Meteo (kostenlos, ohne Konto)",
                    fontSize = 11.sp,
                    color = Color(0xFF9CA3AF)
                )
            }
        }

        if (hub.weather.forecastDays.isNotEmpty()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Vorhersage", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
                    hub.weather.forecastDays.forEach { day ->
                        val dateStr = dateFmt.format(Date(day.timestampSec * 1000L))
                        Text(
                            "$dateStr: Max ${day.highC}°C / Min ${day.lowC}°C",
                            fontSize = 13.sp,
                            color = Color(0xFFD1D5DB)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun WatchAppSettingsScreen(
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

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { bleManager.requestSourceAppRefresh(forceNetwork = true) },
                modifier = Modifier.weight(1f)
            ) {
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

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("BeyondGlance Watch-App Sende-Intervall", fontWeight = FontWeight.SemiBold)
                Text(
                    if (hub.watchPushIntervalSeconds <= 0) {
                        "Aus: Keine automatischen P2P-Pings oder Pushes. Daten werden erst gesendet, wenn du die BeyondGlance-App auf der Uhr startest oder oben „An Uhr senden“ tippst."
                    } else {
                        "Aktiv: Automatischer P2P-Abgleich alle ${hub.watchPushIntervalSeconds} s (sobald die Watch-App geöffnet ist) sowie bei neuen Messwerten."
                    },
                    fontSize = 12.sp,
                    color = Color(0xFF9CA3AF)
                )
                val presets = listOf(
                    0 to "Aus (Manuell)",
                    15 to "15 s",
                    30 to "30 s",
                    60 to "1 Min",
                    300 to "5 Min",
                    900 to "15 Min"
                )
                presets.chunked(3).forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowItems.forEach { (sec, label) ->
                            FilterChip(
                                selected = hub.watchPushIntervalSeconds == sec,
                                onClick = { store.setWatchPushIntervalSeconds(sec) },
                                label = { Text(label, maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp)) {
                SwitchRow(
                    title = "Kombi-Benachrichtigung (Huawei Health)",
                    subtitle = "Schreibt Glukose + Marstek als Sammel-Notification, falls Huawei Health aktiv gekoppelt ist.",
                    checked = hub.mirrorNotificationEnabled,
                    onCheckedChange = { enabled ->
                        store.setMirrorNotificationEnabled(enabled)
                        if (enabled) app.updateMirrorNotificationIfEnabled()
                    }
                )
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
    }
}
