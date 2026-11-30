package dev.slicker.plugins.notifications

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Desktop plugin id "Notifications". Logs the app's notifications as they are posted and removed,
 * push messages passed to Slicker.logPush(), and the app's notification channels. The desktop can
 * post a test notification or send a test push to the handler registered with Slicker.onTestPush().
 */
class NotificationsPlugin(private val context: Context) : SlickerPlugin {
    override val id = "Notifications"

    private val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    private val main = Handler(Looper.getMainLooper())
    private val history = ArrayList<JSONObject>()
    private val active = HashMap<String, Long>() // key -> postTime
    @Volatile private var connection: SlickerConnection? = null
    @Volatile var testPushHandler: ((Map<String, String>, String?, String?) -> Unit)? = null

    override fun onConnect(connection: SlickerConnection) {
        this.connection = connection
        val all = synchronized(history) { JSONArray(history.toList()) }
        connection.send("history", JSONObject().put("events", all))
        sendChannels()
        connection.receive("channels") { _, responder -> responder.success(channelsJson()) }
        connection.receive("postTest") { params, responder ->
            runCatching { postTest(params) }
                .fold({ responder.success(null) }, { responder.error(it.message ?: "Could not post the notification") })
        }
        connection.receive("sendTestPush") { params, responder ->
            val handler = testPushHandler
            if (handler == null) {
                responder.error("The app has no test push handler. Add Slicker.onTestPush { data, title, body -> ... }")
                return@receive
            }
            val data = HashMap<String, String>()
            params.optJSONObject("data")?.let { json -> json.keys().forEach { data[it] = json.get(it).toString() } }
            val title = params.optString("title").ifEmpty { null }
            val body = params.optString("body").ifEmpty { null }
            logPush("Test push (desktop)", null, data, title, body, null)
            main.post { runCatching { handler(data, title, body) } }
            responder.success(null)
        }
        main.post(poller)
    }

    override fun onDisconnect() {
        connection = null
        main.removeCallbacks(poller)
    }

    /** Push received by the app, from a Firebase RemoteMessage (read by reflection) or plain values. */
    fun logPush(source: String, messageId: String?, data: Map<String, String>, title: String?, body: String?, extra: JSONObject?) {
        val event = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("time", System.currentTimeMillis())
            .put("kind", "Push")
            .put("title", title ?: "")
            .put("text", body ?: "")
            .put("channel", "")
            .put("source", source)
            .put("data", JSONObject(data as Map<*, *>))
        messageId?.let { event.put("messageId", it) }
        extra?.let { event.put("details", it) }
        add(event)
    }

    fun logRemoteMessage(message: Any) {
        fun call(target: Any?, name: String): Any? =
            target?.let { runCatching { it.javaClass.getMethod(name).invoke(it) }.getOrNull() }
        @Suppress("UNCHECKED_CAST")
        val data = (call(message, "getData") as? Map<String, String>) ?: emptyMap()
        val notification = call(message, "getNotification")
        val details = JSONObject()
        listOf("getFrom", "getTo", "getCollapseKey", "getMessageType", "getSenderId").forEach { m ->
            call(message, m)?.let { details.put(m.removePrefix("get").replaceFirstChar { c -> c.lowercase() }, it.toString()) }
        }
        call(message, "getSentTime")?.let { details.put("sentTime", it) }
        call(message, "getTtl")?.let { details.put("ttl", it) }
        call(message, "getPriority")?.let { details.put("priority", if (it == 1) "high" else "normal") }
        call(message, "getOriginalPriority")?.let { details.put("originalPriority", if (it == 1) "high" else "normal") }
        if (notification != null) {
            val n = JSONObject()
            listOf("getTitle", "getBody", "getChannelId", "getClickAction", "getImageUrl", "getTag", "getIcon", "getSound").forEach { m ->
                call(notification, m)?.let { n.put(m.removePrefix("get").replaceFirstChar { c -> c.lowercase() }, it.toString()) }
            }
            details.put("notification", n)
        }
        logPush(
            "FCM",
            call(message, "getMessageId") as? String,
            data,
            call(notification, "getTitle") as? String,
            call(notification, "getBody") as? String,
            details,
        )
    }

    private fun add(event: JSONObject) {
        synchronized(history) {
            history.add(event)
            if (history.size > 500) history.removeAt(0)
        }
        connection?.send("event", event)
    }

    /** Polls the app's active notifications (no special permission needed for the app's own). */
    private val poller = object : Runnable {
        override fun run() {
            if (connection == null) return
            runCatching { poll() }
            main.postDelayed(this, 1000)
        }
    }

