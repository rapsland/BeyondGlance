package de.rapsland.huaweiwatch.ui

import android.app.Activity
import android.content.Intent
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.rapsland.huaweiwatch.ble.BleUiState
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.FavoriteContact
import de.rapsland.huaweiwatch.data.HubState
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.data.WatchAlarmItem
import de.rapsland.huaweiwatch.service.WatchNotificationListenerService
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlarmsScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    var newHour by remember { mutableIntStateOf(7) }
    var newMin by remember { mutableIntStateOf(0) }
    var newLabel by remember { mutableStateOf("Wecker") }
    var newMask by remember { mutableIntStateOf(0x1F) } // Mo–Fr

    val weekdayLabels = listOf("Mo", "Di", "Mi", "Do", "Fr", "Sa", "So")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Wecker auf der GT 2 Pro (0x08/0x01 · max. 5)", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                if (hub.alarms.isEmpty()) {
                    Text("Noch keine Wecker angelegt.", fontSize = 13.sp, color = Color(0xFF9CA3AF))
                } else {
                    hub.alarms.forEachIndexed { idx, alarm ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    String.format(Locale.GERMANY, "%02d:%02d", alarm.hour, alarm.minute),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFF9FAFB)
                                )
                                val daysText = formatRepeatMask(alarm.repeatMask, weekdayLabels)
                                Text("${alarm.label} · $daysText", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Switch(
                                    checked = alarm.enabled,
                                    onCheckedChange = { checked ->
                                        val next = hub.alarms.toMutableList()
                                        next[idx] = alarm.copy(enabled = checked)
                                        bleManager.syncAlarmsNow(next)
                                    }
                                )
                                IconButton(onClick = {
                                    val next = hub.alarms.toMutableList().apply { removeAt(idx) }
                                    bleManager.syncAlarmsNow(next)
                                }) {
                                    Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color(0xFFF87171))
                                }
                            }
                        }
                        if (idx < hub.alarms.lastIndex) {
                            HorizontalDivider(color = Color(0xFF1F2937))
                        }
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Neuen Wecker hinzufügen", fontWeight = FontWeight.Bold, color = Color(0xFF34D399))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TimeAdjustColumn("Stunde", newHour, 0..23) { newHour = it }
                    TimeAdjustColumn("Minute", newMin, 0..59) { newMin = it }
                }
                OutlinedTextField(
                    value = newLabel,
                    onValueChange = { newLabel = it.take(24) },
                    label = { Text("Bezeichnung") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    weekdayLabels.forEachIndexed { bit, label ->
                        val active = (newMask and (1 shl bit)) != 0
                        FilterChip(
                            selected = active,
                            onClick = { newMask = newMask xor (1 shl bit) },
                            label = { Text(label) }
                        )
                    }
                }
                Button(
                    onClick = {
                        if (hub.alarms.size >= 5) {
                            Toast.makeText(context, "Maximal 5 Wecker möglich", Toast.LENGTH_SHORT).show()
                        } else {
                            val item = WatchAlarmItem(
                                id = System.currentTimeMillis(),
                                hour = newHour,
                                minute = newMin,
                                repeatMask = newMask,
                                label = newLabel.ifBlank { "Wecker" },
                                enabled = true
                            )
                            bleManager.syncAlarmsNow(hub.alarms + item)
                        }
                    },
                    enabled = hub.alarms.size < 5,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Text(" Wecker hinzufügen & senden")
                }
                OutlinedButton(
                    onClick = { bleManager.syncAlarmsNow(hub.alarms) },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Alle Wecker an Uhr senden")
                }
            }
        }
    }
}

