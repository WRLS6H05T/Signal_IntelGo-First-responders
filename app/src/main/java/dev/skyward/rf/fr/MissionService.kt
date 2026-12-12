package dev.skyward.rf.fr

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
import dev.skyward.rf.MainActivity
import dev.skyward.rf.R
import dev.skyward.rf.SkywardApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps the mission running with the screen off.
 *
 * A phone in a pocket or on a chest mount is not an app in the foreground: without a service
 * Android freezes the process, and the GPS fixes, the RF logging, the BLE peer sync and the
 * Watcher all stop. This service holds one ongoing notification while the task runs.
 *
 * It is started only when the operator asks for it. Location and the connected BLE link are
 * the two things it keeps alive, and both are declared in the manifest with their own
 * permissions, so Android can show what is running rather than guess.
 */
class MissionService : Service() {

    companion object {
        const val ACTION_START = "dev.skyward.rf.fr.START"
        const val ACTION_STOP = "dev.skyward.rf.fr.STOP"

        private const val CHANNEL_ID = "sigintel-mission"
        private const val NOTIFICATION_ID = 4210

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, MissionService::class.java).setAction(ACTION_START),
                )
            }
        }

        fun stop(context: Context) {
            runCatching {
                context.stopService(Intent(context, MissionService::class.java))
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ticker: Job? = null

    private val container get() = (application as SkywardApp).container

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        channel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        val notification = build()
        if (Build.VERSION.SDK_INT >= 29) {
            val type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE or
                if (container.location.hasPermission()) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                } else {
                    0
                }
            startForeground(NOTIFICATION_ID, notification, type)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        ticker?.cancel()
        ticker = scope.launch {
            while (true) {
                delay(5_000)
                val manager = getSystemService(NotificationManager::class.java)
                runCatching { manager?.notify(NOTIFICATION_ID, build()) }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ticker?.cancel()
        scope.coroutineContext[Job]?.cancel()
        super.onDestroy()
    }

    private fun channel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Mission",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "GPS, RF logging, team sync and Watcher while the screen is off"
                setShowBadge(false)
            },
        )
    }

    private fun build(): Notification {
        val c = container
        val team = c.teamTag().ifBlank { "NO TEAM" }
        val fix = if (c.observer.value != null) "GPS fix" else "no fix"
        val drive = if (c.wardrive.state.value.active) "logging" else "idle"
        val link = when {
            c.commandLink.state.value.connected -> "team link"
            c.peer.state.value.connected -> "peer link"
            else -> "no link"
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_mission)
            .setContentTitle("Signal IntelGo · $team")
            .setContentText("$fix · $drive · $link")
            .setColor(c.teamColorInt())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setContentIntent(open)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }
}
