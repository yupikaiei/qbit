package com.qbit.app.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.qbit.app.MainActivity
import com.qbit.app.QbitApp
import com.qbit.app.R
import com.qbit.app.data.db.DownloadEntity
import com.qbit.app.util.FormatUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var lastBytes = 0L
    private var lastTime = 0L
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildSummary(emptyList()))
        if (!observing) {
            observing = true
            val app = application as QbitApp
            scope.launch {
                app.database.downloadDao().observeActive().collect { active ->
                    if (active.isEmpty()) {
                        stopSelf()
                        return@collect
                    }
                    updateSummary(active)
                }
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    private fun updateSummary(active: List<DownloadEntity>) {
        getSystemService(NotificationManager::class.java)
            .notify(NOTIF_ID, buildSummary(active))
    }

    private fun buildSummary(active: List<DownloadEntity>): Notification {
        val total = active.size
        val doneBytes = active.sumOf { it.downloadedBytes }
        val totalBytes = active.sumOf { if (it.totalBytes > 0) it.totalBytes else 0L }
        val progress = if (totalBytes > 0) ((doneBytes * 100) / totalBytes).toInt() else 0
        val speed = computeSpeed(doneBytes)
        val downloading = active.count { it.status == "DOWNLOADING" }

        val text =
            "${FormatUtil.bytes(doneBytes)} / " +
                (if (totalBytes > 0) FormatUtil.bytes(totalBytes) else "?") +
                "  ·  ${FormatUtil.speed(speed)}"

        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val pauseIntent = PendingIntent.getBroadcast(
            this, 1, Intent(ACTION_PAUSE_ALL).setPackage(packageName),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(
                when {
                    downloading == 1 -> "Downloading 1 file"
                    downloading > 1 -> "Downloading $downloading files"
                    else -> "$total download(s) queued"
                }
            )
            .setContentText(text)
            .setProgress(100, progress.coerceIn(0, 100), totalBytes <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent)
            .addAction(0, "Pause all", pauseIntent)
            .build()
    }

    private fun computeSpeed(doneBytes: Long): Long {
        val now = System.currentTimeMillis()
        val dt = (now - lastTime) / 1000.0
        val speed = if (lastTime > 0 && dt > 0) ((doneBytes - lastBytes) / dt).toLong() else 0L
        lastBytes = doneBytes
        lastTime = now
        return speed.coerceAtLeast(0)
    }

    private fun createChannel() {
        val channel = NotificationChannel(CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW)
        channel.description = "Active download progress"
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "qbit_downloads"
        private const val NOTIF_ID = 1
        const val ACTION_PAUSE_ALL = "com.qbit.app.action.PAUSE_ALL"
    }
}
