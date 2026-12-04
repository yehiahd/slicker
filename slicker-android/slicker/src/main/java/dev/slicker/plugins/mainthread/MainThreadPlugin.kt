package dev.slicker.plugins.mainthread

import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.util.Printer
import dev.slicker.core.ActivityTracker
import dev.slicker.core.MainLooperMonitor
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Desktop plugin id "MainThread". While the desktop plugin is open it times every message the main
 * Looper dispatches and samples the main thread's stack while a message runs, then reports:
 * - "window" every second: how busy the main thread was (busy ms, utilization %, message count,
 *   frame/input/app split, main-thread CPU time).
 * - "occupants" every second: totals per handler/callback since the last reset (what occupies it).
 * - "methods": the source lines (class.method (File:line)) most often on top of the app's part of
 *   the stack in the samples, with the app call chains that led there. Each occupant also carries
 *   its own top lines, so a handler can be traced to the code it runs.
 * - "longMessage": each message longer than the threshold, with its merged stack samples.
 */
class MainThreadPlugin(private val appPackage: String) : SlickerPlugin {
    override val id = "MainThread"

    @Volatile private var connection: SlickerConnection? = null
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var worker: Handler? = null
    private val lock = Any()

    @Volatile private var thresholdMs = 32L
    @Volatile private var sampleIntervalMs = 5L

    // Current message (written on main, read by the sampler).
    @Volatile private var currentStart = 0L
    private var currentCpuStart = 0L
    private var currentTarget = ""
    private var currentSamples: MutableMap<String, Int>? = null
    private val currentLines = HashMap<String, Int>()

    // Window totals, reset every second.
    private var windowStart = SystemClock.uptimeMillis()
    private var windowBusy = 0L
    private var windowCpu = 0L
    private var windowMessages = 0
    private val windowByCategory = HashMap<String, Long>()

    // Totals since the last reset.
    private val occupants = HashMap<String, Occupant>()
    private val methods = HashMap<String, CodeLine>()
    private var totalSamples = 0
    private var sinceReset = SystemClock.uptimeMillis()

    private class Occupant(val target: String, val category: String) {
        var count = 0
        var totalMs = 0L
        var maxMs = 0L
        var longCount = 0
        var samples = 0
        var cpuMs = 0L
        val lines = HashMap<String, Int>()
        val stacks = HashMap<String, Int>()
    }

    /** A source line that was on top of the app's part of the stack, and the app code that called it. */
    private class CodeLine {
        var samples = 0
        val callers = HashMap<String, Int>()
    }

    override fun onConnect(connection: SlickerConnection) {
        this.connection = connection
        connection.receive("reset") { _, responder ->
            synchronized(lock) { resetTotals() }
            responder.success()
        }
        connection.receive("configure") { params, responder ->
            if (params.has("thresholdMs")) thresholdMs = params.getLong("thresholdMs").coerceAtLeast(1)
            if (params.has("sampleIntervalMs")) {
                sampleIntervalMs = params.getLong("sampleIntervalMs").coerceIn(1, 100)
            }
            responder.success(JSONObject().put("thresholdMs", thresholdMs).put("sampleIntervalMs", sampleIntervalMs))
        }
        val t = HandlerThread("slicker-mainthread").apply { start() }
        thread = t
        worker = Handler(t.looper)
        synchronized(lock) {
            resetTotals()
            windowStart = SystemClock.uptimeMillis()
        }
        main.post { MainLooperMonitor.add(printer) }
        worker?.post(sampler)
        worker?.postDelayed(reporter, 1000)
    }

    override fun onDisconnect() {
        connection = null
        main.post {
            MainLooperMonitor.remove(printer)
            currentStart = 0
        }
        thread?.quitSafely()
        thread = null
        worker = null
    }

    private val printer = Printer { line ->
        if (line.startsWith(">>>>>")) {
            synchronized(lock) {
                currentTarget = parseTarget(line)
                currentSamples = null
                currentLines.clear()
                currentCpuStart = SystemClock.currentThreadTimeMillis()
                currentStart = SystemClock.uptimeMillis()
            }
        } else if (line.startsWith("<<<<<")) {
            val start = currentStart
            if (start != 0L) finishMessage(start)
        }
    }

