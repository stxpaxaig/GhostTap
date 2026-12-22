package com.ghosttap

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
import com.ghosttap.core.intel.KiwiSdrSessionManager
import com.ghosttap.core.intel.KiwiSdrSessionStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/**
 * Foreground lifetime owner for a user-started remote KiwiSDR audio session.
 *
 * The receiver remains a remote public radio; this service only keeps the
 * WebSocket/audio pipeline alive while the app is backgrounded. It does not
 * create or emulate an SDR on the Android device.
 */
class KiwiSdrPlaybackService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                serviceScope.launch {
                    KiwiSdrSessionManager.disconnect()
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                promoteToForeground(KiwiSdrSessionManager.status.value)
                if (statusJob?.isActive != true) {
                    statusJob = serviceScope.launch {
                        KiwiSdrSessionManager.status.collect { updateNotification(it) }
                    }
                }
                return START_NOT_STICKY
            }
            else -> return START_NOT_STICKY
        }
    }

    private fun promoteToForeground(status: KiwiSdrSessionStatus) {
        val notification = buildNotification(status)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(status: KiwiSdrSessionStatus) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(status)) }
    }

    private fun buildNotification(status: KiwiSdrSessionStatus): Notification {
        val title = status.receiverName?.let { "Remote receiver · $it" } ?: "Remote receiver session"
        val detail = when (status.state) {
            "CONNECTED" -> buildString {
                append(status.frequencyKhz ?: "—").append(" kHz · ")
                append(status.mode?.uppercase() ?: "—").append(" · ")
                append(status.framesReceived).append(" audio frames")
                status.smeterDbm?.let { append(" · S-meter ").append(it).append(" dBm") }
            }
            "CONNECTING" -> "Connecting to the selected public KiwiSDR receiver…"
            "RECONNECTING" -> "Connection dropped · retry ${status.reconnectAttempts}/${com.ghosttap.core.intel.KiwiSdrReconnectPolicy.MAX_ATTEMPTS}…"
            "ERROR" -> status.error?.take(120) ?: "Remote receiver session error"
            else -> "Remote receiver is not connected"
        }
        val stopIntent = PendingIntent.getService(
            this,
            REQUEST_STOP,
            Intent(this, KiwiSdrPlaybackService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val openIntent = PendingIntent.getActivity(
            this,
            REQUEST_OPEN,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(title)
            .setContentText(detail)
            .setContentIntent(openIntent)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setOngoing(status.state == "CONNECTED" || status.state == "CONNECTING" || status.state == "RECONNECTING")
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, "Disconnect", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Remote receiver playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply { description = "Status and disconnect control for an active public KiwiSDR audio session." }
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        statusJob?.cancel()
        serviceScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.ghosttap.action.KIWI_PLAYBACK_START"
        const val ACTION_STOP = "com.ghosttap.action.KIWI_PLAYBACK_STOP"
        private const val CHANNEL_ID = "ghosttap_remote_receiver"
        private const val NOTIFICATION_ID = 7402
        private const val REQUEST_STOP = 7403
        private const val REQUEST_OPEN = 7404

        fun start(context: Context) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, KiwiSdrPlaybackService::class.java).setAction(ACTION_START)
            )
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, KiwiSdrPlaybackService::class.java))
        }
    }
}
