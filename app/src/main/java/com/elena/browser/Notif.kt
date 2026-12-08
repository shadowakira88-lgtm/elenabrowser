package com.elena.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

object Notif {
    const val CH = "downloads"
    const val CH_DONE = "downloads_done"
    private lateinit var app: App

    fun init(a: App) {
        app = a
        val nm = a.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Downloads in progress", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_DONE, "Finished downloads", NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun ensureService() {
        if (!Downloads.items.value.any { it.active }) return
        try {
            ContextCompat.startForegroundService(app, Intent(app, DlService::class.java))
        } catch (e: Exception) {
        }
    }

    private fun openIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).putExtra("screen", "downloads")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun summary(ctx: Context): Notification {
        val act = Downloads.items.value.filter { it.active }
        val speed = act.sumOf { it.speed }
        val text = when {
            act.isEmpty() -> "No active downloads"
            act.size == 1 -> {
                val a = act[0]
                val pct = if (a.progress > 0) "${(a.progress * 100).toInt()}%" else ""
                listOfNotNull(a.note, pct.ifEmpty { null }, if (a.speed > 0) fmtSpeed(a.speed) else null).joinToString(" - ").ifEmpty { a.title }
            }
            else -> "${act.size} downloads" + if (speed > 0) " - ${fmtSpeed(speed)}" else ""
        }
        val pauseI = PendingIntent.getService(
            ctx, 1, Intent(ctx, DlService::class.java).setAction(DlService.ACTION_PAUSE_ALL),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(if (act.size == 1) act[0].title else "Shadow Browser downloads")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openIntent(ctx))
            .addAction(0, "Pause all", pauseI)
        if (act.size == 1 && act[0].progress > 0) b.setProgress(100, (act[0].progress * 100).toInt(), false)
        else b.setProgress(0, 0, act.isNotEmpty())
        return b.build()
    }

    private fun post(id: String, title: String, text: String) {
        try {
            val n = NotificationCompat.Builder(app, CH_DONE)
                .setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(openIntent(app))
                .build()
            NotificationManagerCompat.from(app).notify(id.hashCode(), n)
        } catch (e: SecurityException) {
        }
    }

    fun finished(item: DlItem?) {
        item ?: return
        post(item.id, "Download complete", item.title + if (item.dest.isPeer) " (sent to ${item.dest.peerName})" else "")
    }

    fun failed(item: DlItem?) {
        item ?: return
        post(item.id, "Download failed", item.title + (item.err?.let { " - $it" } ?: ""))
    }
}
