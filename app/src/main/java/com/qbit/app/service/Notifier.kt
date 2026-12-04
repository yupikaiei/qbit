package com.qbit.app.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.NotificationCompat
import com.qbit.app.R
import com.qbit.app.data.db.DownloadEntity

/**
 * Posts a per-file "download complete" notification that opens the saved file.
 * Ids are offset above the summary notification to avoid id collisions.
 */
object Notifier {
    private const val CHANNEL_ID = "qbit_completed"
    private const val ID_OFFSET = 1000

    fun notifyCompleted(context: Context, e: DownloadEntity) {
        val uri = e.savedUri ?: return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Completed downloads", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val open = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.parse(uri), e.mimeType ?: "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val pi = PendingIntent.getActivity(
            context, e.id.toInt(), open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("Download complete")
            .setContentText(e.fileName)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        try {
            nm.notify(e.id.toInt() + ID_OFFSET, notification)
        } catch (_: SecurityException) {
            // Notifications permission not granted; summary notification is optional anyway.
        }
    }
}