    private fun poll() {
        val current = manager.activeNotifications
        val seen = HashSet<String>()
        for (sbn in current) {
            val key = sbn.key
            seen.add(key)
            if (active[key] == sbn.postTime) continue
            val updated = active.containsKey(key)
            active[key] = sbn.postTime
            val summary = sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
            val kind = (if (updated) "Updated" else "Posted") + if (summary) " (group summary)" else ""
            add(describe(sbn.notification, sbn.id, sbn.tag, kind, sbn.postTime))
        }
        val removed = active.keys - seen
        removed.forEach { key ->
            active.remove(key)
            add(
                JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("time", System.currentTimeMillis())
                    .put("kind", "Removed")
                    .put("title", "")
                    .put("text", key.substringAfterLast('|'))
                    .put("channel", "")
                    .put("source", "System"),
            )
        }
    }

    private fun describe(n: Notification, notificationId: Int, tag: String?, kind: String, time: Long): JSONObject {
        val extras = n.extras ?: Bundle()
        val channelId = if (Build.VERSION.SDK_INT >= 26) n.channelId else null
        val actions = JSONArray()
        n.actions?.forEach { actions.put(it.title?.toString() ?: "") }
        val details = JSONObject()
            .put("notificationId", notificationId)
            .put("tag", tag ?: JSONObject.NULL)
            .put("category", n.category ?: JSONObject.NULL)
            .put("group", n.group ?: JSONObject.NULL)
            .put("ongoing", n.flags and Notification.FLAG_ONGOING_EVENT != 0)
            .put("autoCancel", n.flags and Notification.FLAG_AUTO_CANCEL != 0)
            .put("hasContentIntent", n.contentIntent != null)
            .put("actions", actions)
            .put("extras", bundleJson(extras))
        channelId?.let { details.put("channel", channelJson(manager.getNotificationChannel(it))) }
        return JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("time", time)
            .put("kind", kind)
            .put("title", extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: "")
            .put(
                "text",
                (extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: "",
            )
            .put("channel", channelId ?: "")
            .put("source", "App")
            .put("details", details)
    }

    private fun bundleJson(bundle: Bundle): JSONObject {
        val json = JSONObject()
        for (key in bundle.keySet()) {
            @Suppress("DEPRECATION")
            val value = bundle.get(key)
            json.put(
                key,
                when (value) {
                    null -> JSONObject.NULL
                    is Number, is Boolean -> value
                    is Bundle -> bundleJson(value)
                    else -> value.toString()
                },
            )
        }
        return json
    }

    private fun channelJson(channel: NotificationChannel?): JSONObject {
        if (channel == null || Build.VERSION.SDK_INT < 26) return JSONObject()
        return JSONObject()
            .put("id", channel.id)
            .put("name", channel.name?.toString() ?: "")
            .put("description", channel.description ?: "")
            .put("importance", importanceName(channel.importance))
            .put("blocked", channel.importance == NotificationManager.IMPORTANCE_NONE)
            .put("sound", channel.sound?.toString() ?: "none")
            .put("vibration", channel.shouldVibrate())
            .put("showBadge", channel.canShowBadge())
            .put("group", channel.group ?: JSONObject.NULL)
    }

    private fun channelsJson(): JSONObject {
        val list = JSONArray()
        if (Build.VERSION.SDK_INT >= 26) manager.notificationChannels.forEach { list.put(channelJson(it)) }
        return JSONObject()
            .put("enabled", manager.areNotificationsEnabled())
            .put("channels", list)
    }

    private fun sendChannels() {
        connection?.send("channels", channelsJson())
    }

    private fun postTest(params: JSONObject) {
        check(manager.areNotificationsEnabled()) {
            "Notifications are turned off for this app (or the POST_NOTIFICATIONS permission isn't granted)"
        }
        val channel = params.optString("channel").ifEmpty { null }
        val builder = if (Build.VERSION.SDK_INT >= 26) {
            val id = channel ?: manager.notificationChannels.firstOrNull()?.id
                ?: error("The app has no notification channels yet")
            Notification.Builder(context, id)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }
        val notification = builder
            .setSmallIcon(context.applicationInfo.icon.takeIf { it != 0 } ?: android.R.drawable.ic_dialog_info)
            .setContentTitle(params.optString("title", "Test notification"))
            .setContentText(params.optString("body", "Sent from Slicker"))
            .setAutoCancel(true)
            .build()
        manager.notify("slicker-test", (System.currentTimeMillis() % Int.MAX_VALUE).toInt(), notification)
        main.postDelayed({ runCatching { poll() } }, 200)
    }

    private fun importanceName(i: Int) = when (i) {
        NotificationManager.IMPORTANCE_NONE -> "None (blocked)"
        NotificationManager.IMPORTANCE_MIN -> "Min"
        NotificationManager.IMPORTANCE_LOW -> "Low"
        NotificationManager.IMPORTANCE_DEFAULT -> "Default"
        NotificationManager.IMPORTANCE_HIGH -> "High"
        else -> "Unspecified"
    }
}