    private fun finishMessage(start: Long) {
        val now = SystemClock.uptimeMillis()
        val duration = now - start
        val long: JSONObject?
        synchronized(lock) {
            currentStart = 0
            val cpu = SystemClock.currentThreadTimeMillis() - currentCpuStart
            val target = currentTarget
            val category = categorize(target)
            // Only count the part of the message inside this window.
            windowBusy += now - maxOf(start, windowStart)
            windowCpu += cpu
            windowMessages++
            windowByCategory[category] = (windowByCategory[category] ?: 0L) + duration
            val o = occupants.getOrPut(target) { Occupant(target, category) }
            o.count++
            o.totalMs += duration
            o.cpuMs += cpu
            if (duration > o.maxMs) o.maxMs = duration
            val isLong = duration >= thresholdMs
            if (isLong) o.longCount++
            long = if (isLong) {
                JSONObject()
                    .put("id", UUID.randomUUID().toString())
                    .put("time", System.currentTimeMillis() - (now - start))
                    .put("durationMs", duration)
                    .put("cpuMs", cpu)
                    .put("target", target)
                    .put("category", category)
                    .put("screen", ActivityTracker.current?.javaClass?.simpleName ?: "")
                    .put("samples", samplesJson(currentSamples))
                    .put("lines", counts(currentLines, "line", 10))
            } else {
                null
            }
            currentSamples = null
        }
        if (long != null) {
            val c = connection ?: return
            worker?.post { runCatching { c.send("longMessage", long) } }
        }
    }

    private val sampler = object : Runnable {
        override fun run() {
            if (connection == null) return
            val start = currentStart
            if (start != 0L) {
                val stack = runCatching { Looper.getMainLooper().thread.stackTrace }.getOrNull()
                if (stack != null && stack.isNotEmpty()) record(start, stack)
            }
            worker?.postDelayed(this, sampleIntervalMs)
        }
    }

    private fun record(start: Long, stack: Array<StackTraceElement>) {
        // Drop the Looper frames under the message; they're the same for every sample.
        val end = stack.indexOfFirst { it.className == "android.os.Looper" }.let { if (it <= 0) stack.size else it }
        val frames = stack.copyOfRange(0, end)
        if (frames.isEmpty()) return
        val appFrames = frames.filter(::isAppFrame)
        // The line to look at: the top-most frame in the app's own code, or the top frame if the
        // sample is entirely in framework code.
        // Prefer the app's own code, then a library it called, then the framework frame on top.
        val line = location(frames.firstOrNull(::isOwnFrame) ?: appFrames.firstOrNull() ?: frames[0])
        val chain = (appFrames.ifEmpty { frames.toList() }).take(CHAIN_FRAMES).joinToString("\n", transform = ::location)
        val key = frames.take(MAX_FRAMES).joinToString("\n", transform = ::location)
        synchronized(lock) {
            if (currentStart != start) return // Message finished while we were sampling.
            val m = methods.getOrPut(line) { CodeLine() }
            m.samples++
            m.callers.bump(chain, 20)
            totalSamples++
            occupants.getOrPut(currentTarget) { Occupant(currentTarget, categorize(currentTarget)) }.apply {
                samples++
                lines.bump(line, 50)
                stacks.bump(chain, 20)
            }
            val samples = currentSamples ?: HashMap<String, Int>().also { currentSamples = it }
            samples.bump(key, 50)
            currentLines.bump(line, 50)
        }
    }

    /** Counts [key], keeping at most [max] distinct keys. */
    private fun MutableMap<String, Int>.bump(key: String, max: Int) {
        if (size < max || containsKey(key)) this[key] = (this[key] ?: 0) + 1
    }

    private fun location(e: StackTraceElement) =
        "${e.className}.${e.methodName} (${e.fileName ?: "?"}:${e.lineNumber})"

    private fun counts(map: Map<String, Int>, name: String, limit: Int): JSONArray {
        val out = JSONArray()
        map.entries.sortedByDescending { it.value }.take(limit).forEach {
            out.put(JSONObject().put(name, it.key).put("samples", it.value))
        }
        return out
    }

    private val reporter = object : Runnable {
        override fun run() {
            val c = connection ?: return
            val window: JSONObject
            val occ: JSONObject
            synchronized(lock) {
                val now = SystemClock.uptimeMillis()
                // A message still running counts as busy for the time it has run in this window.
                val running = currentStart.let { if (it != 0L) now - maxOf(it, windowStart) else 0L }
                val length = (now - windowStart).coerceAtLeast(1)
                val busy = (windowBusy + running).coerceAtMost(length)
                val split = JSONObject()
                windowByCategory.forEach { (k, v) -> split.put(k, v) }
                window = JSONObject()
                    .put("time", System.currentTimeMillis())
                    .put("windowMs", length)
                    .put("busyMs", busy)
                    .put("utilization", busy * 100.0 / length)
                    .put("cpuMs", windowCpu)
                    .put("messages", windowMessages)
                    .put("byCategory", split)
                    .put("runningMs", if (currentStart != 0L) now - currentStart else 0)
                    .put("runningTarget", if (currentStart != 0L) currentTarget else "")
                    .put("screen", ActivityTracker.current?.javaClass?.simpleName ?: "")
                windowStart = now
                windowBusy = -running // The running part is counted again when the message ends.
                windowCpu = 0
                windowMessages = 0
                windowByCategory.clear()
                occ = occupantsJson()
            }
            runCatching {
                c.send("window", window)
                c.send("occupants", occ)
            }.onFailure { Log.w(TAG, "Main thread report failed", it) }
            worker?.postDelayed(this, 1000)
        }
    }

