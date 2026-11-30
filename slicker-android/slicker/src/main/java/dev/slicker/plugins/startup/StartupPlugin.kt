package dev.slicker.plugins.startup

import android.app.Activity
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.view.ViewTreeObserver
import dev.slicker.core.ActivityCallbacks
import dev.slicker.core.ActivityTracker
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Desktop plugin id "Startup". Records app launches (cold, warm) and screen loads from the moment
 * Slicker starts, and on Android 11+ why the app's previous processes ended (ANR, crash, killed...).
 */
class StartupPlugin(private val context: Context) : SlickerPlugin {
    override val id = "Startup"

    private val main = Handler(Looper.getMainLooper())
    private val launches = ArrayList<JSONObject>()
    @Volatile private var connection: SlickerConnection? = null

    /** When Slicker.start ran (normally Application.onCreate). */
    private val appCreated = SystemClock.elapsedRealtime()
    private val processStart: Long? =
        if (Build.VERSION.SDK_INT >= 24) Process.getStartElapsedRealtime() else null
    private var coldStartDone = false
    private var startedActivities = 0
    private var warmStart = false
    /** Activity just created: its first onStart is part of that launch, not a hot start. */
    private var justCreated: Activity? = null

    init {
        ActivityTracker.addListener(object : ActivityCallbacks() {
            override fun onActivityCreated(a: Activity, b: Bundle?) {
                val created = SystemClock.elapsedRealtime()
                val type = when {
                    !coldStartDone -> if (b == null) "Cold start" else "Cold start (restored)"
                    warmStart -> "Warm start"
                    else -> "Screen"
                }
                coldStartDone = true
                warmStart = false
                justCreated = a
                onFirstFrame(a) { frame -> record(type, a, created, frame) }
            }

            override fun onActivityStarted(a: Activity) {
                val created = justCreated === a
                justCreated = null
                if (startedActivities == 0 && !created && coldStartDone) {
                    warmStart = false
                    // Back from the background without creating a new Activity: hot start.
                    val started = SystemClock.elapsedRealtime()
                    if (!a.isFinishing) onFirstFrame(a) { frame -> record("Hot start", a, started, frame) }
                }
                startedActivities++
            }

            override fun onActivityStopped(a: Activity) {
                startedActivities--
                if (startedActivities == 0 && !a.isChangingConfigurations) warmStart = true
            }
        })
    }

    override fun onConnect(connection: SlickerConnection) {
        this.connection = connection
        val all = synchronized(launches) { JSONArray(launches.toList()) }
        connection.send("launches", JSONObject().put("launches", all))
        connection.send("exits", JSONObject().put("exits", exitReasons()))
        connection.receive("refreshExits") { _, responder ->
            responder.success(JSONObject().put("exits", exitReasons()))
        }
    }

    override fun onDisconnect() {
        connection = null
    }

    /** Calls [then] with the time the Activity's first frame was drawn. */
    private fun onFirstFrame(activity: Activity, then: (Long) -> Unit) {
        val decor = activity.window?.decorView ?: return
        val listener = object : ViewTreeObserver.OnDrawListener {
            var done = false
            override fun onDraw() {
                if (done) return
                done = true
                // The draw pass runs before the frame is on screen; the next message is close to it.
                main.postAtFrontOfQueue {
                    then(SystemClock.elapsedRealtime())
                    runCatching { decor.viewTreeObserver.removeOnDrawListener(this) }
                }
            }
        }
        decor.viewTreeObserver.addOnDrawListener(listener)
    }

    private fun record(type: String, activity: Activity, start: Long, firstFrame: Long) {
        val launch = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("time", System.currentTimeMillis())
            .put("type", type)
            .put("screen", activity.javaClass.simpleName)
        val steps = JSONObject()
        if (type.startsWith("Cold") && processStart != null) {
            steps.put("Process start → Slicker.start (Application.onCreate)", appCreated - processStart)
            steps.put("Application → Activity created", start - appCreated)
            steps.put("Activity created → first frame", firstFrame - start)
            launch.put("durationMs", firstFrame - processStart)
        } else {
            launch.put("durationMs", firstFrame - start)
            steps.put(if (type == "Hot start") "Activity started → first frame" else "Activity created → first frame", firstFrame - start)
        }
        launch.put("steps", steps)
        synchronized(launches) {
            launches.add(launch)
            if (launches.size > 200) launches.removeAt(0)
        }
        connection?.send("launch", launch)
    }

    /** Newest launch and newest earlier exit (for Overview). */
    internal fun lastLaunch(): JSONObject? = synchronized(launches) { launches.lastOrNull() }
    internal fun lastExit(): JSONObject? = exitReasons().optJSONObject(0)

    internal fun exitReasonsForOverview() = exitReasons()

    private fun exitReasons(): JSONArray {
        val list = JSONArray()
        if (Build.VERSION.SDK_INT < 30) return list
        val am = context.getSystemService(ActivityManager::class.java) ?: return list
        val infos = runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 30) }.getOrDefault(emptyList())
        for (info in infos) {
            val item = JSONObject()
                .put("id", "${info.pid}-${info.timestamp}")
                .put("time", info.timestamp)
                .put("reason", reasonName(info.reason))
                .put("description", info.description ?: "")
                .put("process", info.processName)
                .put("importance", importanceName(info.importance))
                .put("pssMb", info.pss / 1024.0)
                .put("rssMb", info.rss / 1024.0)
                .put("status", info.status)
            if (info.reason == ApplicationExitInfo.REASON_ANR || info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
                runCatching {
                    info.traceInputStream?.bufferedReader()?.use { reader ->
                        val text = CharArray(MAX_TRACE)
                        val n = reader.read(text)
                        if (n > 0) item.put("trace", String(text, 0, n))
                    }
                }
            }
            list.put(item)
        }
        return list
    }

    private fun reasonName(reason: Int) = when (reason) {
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_CRASH -> "Crash"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "Native crash"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "Dependency died"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "Excessive resource usage"
        ApplicationExitInfo.REASON_EXIT_SELF -> "Exited itself"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Initialization failure"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "Low memory"
        ApplicationExitInfo.REASON_OTHER -> "Other"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "Permission changed"
        ApplicationExitInfo.REASON_SIGNALED -> "Killed (signal)"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "User requested (force stop, reinstall…)"
        ApplicationExitInfo.REASON_USER_STOPPED -> "User stopped"
        14 -> "Frozen (cached app freezer)"
        15 -> "Package state changed (disabled…)"
        16 -> "App updated (reinstall)"
        else -> "Unknown ($reason)"
    }

    private fun importanceName(importance: Int) = when {
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND -> "Foreground"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE -> "Visible"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE -> "Service"
        importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED -> "Background (cached)"
        else -> "Gone"
    }

    private companion object {
        const val MAX_TRACE = 64 * 1024
    }
}
