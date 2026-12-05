package de.rapsland.huaweiwatch.service

import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.Ringtone
import android.media.RingtoneManager
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import de.rapsland.huaweiwatch.protocol.WatchMusic
import java.io.File

object PhoneRinger {
    data class ActiveMediaInfo(
        val title: String,
        val artist: String,
        val playing: Boolean,
        val volume: Int,
        val maxVolume: Int
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeRingtone: Ringtone? = null
    private var activeVibrator: Vibrator? = null
    private var autoStopRunnable: Runnable? = null
    private var onStopCallback: (() -> Unit)? = null

    fun startFindPhoneRing(context: Context, onStopped: () -> Unit) {
        stopFindPhoneRing()
        onStopCallback = onStopped
        val appCtx = context.applicationContext
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)

        runCatching {
            val r = RingtoneManager.getRingtone(appCtx, uri)
            if (r != null) {
                r.audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    r.isLooping = true
                }
                r.play()
                activeRingtone = r
            }
        }

        runCatching {
            val vib = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appCtx.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appCtx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
            if (vib != null && vib.hasVibrator()) {
                vib.vibrate(VibrationEffect.createWaveform(longArrayOf(0L, 450L, 250L, 450L, 600L), 0))
                activeVibrator = vib
            }
        }

        val r = Runnable { stopFindPhoneRing() }
        autoStopRunnable = r
        mainHandler.postDelayed(r, 15_000L)
    }

    fun stopFindPhoneRing() {
        autoStopRunnable?.let { mainHandler.removeCallbacks(it) }
        autoStopRunnable = null
        runCatching { activeRingtone?.stop() }
        activeRingtone = null
        runCatching { activeVibrator?.cancel() }
        activeVibrator = null
        onStopCallback?.invoke()
        onStopCallback = null
    }

    fun readActiveMediaInfo(context: Context): ActiveMediaInfo {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val curVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 5
        val maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15

        val sessions = runCatching {
            val msm = context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            val comp = ComponentName(context, WatchNotificationListenerService::class.java)
            msm?.getActiveSessions(comp)
        }.getOrNull().orEmpty()

        val controller = sessions.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: sessions.firstOrNull()

        val meta = controller?.metadata
        val title = meta?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?.takeIf { it.isNotBlank() }
            ?: "Keine Wiedergabe"
        val artist = meta?.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?.takeIf { it.isNotBlank() }
            ?: meta?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?.takeIf { it.isNotBlank() }
            ?: ""
        val playing = controller?.playbackState?.state == PlaybackState.STATE_PLAYING ||
            (am?.isMusicActive == true)

        return ActiveMediaInfo(
            title = title,
            artist = artist,
            playing = playing,
            volume = curVol,
            maxVolume = maxVol
        )
    }

    fun dispatchWatchMediaAction(context: Context, button: WatchMusic.Button?, volume: Int?) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        when (button) {
            WatchMusic.Button.PLAY -> sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PLAY)
            WatchMusic.Button.PAUSE -> sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PAUSE)
            WatchMusic.Button.PREVIOUS -> sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            WatchMusic.Button.NEXT -> sendMediaKey(am, KeyEvent.KEYCODE_MEDIA_NEXT)
            WatchMusic.Button.VOLUME_UP -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
            WatchMusic.Button.VOLUME_DOWN -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
            null -> {
                if (volume != null) {
                    val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, volume.coerceIn(0, maxVol), 0)
                }
            }
        }
    }

    private fun sendMediaKey(am: AudioManager, keyCode: Int) {
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    fun extractAudioMetadata(context: Context, bytes: ByteArray, fileName: String): Pair<String, String> {
        val baseTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
        val ext = fileName.substringAfterLast('.', "mp3").take(8)
        val tmp = File(context.cacheDir, "tmp_music_${System.nanoTime()}.$ext")
        return try {
            tmp.writeBytes(bytes)
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(tmp.absolutePath)
                val title = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim()?.ifBlank { null } ?: baseTitle
                val artist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim().orEmpty()
                title to artist
            } finally {
                runCatching { mmr.release() }
            }
        } catch (_: Throwable) {
            baseTitle to ""
        } finally {
            runCatching { tmp.delete() }
        }
    }
}
