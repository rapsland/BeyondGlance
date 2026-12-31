package de.rapsland.huaweiwatch.service

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.ContactsContract
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.data.NotificationDefaults
import java.util.concurrent.ConcurrentHashMap

/**
 * Captures Android notifications (WhatsApp, Signal, Telegram, SMS, Email, Calls) and forwards them
 * directly to the GT 2 Pro via LinkLayer ServiceID `0x02` (`0x01` push, `0x06` dismiss).
 *
 * Privacy: Notification titles, senders, and message bodies are NEVER logged or persisted.
 */
class WatchNotificationListenerService : NotificationListenerService() {

    data class ReplyTarget(val key: String, val revision: Long, val sender: String)

    private data class ForwardedEntry(
        val watchId: Int,
        val msgType: Int,
        val fingerprint: Int,
        val timestampMs: Long
    )

    private val activeKeyMap = ConcurrentHashMap<String, ForwardedEntry>()
    private val pending = mutableMapOf<String, Long>()

    override fun onListenerDisconnected() {
        synchronized(replyableLock) {
            pending.clear()
            replyableNotifications.clear()
        }
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        synchronized(replyableLock) { replyableNotifications.removeAll { it.key == sbn.key } }
        val pkg = sbn.packageName ?: return
        val app = applicationContext as? BeyondGlanceApp ?: return
        val state = app.hubStore.state.value
        if (!state.notificationBridgeEnabled) return
        if (!app.bleManager.session.isPaired) return

        if (pkg == packageName || pkg == HUAWEI_HEALTH_PACKAGE) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        val isCall = notification.category == Notification.CATEGORY_CALL ||
            notification.category == Notification.CATEGORY_MISSED_CALL ||
            isDialerPackage(pkg)
        val isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0 ||
            (notification.flags and Notification.FLAG_FOREGROUND_SERVICE) != 0
        if (isOngoing && !isCall) return

        if (pkg !in state.seenNotificationPackages) {
            app.hubStore.recordSeenNotificationPackage(pkg)
        }
        if (!state.isAppNotificationEnabled(pkg)) {
            return
        }

        val extras = notification.extras ?: return
        val chat = pkg in setOf("com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca", "com.facebook.mlite")
        val rawTitle = cleanNotificationLabel(extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty())
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val normalText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        var body = (if (bigText.isNotEmpty()) bigText else normalText).take(512)
        if (rawTitle.isEmpty() && body.isEmpty()) return

        var title = rawTitle
        if (chat && !isCall) {
            val style = runCatching {
                androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notification)
            }.getOrNull()
            val person = style?.messages?.lastOrNull()?.person
            val group = style?.isGroupConversation == true
            title = chatTitle(rawTitle, person?.name?.toString(), group) { number ->
                lookupContactByPhone(number)
                    ?: (if (!group) resolveContactUri(person?.uri.orEmpty()) else null)
                    ?: (if (!group) resolveCallerDisplayName(extras, "", "") else null)
            }
        } else if (isCall || looksLikePhoneNumber(rawTitle)) {
            val resolvedName = resolveCallerDisplayName(extras, rawTitle, body)
            if (!resolvedName.isNullOrBlank()) {
                title = resolvedName
                if (body.isBlank() && looksLikePhoneNumber(rawTitle)) {
                    body = rawTitle
                }
            }
        }

        val appLabel = resolveAppLabel(pkg)
        val sender = (if (chat) appLabel else subText.ifBlank { appLabel }).take(64)
        val finalTitle = title.ifBlank { appLabel }.take(96)
        val nowMs = System.currentTimeMillis()
        val contentFingerprint = (pkg + "|" + finalTitle + "|" + body).hashCode()

