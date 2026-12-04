package dev.slicker.plugins.performance

import android.app.Activity
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper

import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import android.util.Printer
import android.view.FrameMetrics
import android.view.Window
import dev.slicker.core.ActivityCallbacks
import dev.slicker.core.ActivityTracker
import dev.slicker.core.MainLooperMonitor
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

/**
 * Desktop plugin id "Performance". While the desktop plugin is open: a sample every second (FPS,
 * janky frames, worst frame, memory, CPU) plus events for main-thread blocks and StrictMode
 * violations, each with a stack trace and the screen it happened on.
 */
class PerformancePlugin(private val strictMode: Boolean) : SlickerPlugin {
    override val id = "Performance"

    @Volatile private var connection: SlickerConnection? = null
    private val main = Handler(Looper.getMainLooper())
    private var thread: HandlerThread? = null
    private var worker: Handler? = null

    // Frames, written from the frame-metrics thread and read by the sampler.
    private val frames = AtomicLong()
    private val janky = AtomicLong()
    private val worstNanos = AtomicLong()
    private var observedWindow: Window? = null
    private var frameListener: Window.OnFrameMetricsAvailableListener? = null

    // Main-thread watchdog.
    @Volatile private var messageStart = 0L
    @Volatile private var capturedStack: Array<StackTraceElement>? = null

    // CPU.
    private var lastCpuTicks = -1L
    private var lastCpuTime = 0L
    private val cores = Runtime.getRuntime().availableProcessors()

    init {
        ActivityTracker.addListener(object : ActivityCallbacks() {
            override fun onActivityResumed(a: Activity) {
                if (connection != null) observeFrames(a.window)
            }
        })
        if (strictMode) enableStrictMode()
    }

    override fun onConnect(connection: SlickerConnection) {
        this.connection = connection
        val t = HandlerThread("slicker-perf").apply { start() }
        thread = t
        worker = Handler(t.looper)
        main.post {
            ActivityTracker.current?.let { observeFrames(it.window) }
            MainLooperMonitor.add(looperPrinter)
        }
        worker?.post(sampler)
        worker?.post(watchdog)
    }

    override fun onDisconnect() {
        connection = null
        main.post {
            MainLooperMonitor.remove(looperPrinter)
            stopFrames()
        }
        thread?.quitSafely()
        thread = null
        worker = null
    }

    private val looperPrinter = Printer { line ->
        if (line.startsWith(">>>>>")) {
            messageStart = SystemClock.uptimeMillis()
            capturedStack = null
        } else if (line.startsWith("<<<<<")) {
            val duration = SystemClock.uptimeMillis() - messageStart
            messageStart = 0
            if (duration >= BLOCK_MS) reportBlock(duration, capturedStack)
        }
    }

    private val sampler = object : Runnable {
        override fun run() {
            val current = connection ?: return
            runCatching { current.send("sample", sample()) }
                .onFailure { Log.w(TAG, "Performance sample failed", it) }
            worker?.postDelayed(this, 1000)
        }
    }

    private val watchdog = object : Runnable {
        override fun run() {
            val start = messageStart
            if (start != 0L && capturedStack == null && SystemClock.uptimeMillis() - start >= BLOCK_MS) {
                capturedStack = Looper.getMainLooper().thread.stackTrace
            }
            if (connection != null) worker?.postDelayed(this, 50)
        }
    }

    private fun sample(): JSONObject {
        val runtime = Runtime.getRuntime()
        val count = frames.getAndSet(0)
        return JSONObject()
            .put("time", System.currentTimeMillis())
            .put("fps", count)
            .put("janky", janky.getAndSet(0))
            .put("worstFrameMs", worstNanos.getAndSet(0) / 1_000_000.0)
            .put("javaHeapMb", (runtime.totalMemory() - runtime.freeMemory()) / MB)
            .put("javaHeapMaxMb", runtime.maxMemory() / MB)
            .put("nativeHeapMb", Debug.getNativeHeapAllocatedSize() / MB)
            .put("cpu", cpuPercent())
            .put("threads", Thread.activeCount())
            .put("screen", ActivityTracker.screenName)
    }

    /** App CPU use over the last interval, as % of the whole device (all cores). */
    private fun cpuPercent(): Double {
        val ticks = runCatching {
            val fields = File("/proc/self/stat").readText().substringAfterLast(')').trim().split(' ')
            fields[11].toLong() + fields[12].toLong() // utime + stime, after pid and (comm)
        }.getOrDefault(-1)
        val now = SystemClock.elapsedRealtime()
        val result = if (ticks >= 0 && lastCpuTicks >= 0) {
            val usedMs = (ticks - lastCpuTicks) * 10.0 // clock ticks are 10 ms on Android
            usedMs / ((now - lastCpuTime) * cores) * 100
        } else 0.0
        lastCpuTicks = ticks
        lastCpuTime = now
        return result.coerceIn(0.0, 100.0)
    }