@Composable
internal fun DndAndGesturesScreen(
    hub: HubState,
    ble: BleUiState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    var dndEnabled by remember(hub.dndEnabled) { mutableStateOf(hub.dndEnabled) }
    var dndAllDay by remember(hub.dndAllDay) { mutableStateOf(hub.dndAllDay) }
    var startHour by remember(hub.dndStartHour) { mutableIntStateOf(hub.dndStartHour) }
    var startMin by remember(hub.dndStartMin) { mutableIntStateOf(hub.dndStartMin) }
    var endHour by remember(hub.dndEndHour) { mutableIntStateOf(hub.dndEndHour) }
    var endMin by remember(hub.dndEndMin) { mutableIntStateOf(hub.dndEndMin) }
    var syncPhone by remember(hub.dndSyncFromPhone) { mutableStateOf(hub.dndSyncFromPhone) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Nicht stören (DND · 0x01/0x0C)", color = Color(0xFF818CF8), fontWeight = FontWeight.Bold)
                SwitchRow(
                    title = "Nicht stören auf der Uhr",
                    subtitle = "Unterdrückt Hinweise & Vibration auf der GT 2 Pro",
                    checked = dndEnabled,
                    onCheckedChange = {
                        dndEnabled = it
                        bleManager.applyDndNow(it, dndAllDay, startHour, startMin, endHour, endMin, syncPhone)
                    }
                )
                SwitchRow(
                    title = "Ganztägig",
                    subtitle = "00:00 – 23:59 statt Zeitplan",
                    checked = dndAllDay,
                    onCheckedChange = {
                        dndAllDay = it
                        bleManager.applyDndNow(dndEnabled, it, startHour, startMin, endHour, endMin, syncPhone)
                    }
                )
                if (!dndAllDay) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TimeAdjustColumn("Start h", startHour, 0..23) { startHour = it }
                        TimeAdjustColumn("Start m", startMin, 0..59) { startMin = it }
                        TimeAdjustColumn("Ende h", endHour, 0..23) { endHour = it }
                        TimeAdjustColumn("Ende m", endMin, 0..59) { endMin = it }
                    }
                }
                SwitchRow(
                    title = "Mit Android Nicht-stören synchronisieren",
                    subtitle = "Übernimmt den Smartphone-DND-Status automatisch",
                    checked = syncPhone,
                    onCheckedChange = {
                        syncPhone = it
                        bleManager.applyDndNow(dndEnabled, dndAllDay, startHour, startMin, endHour, endMin, it)
                    }
                )
                Button(
                    onClick = { bleManager.applyDndNow(dndEnabled, dndAllDay, startHour, startMin, endHour, endMin, syncPhone) },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("DND-Zeitplan an Uhr senden")
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Gesten & Erinnerungen", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                SwitchRow(
                    title = "Handgelenk heben zum Aktivieren (0x01/0x1B)",
                    subtitle = "Bildschirm beim Drehen des Handgelenks einschalten",
                    checked = hub.raiseToWakeEnabled,
                    onCheckedChange = {
                        store.setRaiseToWakeEnabled(it)
                        bleManager.applyDeviceGestureAndAlertsNow()
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                SwitchRow(
                    title = "Bewegungserinnerung (0x07/0x04)",
                    subtitle = "Stündliche Erinnerung bei längerem Sitzen",
                    checked = hub.sedentaryReminderEnabled,
                    onCheckedChange = {
                        store.setSedentaryReminderEnabled(it)
                        bleManager.applyDeviceGestureAndAlertsNow()
                    }
                )
                HorizontalDivider(color = Color(0xFF1F2937))
                SwitchRow(
                    title = "Bluetooth-Trennungsalarm (0x0B/0x03)",
                    subtitle = "Uhr vibriert bei Verbindungsverlust zum Smartphone",
                    checked = hub.btLostRemindEnabled,
                    onCheckedChange = {
                        store.setBtLostRemindEnabled(it)
                        bleManager.applyDeviceGestureAndAlertsNow()
                    }
                )
            }
        }
    }
}