        val postSec = ((sbn.postTime.takeIf { it > 0L } ?: nowMs) / 1000L).toInt()
        val revision = replyRevision.incrementAndGet()
        val previous = synchronized(replyableLock) {
            if (rawTitle.isNotBlank()) cacheReplyActionIfAvailable(sbn.key, pkg, "$finalTitle · $appLabel", notification)
            val prev = activeKeyMap[sbn.key]
            if (prev != null && prev.fingerprint == contentFingerprint && nowMs - prev.timestampMs < 3_000L) return
            pending[sbn.key] = revision
            activeKeyMap.remove(sbn.key)
        }
        previous?.let { app.bleManager.dismissPhoneNotification(it.watchId, it.msgType) }
        app.bleManager.forwardPhoneNotification(
            packageName = pkg,
            title = finalTitle,
            sender = sender,
            text = body,
            timestampSec = postSec,
            onSent = { watchId, msgType ->
                val current = synchronized(replyableLock) {
                    if (pending[sbn.key] != revision) false else {
                        pending.remove(sbn.key)
                        activeKeyMap[sbn.key] = ForwardedEntry(watchId, msgType, contentFingerprint, nowMs)
                        true
                    }
                }
                if (!current) {
                    app.bleManager.dismissPhoneNotification(watchId, msgType)
                }
            }
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val entry = synchronized(replyableLock) {
            pending.remove(sbn.key)
            replyableNotifications.removeAll { it.key == sbn.key }
            activeKeyMap.remove(sbn.key)
        } ?: return
        val app = applicationContext as? BeyondGlanceApp ?: return
        app.bleManager.dismissPhoneNotification(entry.watchId, entry.msgType)
    }

    override fun onInterruptionFilterChanged(interruptionFilter: Int) {
        val app = applicationContext as? BeyondGlanceApp ?: return
        val state = app.hubStore.state.value
        if (!state.dndSyncFromPhone) return
        val dndActive = when (interruptionFilter) {
            INTERRUPTION_FILTER_NONE,
            INTERRUPTION_FILTER_PRIORITY,
            INTERRUPTION_FILTER_ALARMS -> true
            INTERRUPTION_FILTER_ALL -> false
            else -> return
        }
        if (state.dndEnabled != dndActive) {
            app.hubStore.updateDndSettings(
                enabled = dndActive,
                allDay = state.dndAllDay,
                startHour = state.dndStartHour,
                startMin = state.dndStartMin,
                endHour = state.dndEndHour,
                endMin = state.dndEndMin,
                syncFromPhone = true
            )
            app.bleManager.applyDndSettings()
        }
    }

    private fun cacheReplyActionIfAvailable(
        key: String,
        pkg: String,
        sender: String,
        notification: Notification
    ) {
        val actions = notification.actions ?: return
        for (action in actions) {
            val inputs = action.remoteInputs ?: continue
            val ri = inputs.firstOrNull { it.allowFreeFormInput } ?: continue
            val pi = action.actionIntent ?: continue
            synchronized(replyableLock) {
                replyableNotifications.removeAll { it.key == key }
                replyableNotifications.add(0, ReplyableNotification(key, pkg, sender, pi, ri, replyRevision.incrementAndGet()))
            }
            return
        }
    }

    private fun isDialerPackage(pkg: String): Boolean =
        pkg in DIALER_PACKAGES

