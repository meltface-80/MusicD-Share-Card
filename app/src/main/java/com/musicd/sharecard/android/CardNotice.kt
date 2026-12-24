package com.musicd.sharecard.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import com.musicd.sharecard.Log

/** The notification a foreground service has to have. It shows the page's address. */
class CardNotice(private val service: Service) {

    private val manager get() = service.getSystemService(NotificationManager::class.java)

    fun build(text: String): Notification {
        manager.createNotificationChannel(
            NotificationChannel(
                CHANNEL, service.getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW
            ).apply { description = service.getString(R.string.channel_about) }
        )
        val open = PendingIntent.getActivity(
            service, 0, Intent(service, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Builder(service, CHANNEL)
            .setContentTitle(service.getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload_done)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    fun update(text: String) {
        try {
            manager.notify(ID, build(text))
        } catch (e: Exception) {
            Log.w(TAG, "could not change the notification", e)
        }
    }

    companion object {
        const val ID = 1
        private const val TAG = "Notice"
        private const val CHANNEL = "card-server"
    }
}