@Composable
internal fun FindDeviceScreen(
    hub: HubState,
    ble: BleUiState,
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
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Uhr suchen (0x0B/0x02)", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                Text(
                    "Lässt die GT 2 Pro vibrieren und klingeln, damit du sie im Raum findest.",
                    fontSize = 13.sp,
                    color = Color(0xFFD1D5DB)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { bleManager.findWatch(true) },
                        enabled = ble.isPaired,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Uhr klingeln lassen")
                    }
                    OutlinedButton(
                        onClick = { bleManager.findWatch(false) },
                        enabled = ble.isPaired,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Stopp")
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Telefon suchen (0x0B/0x01)", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
                Text(
                    if (hub.isPhoneRinging) {
                        "Telefon-Suchalarm ist AKTIV! Tippe unten auf Stopp."
                    } else {
                        "Wenn du auf der GT 2 Pro „Telefon suchen“ startest, klingelt und vibriert dieses Smartphone (Auto-Stopp nach 15s)."
                    },
                    fontSize = 13.sp,
                    color = if (hub.isPhoneRinging) Color(0xFFF87171) else Color(0xFFD1D5DB)
                )
                if (hub.isPhoneRinging) {
                    Button(
                        onClick = { bleManager.stopPhoneRinging() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFF87171), contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Klingelton stoppen", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun MusicScreen(
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    LaunchedEffect(ble.isPaired) {
        bleManager.refreshMusicStorageAndState()
    }
    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = readUriBytes(context, uri)
            val name = queryFileName(context, uri) ?: "track.mp3"
            if (bytes != null) {
                bleManager.uploadMusicTrack(bytes, name)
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
                Text("Smartphone-Mediensteuerung (0x25)", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                Text(
                    "Aktiver Titel: ${ble.activeMediaTitle.ifBlank { "Keine Wiedergabe" }}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFFF9FAFB)
                )
                if (ble.activeMediaArtist.isNotBlank()) {
                    Text("Interpret: ${ble.activeMediaArtist}", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                }
                Text(
                    "Status: ${if (ble.activeMediaPlaying) "Wiedergabe" else "Pausiert / Gestoppt"}",
                    fontSize = 12.sp,
                    color = Color(0xFF9CA3AF)
                )
                Button(
                    onClick = { bleManager.refreshMusicStorageAndState() },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Medienstatus aktualisieren & senden")
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Musik auf GT 2 Pro übertragen (0x28 Typ 2)", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                ble.musicStorage?.let { st ->
                    Text(
                        "Uhrenspeicher: ${st.songCount}/${if (st.maxSongs > 0) st.maxSongs else 500} Titel · ${st.freeMB} MB frei",
                        fontSize = 13.sp,
                        color = Color(0xFFD1D5DB)
                    )
                } ?: Text(
                    "Unterstützte Formate: MP3, WAV, AAC, M4A, FLAC, OPUS",
                    fontSize = 12.sp,
                    color = Color(0xFF9CA3AF)
                )
                ble.uploadProgress?.let { p ->
                    LinearProgressIndicator(progress = { p.toFloat().coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                }
                if (ble.installStatusText.isNotBlank()) {
                    Text(ble.installStatusText, fontSize = 12.sp, color = Color(0xFFE5E7EB))
                }
                Button(
                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                    enabled = ble.isPaired && ble.uploadProgress == null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Audio-Datei auswählen & auf Uhr laden")
                }
            }
        }
    }
}

@Composable
internal fun ContactsScreen(
    hub: HubState,
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    var nameInput by remember { mutableStateOf("") }
    var phoneInput by remember { mutableStateOf("") }
    var tagInput by remember { mutableStateOf("Mobil") }

    val contactPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val uri = res.data?.data ?: return@rememberLauncherForActivityResult
        if (res.resultCode == Activity.RESULT_OK) {
            val cols = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            runCatching {
                context.contentResolver.query(uri, cols, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        nameInput = c.getString(0).orEmpty()
                        phoneInput = c.getString(1).orEmpty()
                    }
                }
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
                Text("Favoriten-Kontakte (0x03/0x01 · max. 10)", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                if (hub.contacts.isEmpty()) {
                    Text("Noch keine Kontakte hinterlegt.", fontSize = 13.sp, color = Color(0xFF9CA3AF))
                } else {
                    hub.contacts.forEachIndexed { idx, c ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(c.name, fontWeight = FontWeight.SemiBold, color = Color(0xFFF9FAFB))
                                Text("${c.phoneNumber} · ${c.tag}", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                            }
                            IconButton(onClick = {
                                val next = hub.contacts.toMutableList().apply { removeAt(idx) }
                                bleManager.syncContactsNow(next)
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color(0xFFF87171))
                            }
                        }
                        if (idx < hub.contacts.lastIndex) HorizontalDivider(color = Color(0xFF1F2937))
                    }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Kontakt hinzufügen", color = Color(0xFF34D399), fontWeight = FontWeight.Bold)
                OutlinedButton(
                    onClick = {
                        contactPicker.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Aus Telefonbuch wählen…")
                }
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it.take(30) },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = phoneInput,
                    onValueChange = { phoneInput = it.take(20) },
                    label = { Text("Telefonnummer") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it.take(16) },
                    label = { Text("Label (z. B. Mobil)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Button(
                    onClick = {
                        val cleanNum = phoneInput.trim()
                        if (cleanNum.isBlank()) {
                            Toast.makeText(context, "Bitte Telefonnummer angeben", Toast.LENGTH_SHORT).show()
                        } else if (hub.contacts.size >= 10) {
                            Toast.makeText(context, "Maximal 10 Kontakte möglich", Toast.LENGTH_SHORT).show()
                        } else {
                            val next = hub.contacts + FavoriteContact(
                                name = nameInput.trim().ifBlank { cleanNum },
                                phoneNumber = cleanNum,
                                tag = tagInput.trim().ifBlank { "Mobil" }
                            )
                            bleManager.syncContactsNow(next)
                            nameInput = ""
                            phoneInput = ""
                        }
                    },
                    enabled = hub.contacts.size < 10,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Kontakt speichern & an Uhr senden")
                }
                OutlinedButton(
                    onClick = { bleManager.syncContactsNow(hub.contacts) },
                    enabled = ble.isPaired,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Liste erneut an Uhr senden")
                }
            }
        }
    }
}

@Composable
internal fun QuickRepliesScreen(
    hub: HubState,
    store: HubStore,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    var newReply by remember { mutableStateOf("") }
    var pendingQuickReply by remember { mutableStateOf<Pair<String, WatchNotificationListenerService.ReplyTarget>?>(null) }
    val targets = WatchNotificationListenerService.replyableTargets()
    var selected by remember { mutableStateOf<WatchNotificationListenerService.ReplyTarget?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Schnellantwort-Vorlagen", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                Text(
                    if (targets.isEmpty()) "Keine Nachricht zum Antworten" else "Empfänger auswählen",
                    color = Color(0xFF9CA3AF)
                )
                targets.forEach { target ->
                    FilterChip(selected = selected == target, onClick = { selected = target },
                        label = { Text(target.sender) })
                }
                hub.quickReplies.forEachIndexed { idx, reply ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("${idx + 1}. $reply", modifier = Modifier.weight(1f), color = Color(0xFFF9FAFB))
                        OutlinedButton(
                            onClick = {
                                selected?.let { pendingQuickReply = reply to it }
                            },
                            enabled = selected in targets && hub.notificationBridgeEnabled
                        ) {
                            Text("Senden", fontSize = 11.sp)
                        }
                        IconButton(onClick = {
                            val next = hub.quickReplies.toMutableList().apply { removeAt(idx) }
                            store.updateQuickReplies(next)
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Löschen", tint = Color(0xFFF87171))
                        }
                    }
                }
                OutlinedTextField(
                    value = newReply,
                    onValueChange = { newReply = it.take(80) },
                    label = { Text("Neue Vorlage") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            val clean = newReply.trim()
                            if (clean.isNotEmpty()) {
                                store.updateQuickReplies(hub.quickReplies + clean)
                                newReply = ""
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Hinzufügen")
                    }
                    OutlinedButton(
                        onClick = { store.updateQuickReplies(HubState.DEFAULT_QUICK_REPLIES) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Standard")
                    }
                }
            }
        }
    }
    pendingQuickReply?.let { (reply, target) ->
        AlertDialog(
            onDismissRequest = { pendingQuickReply = null },
            title = { Text("Antwort senden?") },
            text = { Text("An ${target.sender} senden?\n\n$reply") },
            confirmButton = {
                Button(onClick = {
                    val sender = bleManager.sendQuickReply(reply, target)
                    Toast.makeText(context, if (sender != null) "Antwort an $sender gesendet" else "Nachricht nicht mehr verfügbar", Toast.LENGTH_SHORT).show()
                    pendingQuickReply = null
                }) { Text("Senden") }
            },
            dismissButton = {
                OutlinedButton(onClick = { pendingQuickReply = null }) { Text("Abbrechen") }
            }
        )
    }
}

@Composable
internal fun FirmwareScreen(
    ble: BleUiState,
    bleManager: HuaweiBleManager
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Geräte- & Firmware-Informationen", color = Color(0xFF38BDF8), fontWeight = FontWeight.Bold)
                Text("Modell: ${ble.connectedName ?: "Huawei Watch GT 2 Pro"}", color = Color(0xFFF9FAFB))
                if (ble.batteryLevel != null) {
                    Text("Akku: ${ble.batteryLevel}%", fontSize = 13.sp, color = Color(0xFF34D399))
                }
                if (ble.appPlatformText.isNotBlank()) {
                    Text("Plattform: ${ble.appPlatformText}", fontSize = 13.sp, color = Color(0xFFD1D5DB))
                }
                ble.watchUdid?.let {
                    Text("UDID: ${it.take(24)}…", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                }
                ble.watchInfoLines.forEach { line ->
                    Text(line, fontSize = 12.sp, color = Color(0xFFD1D5DB))
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF111827))) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Firmware OTA-Updates", color = Color(0xFFFBBF24), fontWeight = FontWeight.Bold)
                Text(
                    "Offizielle Huawei-Firmware-Pakete sind signiert und werden über die Huawei-Cloud bezogen. Du kannst die Uhr mit einem Tipp vorübergehend für Huawei Health freigeben.",
                    fontSize = 13.sp,
                    color = Color(0xFFD1D5DB)
                )
                Button(
                    onClick = {
                        bleManager.disconnectAndReleaseForHuaweiHealth()
                        Toast.makeText(context, "Für Huawei Health freigegeben", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Für Huawei Health freigeben (OTA-Update)")
                }
            }
        }
    }
}

@Composable
private fun TimeAdjustColumn(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 11.sp, color = Color(0xFF9CA3AF))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            OutlinedButton(onClick = {
                val next = if (value - 1 < range.first) range.last else value - 1
                onChange(next)
            }) { Text("-") }
            Text(String.format(Locale.GERMANY, "%02d", value), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF9FAFB))
            OutlinedButton(onClick = {
                val next = if (value + 1 > range.last) range.first else value + 1
                onChange(next)
            }) { Text("+") }
        }
    }
}

private fun formatRepeatMask(mask: Int, labels: List<String>): String {
    if (mask == 0) return "Einmalig"
    if ((mask and 0x7F) == 0x7F) return "Täglich"
    if ((mask and 0x7F) == 0x1F) return "Mo–Fr"
    return labels.filterIndexed { bit, _ -> (mask and (1 shl bit)) != 0 }.joinToString(", ")
}