    private fun resolveCallerDisplayName(extras: Bundle, rawTitle: String, rawBody: String): String? {
        // 1. Check Android CallStyle / People extras first (may already carry contact name or tel:/lookup URI)
        val personCandidates = mutableListOf<Person>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            @Suppress("DEPRECATION")
            val callPerson = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelable(Notification.EXTRA_CALL_PERSON, Person::class.java)
            } else {
                extras.getParcelable(Notification.EXTRA_CALL_PERSON)
            }
            if (callPerson != null) personCandidates.add(callPerson)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            val people = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java)
            } else {
                extras.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST)
            }
            if (people != null) personCandidates.addAll(people)
        }

        for (person in personCandidates) {
            resolvePerson(person)?.let { return it }
        }

        // 2. Fallback: look up phone number from title or body via ContactsContract.PhoneLookup
        if (looksLikePhoneNumber(rawTitle)) {
            lookupContactByPhone(rawTitle)?.let { return it }
        }
        if (looksLikePhoneNumber(rawBody)) {
            lookupContactByPhone(rawBody)?.let { return it }
        }
        return null
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.P)
    private fun resolvePerson(person: Person): String? {
        val pName = cleanNotificationLabel(person.name?.toString().orEmpty())
        if (pName.isNotEmpty() && !looksLikePhoneNumber(pName)) {
            return pName
        }
        return resolveContactUri(person.uri?.trim().orEmpty())
    }

    private fun resolveContactUri(uriStr: String): String? {
        if (uriStr.startsWith("tel:", ignoreCase = true)) {
            val tel = Uri.decode(uriStr.substring(4)).trim()
            lookupContactByPhone(tel)?.let { return it }
        } else if (uriStr.startsWith("content://com.android.contacts/", ignoreCase = true)) {
            lookupContactByUri(Uri.parse(uriStr))?.let { return it }
        }
        return null
    }

    private fun lookupContactByPhone(phoneNumber: String): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        val cleaned = phoneNumber.trim().filter { it.isDigit() || it == '+' }
        if (cleaned.length < 4) return null
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(cleaned))
        return runCatching {
            contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun lookupContactByUri(contactUri: Uri): String? {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return runCatching {
            contentResolver.query(
                contactUri,
                arrayOf(ContactsContract.Contacts.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.trim()?.takeIf { it.isNotEmpty() }
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    private fun resolveAppLabel(pkg: String): String {
        return runCatching {
            val pm = packageManager
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(pkg, 0)
            }
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.'))
    }

    companion object {
        private const val HUAWEI_HEALTH_PACKAGE = "com.huawei.health"
        private val DIALER_PACKAGES = setOf(
            "com.google.android.dialer",
            "com.android.dialer",
            "com.android.incallui",
            "com.android.phone",
            "com.android.contacts",
            "com.miui.contacts",
            "com.samsung.android.dialer",
            "com.samsung.android.incallui",
            "com.huawei.contacts"
        )

        data class ReplyableNotification(
            val key: String,
            val packageName: String,
            val sender: String,
            val pendingIntent: PendingIntent,
            val remoteInput: RemoteInput,
            val revision: Long
        )

        private val replyableLock = Any()
        private val replyableNotifications = androidx.compose.runtime.mutableStateListOf<ReplyableNotification>()
        private val replyRevision = java.util.concurrent.atomic.AtomicLong()

        fun replyableTargets(): List<ReplyTarget> = synchronized(replyableLock) {
            replyableNotifications.map { ReplyTarget(it.key, it.revision, it.sender) }
        }

        fun sendQuickReply(context: Context, message: String, selected: ReplyTarget): String? {
            val state = (context.applicationContext as? BeyondGlanceApp)?.hubStore?.state?.value ?: return null
            if (!state.notificationBridgeEnabled || message.isBlank() || message !in state.quickReplies) return null
            val target = synchronized(replyableLock) {
                replyableNotifications.firstOrNull { it.key == selected.key && it.revision == selected.revision }
            } ?: return null

            if (!state.isAppNotificationEnabled(target.packageName)) return null
            val results = Bundle().apply {
                putCharSequence(target.remoteInput.resultKey, message)
            }
            val fillIntent = Intent()
            RemoteInput.addResultsToIntent(arrayOf(target.remoteInput), fillIntent, results)
            return synchronized(replyableLock) {
                if (replyableNotifications.none { it.key == target.key && it.revision == target.revision }) return@synchronized null
                runCatching {
                    target.pendingIntent.send(context, 0, fillIntent)
                    target.sender
                }.getOrNull()
            }
        }

        val DEFAULT_ALLOWED_PACKAGES: Set<String>
            get() = NotificationDefaults.DEFAULT_ALLOWED_PACKAGES

        fun isNotificationAccessGranted(context: Context): Boolean {
            val flat = runCatching {
                Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            }.getOrNull().orEmpty()
            val expected = ComponentName(context, WatchNotificationListenerService::class.java).flattenToString()
            val shortName = ComponentName(context, WatchNotificationListenerService::class.java).flattenToShortString()
            return flat.split(':').any { it == expected || it == shortName }
        }
    }
}