    private fun occupantsJson(): JSONObject {
        val list = JSONArray()
        occupants.values.sortedByDescending { it.totalMs }.take(MAX_ROWS).forEach {
            list.put(
                JSONObject()
                    .put("target", it.target)
                    .put("category", it.category)
                    .put("count", it.count)
                    .put("totalMs", it.totalMs)
                    .put("maxMs", it.maxMs)
                    .put("longCount", it.longCount)
                    .put("samples", it.samples)
                    .put("cpuMs", it.cpuMs)
                    .put("lines", counts(it.lines, "line", 15))
                    .put("stacks", counts(it.stacks, "stack", 5)),
            )
        }
        val top = JSONArray()
        methods.entries.sortedByDescending { it.value.samples }.take(MAX_ROWS).forEach {
            top.put(
                JSONObject()
                    .put("method", it.key)
                    .put("samples", it.value.samples)
                    .put("callers", counts(it.value.callers, "stack", 5)),
            )
        }
        return JSONObject()
            .put("sinceMs", SystemClock.uptimeMillis() - sinceReset)
            .put("busyMs", occupants.values.sumOf { it.totalMs })
            .put("occupants", list)
            .put("methods", top)
            .put("totalSamples", totalSamples)
            .put("sampleIntervalMs", sampleIntervalMs)
            .put("thresholdMs", thresholdMs)
            .put("appPackage", appPackage)
    }

    private fun samplesJson(samples: Map<String, Int>?): JSONArray {
        val out = JSONArray()
        samples?.entries?.sortedByDescending { it.value }?.forEach {
            out.put(JSONObject().put("stack", it.key).put("count", it.value))
        }
        return out
    }

    private fun resetTotals() {
        occupants.clear()
        methods.clear()
        totalSamples = 0
        sinceReset = SystemClock.uptimeMillis()
    }

    /**
     * ">>>>> Dispatching to Handler (android.view.Choreographer$FrameHandler) {1a2b3c}
     * android.view.Choreographer$FrameDisplayEventReceiver@4d5e: 0" becomes
     * "Choreographer$FrameDisplayEventReceiver via Choreographer$FrameHandler".
     */
    internal fun parseTarget(line: String): String {
        val handler = line.substringAfter("Handler (", "").substringBefore(")", "")
        val rest = line.substringAfter("} ", "")
        val callback = rest.substringBeforeLast(": ").substringBefore("@").trim()
        val what = rest.substringAfterLast(": ", "").trim()
        val h = handler.ifEmpty { "?" }
        return when {
            callback.isNotEmpty() && callback != "null" -> "$callback  ←  $h"
            else -> "$h  what=$what"
        }
    }

    private fun categorize(target: String): String = when {
        "Choreographer" in target -> "frame"
        "InputEventReceiver" in target || "ViewRootImpl\$ViewRootHandler" in target && "what=" in target -> "input"
        "ActivityThread\$H" in target -> "lifecycle"
        "kotlinx.coroutines" in target -> "coroutine"
        appPackage.isNotEmpty() && appPackage in target -> "app"
        else -> "other"
    }

    /** "com.acme." for "com.acme.shop": the app's own code usually lives under this root. */
    private val appRoot = appPackage.split('.').take(2).joinToString(".", postfix = ".")

    /** Not Android, Java/Kotlin or Slicker: the app's code or a library it uses. */
    private fun isAppFrame(e: StackTraceElement): Boolean {
        val c = e.className
        if (appPackage.isNotEmpty() && c.startsWith(appPackage)) return true
        return SYSTEM_PREFIXES.none { c.startsWith(it) }
    }

    /** The app's own code only (no libraries), as the desktop's "Only my code" filter sees it. */
    private fun isOwnFrame(e: StackTraceElement): Boolean {
        val c = e.className
        if ("\$\$ExternalSynthetic" in c) return false
        if (appPackage.isNotEmpty() && c.startsWith(appPackage)) return true
        return appPackage.isNotEmpty() && isAppFrame(e) && c.startsWith(appRoot)
    }

    private companion object {
        const val TAG = "Slicker"
        const val MAX_FRAMES = 25
        const val CHAIN_FRAMES = 8
        const val MAX_ROWS = 50
        val SYSTEM_PREFIXES = listOf(
            "android.", "androidx.", "com.android.", "java.", "javax.", "kotlin.", "kotlinx.",
            "dalvik.", "libcore.", "sun.", "com.google.android.", "dev.slicker.",
        )
    }
}
