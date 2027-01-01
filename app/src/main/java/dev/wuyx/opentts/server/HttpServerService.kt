package dev.wuyx.opentts.server

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dev.wuyx.opentts.App
import dev.wuyx.opentts.MainActivity
import dev.wuyx.opentts.R
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/** Foreground service hosting [TtsHttpServer]; the notification shows the LAN address. */
class HttpServerService : Service() {
    private var server: TtsHttpServer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val app = App.get(this)
        val port = app.settings.httpPort
        startForegroundCompat(getString(R.string.notif_server_title), "")
        if (server == null) {
            val created = TtsHttpServer(port, app.synth, app.store, app.settings)
            try {
                created.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            } catch (e: IOException) {
                _lastError.value = "HTTP 服务未能启动（端口 $port 被占用或权限受限）：${e.message}"
                stopSelf()
                return START_NOT_STICKY
            }
            server = created
            _lastError.value = null
        }
        startForegroundCompat(
            getString(R.string.notif_server_title),
            getString(R.string.notif_server_text, port, Network.lanUrl(port).ifBlank { getString(R.string.settings_http_lan_none_short) }),
        )
        _running.value = true
        return START_STICKY
    }

    override fun onDestroy() {
        server?.stop()
        server = null
        _running.value = false
        super.onDestroy()
    }

    private fun startForegroundCompat(title: String, text: String) {
        val channel = NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW).setName(getString(R.string.notif_channel_server)).build()
        NotificationManagerCompat.from(this).createNotificationChannel(channel)
        val tap = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(tap)
            .build()
        ServiceCompat.startForeground(this, NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        private const val CHANNEL = "http_server"
        private const val NOTIF_ID = 1001
        private const val ACTION_STOP = "dev.wuyx.opentts.STOP_SERVER"

        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running
        private val _lastError = MutableStateFlow<String?>(null)
        val lastError: StateFlow<String?> = _lastError

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, HttpServerService::class.java))
        }

        fun stop(context: Context) {
            context.startService(Intent(context, HttpServerService::class.java).setAction(ACTION_STOP))
        }
    }
}
