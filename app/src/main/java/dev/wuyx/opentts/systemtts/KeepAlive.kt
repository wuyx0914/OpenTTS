package dev.wuyx.opentts.systemtts

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.wuyx.opentts.MainActivity
import dev.wuyx.opentts.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Keeps synthesis alive with the screen off: a media-playback foreground service that stays while
 * requests keep arriving and stops after [IDLE_MS] of silence.
 */
object KeepAlive {
    private const val IDLE_MS = 60_000L
    private const val IDLE_TOKEN = "idle"
    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Call on every synthesis start. */
    fun touch(enabled: Boolean) {
        val ctx = appContext ?: return
        handler.removeCallbacksAndMessages(IDLE_TOKEN)
        if (!enabled) {
            if (_running.value) stop(ctx)
            return
        }
        if (!_running.value) {
            // Android 12+ throws when a background process starts a foreground service (reader apps calling the
            // system TTS engine). Synthesis must still go ahead: keep the wake lock, skip the service.
            _running.value = runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, KeepAliveService::class.java)) }
                .onFailure { android.util.Log.w("KeepAlive", "foreground service not allowed here, wake lock only", it) }
                .isSuccess
            acquireWakeLock(ctx)
        }
        handler.postAtTime({ stop(ctx) }, IDLE_TOKEN, SystemClock.uptimeMillis() + IDLE_MS)
    }

    private fun acquireWakeLock(ctx: Context) {
        if (wakeLock?.isHeld == true) return
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OpenTTS:synthesis").apply {
            setReferenceCounted(false)
            acquire(IDLE_MS + 30_000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    private fun stop(ctx: Context) {
        handler.removeCallbacksAndMessages(IDLE_TOKEN)
        ctx.stopService(Intent(ctx, KeepAliveService::class.java))
        _running.value = false
        releaseWakeLock()
    }

    /** Called by the service when the system tears it down. */
    fun serviceDestroyed() {
        _running.value = false
        releaseWakeLock()
    }
}

class KeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName(getString(R.string.notif_channel_synth)).build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
            .setContentTitle(getString(R.string.notif_synth_title))
            .setContentText(getString(R.string.notif_synth_text))
            .setOngoing(true)
            .setContentIntent(tap)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        KeepAlive.serviceDestroyed()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "synth_keepalive"
        private const val NOTIF_ID = 1002
    }
}
