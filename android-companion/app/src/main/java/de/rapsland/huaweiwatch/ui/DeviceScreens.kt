package de.rapsland.huaweiwatch.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import de.rapsland.huaweiwatch.data.MarketOverviewParser
import de.rapsland.huaweiwatch.data.MarketOverviewSnapshot
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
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
import androidx.compose.runtime.LaunchedEffect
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
import de.rapsland.huaweiwatch.protocol.WatchBinParser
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
    store: HubStore,
    bleManager: HuaweiBleManager,
    onOpen: (Screen) -> Unit
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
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
                                text = if (ble.isPaired) strings.connected else strings.disconnected,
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
                        Text(
                            text = "Zuletzt voll geladen: ${formatLastFullCharge(hub.lastFullChargeMs)}",
                            fontSize = 11.sp,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }
                if (!ble.isPaired) {
                    Button(
                        onClick = { bleManager.connectLastWatchIfPossible() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(strings.connect)
                    }
                }
                HorizontalDivider(color = Color(0xFF1F2937))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { bleManager.setAutoReconnectEnabled(!hub.autoReconnectEnabled) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = hub.autoReconnectEnabled,
                        onCheckedChange = { bleManager.setAutoReconnectEnabled(it) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            strings.autoReconnectTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF9FAFB)
                        )
                        Text(
                            strings.autoReconnectSubtitle,
                            fontSize = 12.sp,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }
                HorizontalDivider(color = Color(0xFF1F2937))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { store.setConnectedNotificationEnabled(!hub.connectedNotificationEnabled) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = hub.connectedNotificationEnabled,
                        onCheckedChange = { store.setConnectedNotificationEnabled(it) }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            strings.connectedNotificationTitle,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFFF9FAFB)
                        )
                        Text(
                            strings.connectedNotificationSubtitle,
                            fontSize = 12.sp,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }
            }
        }

        SectionHeader(strings.deviceSettingsHeader)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color(0xFF111827)),
            shape = RoundedCornerShape(16.dp)
        ) {
            Column {
                MenuRow(
                    icon = Icons.Default.Notifications,
                    title = strings.notificationsTitle,
                    subtitle = notifySubtitle,
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.NOTIFICATIONS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Favorite,
                    title = strings.healthMonitoringTitle,
                    subtitle = "TruSleep, 24h-Puls, Auto-SpO2 & Stress",
                    iconTint = Color(0xFFF87171),
                    onClick = { onOpen(Screen.HEALTH_MONITORING) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.WbSunny,
                    title = strings.weatherTitle,
                    subtitle = if (!hub.weatherEnabled) {
                        strings.disabledLabel
                    } else if (hub.weatherUseGps) {
                        "${hub.weather.city.ifBlank { "GPS" }} · GPS"
                    } else {
                        "${hub.weatherCity} · Open-Meteo"
                    },
                    iconTint = Color(0xFFFBBF24),
                    onClick = { onOpen(Screen.WEATHER) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                val watchAppsSub = buildList {
                    if (hub.libreAppEnabled) add("Libre (${if (hub.libreSyncIntervalMinutes > 0) "${hub.libreSyncIntervalMinutes}m" else strings.manualOnly})")
                    if (hub.marstekAppEnabled) add("Marstek (${if (hub.marstekSyncIntervalMinutes > 0) "${hub.marstekSyncIntervalMinutes}m" else strings.manualOnly})")
                    if (hub.sleepAppEnabled) {
                        val sm = when (hub.sleepSyncMode) {
                            0 -> strings.sleepModeAwake
                            1 -> "%02d:%02d".format(hub.sleepSyncHour, hub.sleepSyncMinute)
                            else -> strings.manualOnly
                        }
                        add("${strings.sleepAppTitle} ($sm)")
                    }
                    if (hub.marketOverviewEnabled) add("Market")
                }.joinToString(" · ").ifBlank { strings.disabledLabel }
                MenuRow(
                    icon = Icons.Default.Tune,
                    title = strings.watchAppsMenuTitle,
                    subtitle = watchAppsSub,
                    iconTint = Color(0xFF34D399),
                    onClick = { onOpen(Screen.WATCH_APP) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Alarm,
                    title = strings.alarmsTitle,
                    subtitle = "${hub.alarms.size}/5",
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.ALARMS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                val powerSaverLabel = when (hub.powerSaverLevel) {
                    1 -> "Stufe 1: Leicht (ca. +20–30% Akku)"
                    2 -> "Stufe 2: Stark (ca. +45–60% Akku)"
                    3 -> "Stufe 3: Ultra (ca. +75–100% Akku)"
                    else -> "Aus (Normalbetrieb)"
                }
                MenuRow(
                    icon = Icons.Default.BatteryStd,
                    title = "Energiesparmodus",
                    subtitle = powerSaverLabel,
                    iconTint = if (hub.powerSaverLevel > 0) Color(0xFF34D399) else Color(0xFF9CA3AF),
                    onClick = { onOpen(Screen.POWER_SAVER) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.DoNotDisturbOn,
                    title = strings.dndGesturesTitle,
                    subtitle = if (hub.dndEnabled) "DND · ${strings.enabledLabel}" else "DND & Gestures",
                    iconTint = Color(0xFF818CF8),
                    onClick = { onOpen(Screen.DND_GESTURES) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.PhonelinkRing,
                    title = strings.findDeviceTitle,
                    subtitle = "GT 2 Pro / Phone",
                    iconTint = Color(0xFFFBBF24),
                    onClick = { onOpen(Screen.FIND_DEVICE) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.MusicNote,
                    title = strings.musicTitle,
                    subtitle = ble.activeMediaTitle.ifBlank { "MP3 & Media Bridge" },
                    iconTint = Color(0xFF34D399),
                    onClick = { onOpen(Screen.MUSIC) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Contacts,
                    title = strings.contactsTitle,
                    subtitle = "${hub.contacts.size}/10",
                    iconTint = Color(0xFF60A5FA),
                    onClick = { onOpen(Screen.CONTACTS) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.AutoMirrored.Filled.Reply,
                    title = strings.quickRepliesTitle,
                    subtitle = "${hub.quickReplies.size}",
                    iconTint = Color(0xFFA78BFA),
                    onClick = { onOpen(Screen.QUICK_REPLIES) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Download,
                    title = strings.installerTitle,
                    subtitle = "${ble.installedApps.size} Apps · ${ble.installedWatchFaces.size} Watchfaces",
                    iconTint = Color(0xFFA78BFA),
                    onClick = { onOpen(Screen.INSTALLER) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.SystemUpdate,
                    title = strings.firmwareTitle,
                    subtitle = ble.appPlatformText.ifBlank { "Hardware & System" },
                    iconTint = Color(0xFF9CA3AF),
                    onClick = { onOpen(Screen.FIRMWARE) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Schedule,
                    title = strings.syncTimeTitle,
                    subtitle = strings.syncTimeSubtitle,
                    iconTint = Color(0xFF60A5FA),
                    onClick = {
                        if (ble.isPaired) {
                            bleManager.syncWatchTimeNow()
                            Toast.makeText(context, strings.syncTimeTitle, Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, strings.connectWatchFirst, Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.Bluetooth,
                    title = strings.connectionTitle,
                    subtitle = ble.pairingStage.labelDe,
                    iconTint = Color(0xFF38BDF8),
                    onClick = { onOpen(Screen.CONNECTION) }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                MenuRow(
                    icon = Icons.Default.BluetoothDisabled,
                    title = strings.releaseHealthTitle,
                    subtitle = strings.releaseHealthSubtitle,
                    iconTint = Color(0xFFFBBF24),
                    onClick = {
                        bleManager.disconnectAndReleaseForHuaweiHealth()
                        Toast.makeText(context, strings.releaseHealthTitle, Toast.LENGTH_SHORT).show()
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
internal fun WatchAppSettingsScreen(
    hub: HubState,
    ble: BleUiState,
    store: HubStore,
    bleManager: HuaweiBleManager,
    app: BeyondGlanceApp
) {
    val context = LocalContext.current
    val strings = LocalStrings.current
    val libreBin = ble.bundledApps.firstOrNull { it.packageName == WatchBinParser.LIBRE_WATCH_PACKAGE }
    val marstekBin = ble.bundledApps.firstOrNull { it.packageName == WatchBinParser.MARSTEK_WATCH_PACKAGE }
    val sleepBin = ble.bundledApps.firstOrNull { it.packageName == WatchBinParser.SLEEP_WATCH_PACKAGE }
    val marketBin = ble.bundledApps.firstOrNull { it.packageName == WatchBinParser.MARKET_WATCH_PACKAGE }
    val libreInstalled = ble.installedApps.any {
        it.packageName == WatchBinParser.LIBRE_WATCH_PACKAGE ||
            WatchBinParser.LIBRE_WATCH_PACKAGE.startsWith(it.packageName) && it.packageName.length >= 28
    }
    val marstekInstalled = ble.installedApps.any {
        it.packageName == WatchBinParser.MARSTEK_WATCH_PACKAGE ||
            WatchBinParser.MARSTEK_WATCH_PACKAGE.startsWith(it.packageName) && it.packageName.length >= 28
    }
    val sleepInstalled = ble.installedApps.any {
        it.packageName == WatchBinParser.SLEEP_WATCH_PACKAGE ||
            WatchBinParser.SLEEP_WATCH_PACKAGE.startsWith(it.packageName) && it.packageName.length >= 28
    }
    val marketInstalled = ble.installedApps.any {
        it.packageName == WatchBinParser.MARKET_WATCH_PACKAGE ||
            WatchBinParser.MARKET_WATCH_PACKAGE.startsWith(it.packageName) && it.packageName.length >= 28
    }

    LaunchedEffect(ble.isPaired) {
        if (ble.isPaired) {
            bleManager.refreshInstalledApps()
        }
    }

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
                Text(strings.queryApps)
            }
            Button(
                onClick = {
                    if (ble.isPaired) {
                        bleManager.pushSnapshotToWatch(forceIfInactive = true)
                    } else {
                        Toast.makeText(context, strings.connectWatchFirst, Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981), contentColor = Color.Black)
            ) {
                Text(strings.sendToWatch, fontWeight = FontWeight.Bold)
            }
        }

        // Separate Watch Apps: Libre & Marstek (enable/disable + install + remove + manual sync)
        var pendingRemoveApp by remember { mutableStateOf<Pair<String, String>?>(null) }
        pendingRemoveApp?.let { (appLabel, pkgToRemove) ->
            AlertDialog(
                onDismissRequest = { pendingRemoveApp = null },
                title = { Text(strings.removeApp) },
                text = { Text("$appLabel ($pkgToRemove)") },
                confirmButton = {
                    Button(
                        onClick = {
                            bleManager.deleteWatchApp(pkgToRemove)
                            Toast.makeText(context, "${strings.removeApp}: $appLabel", Toast.LENGTH_SHORT).show()
                            pendingRemoveApp = null
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFDC2626),
                            contentColor = Color.White
                        )
                    ) {
                        Text(strings.removeApp)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingRemoveApp = null }) {
                        Text(strings.cancel)
                    }
                }
            )
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(strings.watchAppsSectionTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))

                val libreInstalledApp = ble.installedApps.firstOrNull { it.packageName == WatchBinParser.LIBRE_WATCH_PACKAGE }
                val marstekInstalledApp = ble.installedApps.firstOrNull { it.packageName == WatchBinParser.MARSTEK_WATCH_PACKAGE }
                val sleepInstalledApp = ble.installedApps.firstOrNull { it.packageName == WatchBinParser.SLEEP_WATCH_PACKAGE }
                val marketInstalledApp = ble.installedApps.firstOrNull { it.packageName == WatchBinParser.MARKET_WATCH_PACKAGE }

                // Libre Watch App
                SwitchRow(
                    title = "${strings.libreAppTitle} (${if (libreInstalled) strings.installedLabel else strings.notInstalledLabel})",
                    subtitle = String.format(strings.libreAppDesc, hub.libreSyncIntervalMinutes.coerceAtLeast(1)),
                    checked = hub.libreAppEnabled,
                    onCheckedChange = { store.setLibreAppEnabled(it) }
                )
                WatchAppVersionBadgeRow(
                    installed = libreInstalled,
                    installedVersion = libreInstalledApp?.version?.takeIf { it.isNotBlank() && it != "aktiv" },
                    latestVersion = libreBin?.versionName?.takeIf { it.isNotBlank() },
                    strings = strings
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { bleManager.manualSyncLibreToWatch() },
                        enabled = hub.libreAppEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.syncNow, maxLines = 1)
                    }
                    if (libreBin != null) {
                        Button(
                            onClick = { bleManager.installWatchApp(libreBin) },
                            enabled = ble.isPaired && hub.libreAppEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(strings.installApp, maxLines = 1)
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        pendingRemoveApp = strings.libreAppTitle to WatchBinParser.LIBRE_WATCH_PACKAGE
                    },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                    border = BorderStroke(1.dp, if (ble.isPaired) Color(0xFF7F1D1D) else Color(0xFF1F2937))
                ) {
                    Text(strings.removeApp, maxLines = 1)
                }

                HorizontalDivider(color = Color(0xFF1F2937))

                // Marstek Watch App
                SwitchRow(
                    title = "${strings.marstekAppTitle} (${if (marstekInstalled) strings.installedLabel else strings.notInstalledLabel})",
                    subtitle = strings.marstekAppDesc,
                    checked = hub.marstekAppEnabled,
                    onCheckedChange = { store.setMarstekAppEnabled(it) }
                )
                WatchAppVersionBadgeRow(
                    installed = marstekInstalled,
                    installedVersion = marstekInstalledApp?.version?.takeIf { it.isNotBlank() && it != "aktiv" },
                    latestVersion = marstekBin?.versionName?.takeIf { it.isNotBlank() },
                    strings = strings
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { bleManager.manualSyncMarstekToWatch() },
                        enabled = hub.marstekAppEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.syncNow, maxLines = 1)
                    }
                    if (marstekBin != null) {
                        Button(
                            onClick = { bleManager.installWatchApp(marstekBin) },
                            enabled = ble.isPaired && hub.marstekAppEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(strings.installApp, maxLines = 1)
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        pendingRemoveApp = strings.marstekAppTitle to WatchBinParser.MARSTEK_WATCH_PACKAGE
                    },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                    border = BorderStroke(1.dp, if (ble.isPaired) Color(0xFF7F1D1D) else Color(0xFF1F2937))
                ) {
                    Text(strings.removeApp, maxLines = 1)
                }

                HorizontalDivider(color = Color(0xFF1F2937))

                // Sleep Watch App (3 Screens: Score & Phases, Night Hypnogram, 7-Day Bars)
                SwitchRow(
                    title = "${strings.sleepAppTitle} (${if (sleepInstalled) strings.installedLabel else strings.notInstalledLabel})",
                    subtitle = strings.sleepAppDesc,
                    checked = hub.sleepAppEnabled,
                    onCheckedChange = { store.setSleepAppEnabled(it) }
                )
                WatchAppVersionBadgeRow(
                    installed = sleepInstalled,
                    installedVersion = sleepInstalledApp?.version?.takeIf { it.isNotBlank() && it != "aktiv" },
                    latestVersion = sleepBin?.versionName?.takeIf { it.isNotBlank() },
                    strings = strings
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { bleManager.manualSyncSleepToWatch() },
                        enabled = ble.isPaired && hub.sleepAppEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.syncNow, maxLines = 1)
                    }
                    if (sleepBin != null) {
                        Button(
                            onClick = { bleManager.installWatchApp(sleepBin) },
                            enabled = ble.isPaired && hub.sleepAppEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(strings.installApp, maxLines = 1)
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        pendingRemoveApp = strings.sleepAppTitle to WatchBinParser.SLEEP_WATCH_PACKAGE
                    },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                    border = BorderStroke(1.dp, if (ble.isPaired) Color(0xFF7F1D1D) else Color(0xFF1F2937))
                ) {
                    Text(strings.removeApp, maxLines = 1)
                }

                HorizontalDivider(color = Color(0xFF1F2937))

                // Market Watch App (3 Screens: Märkte, MSCI World, MSCI Semi; pull-only from BeyondGlance cache)
                SwitchRow(
                    title = "Börsenübersicht (${if (marketInstalled) strings.installedLabel else strings.notInstalledLabel})",
                    subtitle = "3 Seiten (Märkte, MSCI World, MSCI Semi) · Pull-only beim Öffnen/Tippen (de.rapsland.beyondglance.market).",
                    checked = hub.marketOverviewEnabled,
                    onCheckedChange = { store.setMarketOverviewEnabled(it) }
                )
                WatchAppVersionBadgeRow(
                    installed = marketInstalled,
                    installedVersion = marketInstalledApp?.version?.takeIf { it.isNotBlank() && it != "aktiv" },
                    latestVersion = marketBin?.versionName?.takeIf { it.isNotBlank() },
                    strings = strings
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { bleManager.manualSyncMarketToWatch() },
                        enabled = hub.marketOverviewEnabled,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(strings.syncNow, maxLines = 1)
                    }
                    if (marketBin != null) {
                        Button(
                            onClick = { bleManager.installWatchApp(marketBin) },
                            enabled = ble.isPaired && hub.marketOverviewEnabled,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(strings.installApp, maxLines = 1)
                        }
                    }
                }
                OutlinedButton(
                    onClick = {
                        pendingRemoveApp = "Börsenübersicht" to WatchBinParser.MARKET_WATCH_PACKAGE
                    },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFF87171)),
                    border = BorderStroke(1.dp, if (ble.isPaired) Color(0xFF7F1D1D) else Color(0xFF1F2937))
                ) {
                    Text(strings.removeApp, maxLines = 1)
                }

                if (ble.uploadProgress != null || !ble.installStatusText.isNullOrBlank()) {
                    HorizontalDivider(color = Color(0xFF1F2937))
                    ble.installStatusText?.let { statusTxt ->
                        val statusColor = when {
                            statusTxt.contains("fehlgeschlagen", ignoreCase = true) || statusTxt.contains("Fehler", ignoreCase = true) -> Color(0xFFF87171)
                            statusTxt.contains("INSTALLIERT", ignoreCase = true) || statusTxt.contains("Deinstalliert", ignoreCase = true) -> Color(0xFF34D399)
                            else -> Color(0xFF38BDF8)
                        }
                        Text(statusTxt, fontSize = 12.sp, color = statusColor)
                    }
                }

                if (libreBin == null || marstekBin == null || sleepBin == null) {
                    HorizontalDivider(color = Color(0xFF1F2937))
                    Text(strings.profileHintTitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFFBBF24))
                    Text(strings.profileHintBody, fontSize = 11.sp, color = Color(0xFF9CA3AF))
                }
            }
        }

        // Power & Sync Optimization (Libre 20m / instant on open; Marstek 30m / manual)
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(strings.powerSectionTitle, fontWeight = FontWeight.SemiBold, color = Color(0xFF34D399))
                Text(strings.powerSectionDesc, fontSize = 12.sp, color = Color(0xFF9CA3AF))

                Text(strings.libreIntervalLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF9FAFB))
                val librePresets = listOf(
                    0 to strings.manualOnly,
                    10 to String.format(strings.everyMinutes, 10),
                    20 to String.format(strings.everyMinutes, 20),
                    30 to String.format(strings.everyMinutes, 30)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    librePresets.forEach { (mins, label) ->
                        FilterChip(
                            selected = hub.libreSyncIntervalMinutes == mins,
                            onClick = { store.setLibreSyncIntervalMinutes(mins) },
                            label = { Text(label, maxLines = 1, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Text(strings.marstekIntervalLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF9FAFB))
                val marstekPresetsRow1 = listOf(
                    0 to strings.manualOnly,
                    30 to "0,5 h",
                    60 to "1 h",
                    120 to "2 h"
                )
                val marstekPresetsRow2 = listOf(
                    240 to "4 h",
                    480 to "8 h",
                    720 to "12 h",
                    1440 to "24 h"
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    marstekPresetsRow1.forEach { (mins, label) ->
                        FilterChip(
                            selected = hub.marstekSyncIntervalMinutes == mins,
                            onClick = { store.setMarstekSyncIntervalMinutes(mins) },
                            label = { Text(label, maxLines = 1, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    marstekPresetsRow2.forEach { (mins, label) ->
                        FilterChip(
                            selected = hub.marstekSyncIntervalMinutes == mins,
                            onClick = { store.setMarstekSyncIntervalMinutes(mins) },
                            label = { Text(label, maxLines = 1, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = Color(0xFF1F2937))

                // Sleep Morning-Once Push (Default: when awake; or fixed morning time; or manual)
                Text(strings.sleepSyncLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF9FAFB))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        0 to strings.sleepModeAwake,
                        1 to strings.sleepModeTime,
                        2 to strings.manualOnly
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = hub.sleepSyncMode == mode,
                            onClick = { store.setSleepSyncMode(mode) },
                            label = { Text(label, maxLines = 1, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                if (hub.sleepSyncMode == 1) {
                    val timePresets = listOf(
                        (8 to 0) to "08:00",
                        (9 to 0) to "09:00",
                        (10 to 0) to "10:00",
                        (11 to 0) to "11:00"
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        timePresets.forEach { (hm, label) ->
                            FilterChip(
                                selected = hub.sleepSyncHour == hm.first && hub.sleepSyncMinute == hm.second,
                                onClick = { store.setSleepSyncTime(hm.first, hm.second) },
                                label = { Text(label, maxLines = 1, fontSize = 12.sp) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(onClick = {
                            val total = (hub.sleepSyncHour * 60 + hub.sleepSyncMinute - 15 + 1440) % 1440
                            store.setSleepSyncTime(total / 60, total % 60)
                        }) { Text("-15m") }
                        Text(
                            "%02d:%02d".format(hub.sleepSyncHour, hub.sleepSyncMinute),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF818CF8)
                        )
                        OutlinedButton(onClick = {
                            val total = (hub.sleepSyncHour * 60 + hub.sleepSyncMinute + 15) % 1440
                            store.setSleepSyncTime(total / 60, total % 60)
                        }) { Text("+15m") }
                    }
                }
                if (hub.sleepLastPushedDateIso.isNotBlank()) {
                    Text(
                        "Letzter Schlaf-Push: ${hub.sleepLastPushedDateIso}",
                        fontSize = 11.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SwitchRow(
                    title = "Börsenübersicht (MarketWatch Pro)",
                    subtitle = "Empfängt 09:00, 15:45 & 22:00 (Europe/Berlin) per Broadcast. Keine eigene Kursabfrage in BeyondGlance.",
                    checked = hub.marketOverviewEnabled,
                    onCheckedChange = { store.setMarketOverviewEnabled(it) }
                )
                if (hub.marketOverviewEnabled) {
                    MarketOverviewPreviewSection(hub.marketOverview)
                    Button(
                        onClick = { bleManager.manualSyncMarketToWatch() },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Jetzt synchronisieren (MarketWatch → Uhr)")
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

@Composable
internal fun MarketOverviewPreviewSection(snapshot: MarketOverviewSnapshot) {
    if (!snapshot.hasValue) {
        Text(
            "Noch kein Stand aus MarketWatch Pro empfangen. In MarketWatch → Einstellungen → „BeyondGlance – Börsenübersicht“ aktivieren oder „Jetzt testen“ drücken.",
            fontSize = 12.sp,
            color = Color(0xFF9CA3AF)
        )
        return
    }
    val berlin = java.time.ZoneId.of("Europe/Berlin")
    val refDay = java.time.Instant.ofEpochMilli(snapshot.fetchedAtMs).atZone(berlin).toLocalDate()
    val page1 = snapshot.items.filter { it.page == 1 }
    val page2 = snapshot.items.firstOrNull { it.page == 2 }
    val page3 = snapshot.items.firstOrNull { it.page == 3 }

    fun bpColor(bp: Int?): Color = when (MarketOverviewParser.roundedSign(bp)) {
        1 -> Color(0xFF34D399)
        -1 -> Color(0xFFF87171)
        else -> Color(0xFFD1D5DB)
    }

    // Seite 1 · Märkte (4 Zeilen, Wert rechtsbündig + eigener Kursstand)
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = Color(0xFF0B1220),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Seite 1 · Märkte", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF9CA3AF))
            page1.forEach { item ->
                val fresh = MarketOverviewParser.formatRowFreshness(item.asOfMs, refDay)
                val staleSuffix = if (item.staleFallback || item.status == "STALE") " · alt" else ""
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(item.label, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF9FAFB))
                        Text("$fresh$staleSuffix", fontSize = 10.sp, color = Color(0xFF9CA3AF))
                    }
                    Text(
                        text = MarketOverviewParser.formatChangeBp(item.changeBp),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = bpColor(item.changeBp)
                    )
                }
            }
        }
    }

    // Seite 2 · MSCI World & Seite 3 · MSCI Semi
    listOf("Seite 2 · MSCI World" to page2, "Seite 3 · MSCI Semi" to page3).forEach { (header, item) ->
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFF0B1220),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(header, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF9CA3AF))
                if (item == null || item.status == "NO_SOURCE") {
                    Text("Keine Kursquelle", fontSize = 14.sp, color = Color(0xFF9CA3AF))
                } else {
                    val kindTag = if (item.kind == "ETF") "${item.label} · ${item.currency}" else "${item.label} · ${item.currency}"
                    Text(kindTag, fontSize = 12.sp, color = Color(0xFFD1D5DB))
                    Text(
                        text = MarketOverviewParser.formatChangeBp(item.changeBp),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = bpColor(item.changeBp)
                    )
                    val statusNote = when (item.status) {
                        "PRELIMINARY" -> " (vorläufig)"
                        "STALE" -> " (letzter gültiger Stand)"
                        "ERROR" -> " (Abruffehler)"
                        else -> ""
                    }
                    Text(
                        text = "${MarketOverviewParser.formatFullStand(item.asOfMs)}$statusNote",
                        fontSize = 11.sp,
                        color = Color(0xFF9CA3AF)
                    )
                }
            }
        }
    }
    Text(
        text = "Slot: ${snapshot.slot.ifBlank { "–" }} · P2P-Größe: ${MarketOverviewParser.buildWatchP2pPayloadJson(snapshot).toString().toByteArray(Charsets.UTF_8).size} B",
        fontSize = 10.sp,
        color = Color(0xFF6B7280)
    )
}

@Composable
private fun WatchAppVersionBadgeRow(
    installed: Boolean,
    installedVersion: String?,
    latestVersion: String?,
    strings: AppStrings
) {
    val watchText = when {
        !installed -> strings.notInstalledLabel
        !installedVersion.isNullOrBlank() -> "v$installedVersion"
        else -> strings.versionUnknown
    }
    val latestText = if (!latestVersion.isNullOrBlank()) "v$latestVersion" else "—"
    val isUpToDate = installed && !installedVersion.isNullOrBlank() && installedVersion == latestVersion
    val hasUpdate = installed && !latestVersion.isNullOrBlank() && installedVersion != latestVersion

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF0F172A), RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                "${strings.watchVersionLabel}: $watchText",
                fontSize = 12.sp,
                color = if (installed) Color(0xFFE5E7EB) else Color(0xFF9CA3AF)
            )
            Text(
                "${strings.latestVersionLabel}: $latestText",
                fontSize = 12.sp,
                color = Color(0xFF38BDF8)
            )
        }
        when {
            isUpToDate -> {
                Text(
                    strings.upToDateLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF34D399)
                )
            }
            hasUpdate -> {
                Text(
                    strings.updateAvailableLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFFBBF24)
                )
            }
        }
    }
}

private data class PowerSaverTier(
    val level: Int,
    val title: String,
    val savingsBadge: String,
    val accent: Color,
    val summary: String,
    val disabledItems: List<String>,
    val keptItems: List<String>
)

@Composable
internal fun PowerSaverScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val tiers = remember {
        listOf(
            PowerSaverTier(
                level = 0,
                title = "Aus (Normalbetrieb)",
                savingsBadge = "0% Ersparnis",
                accent = Color(0xFF9CA3AF),
                summary = "Stellt deine normalen Sensor- und Sync-Einstellungen wieder her.",
                disabledItems = emptyList(),
                keptItems = listOf("Alle persönlich aktivierten Sensoren, Benachrichtigungen & Sync-Intervalle")
            ),
            PowerSaverTier(
                level = 1,
                title = "Stufe 1: Leicht (Alltag)",
                savingsBadge = "+20–30% Laufzeit",
                accent = Color(0xFF38BDF8),
                summary = "Schaltet stromhungrige Hintergrund-Sensoren ab, ohne den Alltag einzuschränken.",
                disabledItems = listOf("Auto-SpO2", "Auto-Stress", "Aktivitätserinnerung", "BT-Verlust-Alarm"),
                keptItems = listOf("24h-Puls", "TruSleep", "Handgelenk drehen", "Benachrichtigungen", "Wetter")
            ),
            PowerSaverTier(
                level = 2,
                title = "Stufe 2: Stark (Ausgewogen)",
                savingsBadge = "+45–60% Laufzeit",
                accent = Color(0xFFFBBF24),
                summary = "Reduziert OLED-Wakeups, Schlaf-Dauer-PPG und Hintergrund-Syncs deutlich.",
                disabledItems = listOf("Handgelenk drehen (OLED nur per Taste)", "TruSleep", "Auto-SpO2 & Stress", "Wetter-Sync", "Auto-Sync für Libre/Marstek (nur manuell)"),
                keptItems = listOf("24h-Puls", "Benachrichtigungen", "Health-Sync alle 2 Std.")
            ),
            PowerSaverTier(
                level = 3,
                title = "Stufe 3: Ultra (Minimalverbrauch)",
                savingsBadge = "+75–100% Laufzeit",
                accent = Color(0xFF34D399),
                summary = "Maximaler Energiesparmodus — Uhr verbraucht absolutes Minimum.",
                disabledItems = listOf("24h-Puls", "TruSleep", "Auto-SpO2 & Stress", "Handgelenk drehen", "Benachrichtigungen", "Wetter & alle Hintergrund-Syncs"),
                keptItems = listOf("Uhrzeit & Schritte", "Wecker", "Manuelle Messungen & manueller Sync")
            )
        )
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
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Akku & Laufzeit optimieren", color = Color(0xFF34D399), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Wähle eine Energiesparstufe. Die App schaltet die entsprechenden Sensoren direkt auf der Uhr um und reduziert BLE-Syncs. Beim Zurückschalten auf „Aus“ werden deine vorherigen Einstellungen wiederhergestellt.",
                    fontSize = 12.sp,
                    color = Color(0xFFD1D5DB)
                )
                Text(
                    "Aktueller Akku: ${ble.batteryLevel?.let { "$it%" } ?: "--"} · Zuletzt voll geladen: ${formatLastFullCharge(hub.lastFullChargeMs)}",
                    fontSize = 12.sp,
                    color = Color(0xFF9CA3AF)
                )
            }
        }

        tiers.forEach { tier ->
            val selected = hub.powerSaverLevel == tier.level
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { bleManager.setPowerSaverLevel(tier.level) },
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) Color(0xFF17253B) else Color(0xFF111827)
                ),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(CircleShape)
                                    .background(if (selected) tier.accent else Color(0xFF374151))
                            )
                            Text(
                                tier.title,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFF9FAFB)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(tier.accent.copy(alpha = 0.18f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                tier.savingsBadge,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = tier.accent
                            )
                        }
                    }

                    Text(tier.summary, fontSize = 12.sp, color = Color(0xFFD1D5DB))

                    if (tier.disabledItems.isNotEmpty()) {
                        Text(
                            "Deaktiviert: ${tier.disabledItems.joinToString(" · ")}",
                            fontSize = 11.sp,
                            color = Color(0xFFFCA5A5)
                        )
                    }
                    if (tier.keptItems.isNotEmpty()) {
                        Text(
                            "Bleibt aktiv: ${tier.keptItems.joinToString(" · ")}",
                            fontSize = 11.sp,
                            color = Color(0xFFA7F3D0)
                        )
                    }
                }
            }
        }

        if (!ble.isPaired) {
            Text(
                "Hinweis: Uhr ist aktuell nicht verbunden. Die gewählte Stufe wird gespeichert und beim nächsten Verbinden automatisch auf die Uhr übertragen.",
                fontSize = 12.sp,
                color = Color(0xFFFBBF24)
            )
        }
    }
}
