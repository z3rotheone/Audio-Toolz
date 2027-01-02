package com.z3rotheone.avt

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat

/** Keeps the phone from freezing the app if you switch away while a file is being made. */
class WorkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Working on a file", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        val note = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_play)
            .setContentTitle("AVT")
            .setColor(0xFF303032.toInt())
            .setContentText("Working on your file…")
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(open)
            .build()
        val type = if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
        else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        // Not ServiceCompat: it drops the media processing type and Android then refuses to start.
        runCatching { startForeground(1, note, type) }
            .onFailure { Log.w("AVT", "Working without the background notice", it) }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    companion object {
        private const val CHANNEL = "work"

        // The work itself runs without this, so a refusal here is not worth reporting.
        fun start(c: Context) {
            runCatching { c.startService(Intent(c, WorkService::class.java)) }
                .onFailure { Log.w("AVT", "Couldn't start the background service", it) }
        }

        fun stop(c: Context) {
            runCatching { c.stopService(Intent(c, WorkService::class.java)) }
        }
    }
}
