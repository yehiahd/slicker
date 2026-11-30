package dev.slicker.sample

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context

/** Channels and notifications for trying the Notifications plugin. */
object SampleNotifications {
    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("orders", "Order updates", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Your order status"
            },
        )
        manager.createNotificationChannel(
            NotificationChannel("promos", "Promotions", NotificationManager.IMPORTANCE_LOW),
        )
    }

    /** What the app would do with a push: show it on the matching channel. */
    fun show(context: Context, title: String?, body: String?, data: Map<String, String>) {
        val channel = if (data["type"] == "promo") "promos" else "orders"
        val notification = Notification.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title ?: "Order ${data["order_id"] ?: ""}")
            .setContentText(body ?: data["status"] ?: "")
            .setCategory(Notification.CATEGORY_STATUS)
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(data["order_id"]?.toIntOrNull() ?: 1, notification)
    }
}
