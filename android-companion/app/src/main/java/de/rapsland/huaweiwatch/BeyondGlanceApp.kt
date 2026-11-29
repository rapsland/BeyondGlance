package de.rapsland.huaweiwatch

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.ble.HuaweiBleManager
import de.rapsland.huaweiwatch.data.HubStore
import de.rapsland.huaweiwatch.data.SecurePrefs
import de.rapsland.huaweiwatch.service.WatchBridgeService

class BeyondGlanceApp : Application() {

    lateinit var securePrefs: SecurePrefs
        private set
    lateinit var hubStore: HubStore
        private set
    lateinit var bleManager: HuaweiBleManager
        private set

    override fun onCreate() {
        super.onCreate()
        securePrefs = SecurePrefs(this)
        hubStore = HubStore(this)
        bleManager = HuaweiBleManager(this, hubStore, securePrefs)
    }

    fun updateMirrorNotificationIfEnabled() {
        if (!hubStore.state.value.mirrorNotificationEnabled) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                WatchBridgeService.CHANNEL_MIRROR,
                "Kombi-Anzeige für Huawei Health",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        val (title, body) = hubStore.buildMirrorSummaryText()
        val notif = NotificationCompat.Builder(this, WatchBridgeService.CHANNEL_MIRROR)
            .setSmallIcon(R.drawable.ic_watch_notify)
            .setContentTitle(title)
            .setContentText(body.lineSequence().firstOrNull().orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOnlyAlertOnce(true)
            .build()
        nm.notify(WatchBridgeService.MIRROR_NOTIFICATION_ID, notif)
    }
}