    private fun observeFrames(window: Window) {
        if (Build.VERSION.SDK_INT < 24 || observedWindow === window) return
        stopFrames()
        val budget = frameBudgetNanos(window)
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            frames.incrementAndGet()
            if (total > budget) janky.incrementAndGet()
            if (total > worstNanos.get()) worstNanos.set(total)
            if (total > SLOW_FRAME_NANOS) reportSlowFrame(metrics, total)
        }
        runCatching { window.addOnFrameMetricsAvailableListener(listener, worker ?: main) }
        observedWindow = window
        frameListener = listener
    }

    private fun stopFrames() {
        if (Build.VERSION.SDK_INT < 24) return
        val window = observedWindow ?: return
        frameListener?.let { runCatching { window.removeOnFrameMetricsAvailableListener(it) } }
        observedWindow = null
        frameListener = null
    }

    @Suppress("DEPRECATION")
    private fun frameBudgetNanos(window: Window): Long {
        val rate = window.windowManager.defaultDisplay.refreshRate.takeIf { it > 0 } ?: 60f
        return (1_000_000_000L / rate).toLong()
    }

    private fun reportSlowFrame(metrics: FrameMetrics, total: Long) {
        if (Build.VERSION.SDK_INT < 24) return
        fun ms(id: Int) = metrics.getMetric(id) / 1_000_000.0
        val parts = JSONObject()
            .put("input", ms(FrameMetrics.INPUT_HANDLING_DURATION))
            .put("animation", ms(FrameMetrics.ANIMATION_DURATION))
            .put("layoutMeasure", ms(FrameMetrics.LAYOUT_MEASURE_DURATION))
            .put("draw", ms(FrameMetrics.DRAW_DURATION))
            .put("sync", ms(FrameMetrics.SYNC_DURATION))
            .put("commandIssue", ms(FrameMetrics.COMMAND_ISSUE_DURATION))
            .put("swapBuffers", ms(FrameMetrics.SWAP_BUFFERS_DURATION))
        sendEvent("Slow frame", total / 1_000_000.0, "Frame took %.0f ms".format(total / 1_000_000.0), null, parts)
    }

    private fun reportBlock(durationMs: Long, stack: Array<StackTraceElement>?) {
        val top = stack?.firstOrNull { isAppFrame(it) }
        sendEvent(
            "Main thread blocked",
            durationMs.toDouble(),
            "Main thread busy for $durationMs ms" + (top?.let { " in ${it.className.substringAfterLast('.')}.${it.methodName}" } ?: ""),
            stack?.joinToString("\n") { "at $it" },
            null,
        )
    }

    private fun enableStrictMode() {
        if (Build.VERSION.SDK_INT < 28) return
        val executor = Executors.newSingleThreadExecutor()
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectAll()
                .penaltyListener(executor) { v -> strictViolation("Thread policy", v) }
                .build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder().detectAll()
                .penaltyListener(executor) { v -> strictViolation("VM policy", v) }
                .build(),
        )
    }

    private val recentViolations = HashMap<String, Long>()

    private fun strictViolation(policy: String, violation: Throwable) {
        val name = violation.javaClass.simpleName.removeSuffix("Violation")
        val culprit = violation.stackTrace.firstOrNull { isAppFrame(it) }
        // One file read can fire several violations from the same line: report it once.
        val key = "$policy/$name/$culprit"
        val now = SystemClock.uptimeMillis()
        synchronized(recentViolations) {
            val last = recentViolations[key]
            if (last != null && now - last < 5_000) return
            recentViolations[key] = now
        }
        val where = culprit?.let { " in ${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}" } ?: ""
        sendEvent("StrictMode", null, "$policy: $name$where", Log.getStackTraceString(violation), null)
    }

    private fun isAppFrame(e: StackTraceElement) = listOf("android.", "java.", "javax.", "kotlin.", "kotlinx.", "dalvik.", "com.android.", "androidx.", "libcore.", "sun.", "dev.slicker.plugins.")
        .none { e.className.startsWith(it) }

    private fun sendEvent(type: String, durationMs: Double?, message: String, stack: String?, details: JSONObject?) {
        val current = connection ?: return
        val event = JSONObject()
            .put("id", UUID.randomUUID().toString())
            .put("time", System.currentTimeMillis())
            .put("type", type)
            .put("message", message)
            .put("screen", ActivityTracker.screenName)
            .put("thread", if (Looper.myLooper() == Looper.getMainLooper()) "main" else Thread.currentThread().name)
        durationMs?.let { event.put("durationMs", it) }
        stack?.let { event.put("stack", it) }
        details?.let { event.put("details", it) }
        runCatching { current.send("event", event) }
    }

    private companion object {
        const val TAG = "Slicker"
        const val MB = 1024.0 * 1024.0
        const val BLOCK_MS = 300L
        const val SLOW_FRAME_NANOS = 100_000_000L // 100 ms: clearly visible stutter

    }
}
