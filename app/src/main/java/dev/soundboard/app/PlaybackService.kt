package dev.soundboard.app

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
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Plays sounds tapped on the home-screen widget. Android only lets an app play
 * audio reliably from the background inside a foreground service, so this runs
 * while something is playing and stops itself shortly after the board goes quiet.
 */
class PlaybackService : Service() {
    private val scope = MainScope()
    private var watch: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        val store = applicationContext.store
        when (intent?.action) {
            ACTION_PLAY -> intent.getStringExtra(EXTRA_ID)?.let(store::press)
            ACTION_STOP -> store.stopAll()
        }
        watch?.cancel()
        watch = scope.launch {
            store.playing.collectLatest { playing ->
                if (playing.isEmpty()) {
                    delay(1500) // let fade-outs finish
                    ServiceCompat.stopForeground(this@PlaybackService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startInForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Playback", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "Shown while sounds started from the widget are playing"
                    setShowBadge(false)
                }
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_pads)
            .setContentTitle("Soundboard")
            .setContentText("Playing")
            .setContentIntent(open)
            .addAction(0, "Stop all", PendingIntent.getService(this, 1, stopIntent(this), PendingIntent.FLAG_IMMUTABLE))
            .setOngoing(true)
            .setSilent(true)
            .build()
        ServiceCompat.startForeground(
            this, 1, notification,
            if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0,
        )
    }

    companion object {
        private const val CHANNEL = "playback"
        const val ACTION_PLAY = "dev.soundboard.app.PLAY"
        const val ACTION_STOP = "dev.soundboard.app.STOP_ALL"
        const val EXTRA_ID = "id"

        fun playIntent(ctx: Context, id: String): Intent =
            Intent(ctx, PlaybackService::class.java).setAction(ACTION_PLAY).putExtra(EXTRA_ID, id)
                // a distinct data URI keeps each pad's PendingIntent separate
                .setData(android.net.Uri.parse("soundboard://play/$id"))

        fun stopIntent(ctx: Context): Intent = Intent(ctx, PlaybackService::class.java).setAction(ACTION_STOP)
    }
}
