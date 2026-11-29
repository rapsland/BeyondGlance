package de.rapsland.huaweiwatch.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import de.rapsland.huaweiwatch.BeyondGlanceApp
import de.rapsland.huaweiwatch.R
import de.rapsland.huaweiwatch.ui.MainActivity

class WatchBridgeService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannels()
        startForegroundCompat()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val app = applicationContext as? BeyondGlanceApp
        if (intent?.action == ACTION_STOP) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        app?.bleManager?.connectLastWatchIfPossible()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundCompat() {
        val notification = buildServiceNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                SERVICE_NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            )
        } else {
            startForeground(SERVICE_NOTIFICATION_ID, notification)
        }
    }

    private fun buildServiceNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_SERVICE)
            .setSmallIcon(R.drawable.ic_watch_notify)
            .setContentTitle("BeyondGlance Watch Bridge")
            .setContentText("Hält BLE/P2P-Verbindung zur GT 2 Pro bereit")
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(openIntent)
            .build()
    }

    private fun ensureChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_SERVICE,
                "Watch BLE Bridge",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_MIRROR,
                "Kombi-Anzeige für Huawei Health",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
    }

    companion object {
        const val CHANNEL_SERVICE = "beyondglance_service"
        const val CHANNEL_MIRROR = "beyondglance_mirror"
        const val SERVICE_NOTIFICATION_ID = 4101
        const val MIRROR_NOTIFICATION_ID = 4102
        const val ACTION_STOP = "de.rapsland.huaweiwatch.STOP_BRIDGE"

        fun start(context: Context) {
            val intent = Intent(context, WatchBridgeService::class.java)
            runCatching { ContextCompat.startForegroundService(context, intent) }
        }
    }
}
