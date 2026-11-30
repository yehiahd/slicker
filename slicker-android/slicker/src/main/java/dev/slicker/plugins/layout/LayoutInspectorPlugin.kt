package dev.slicker.plugins.layout

import android.app.Activity
import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.WeakHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Desktop plugin id "ui-debugger" (Flipper's UI Debugger plugin, "Layout Inspector" in the sidebar).
 * While the desktop plugin is open, the app sends the current screen's View and Compose tree with
 * bounds, attributes and a screenshot, re-sending whenever a window redraws (at most every
 * [MIN_INTERVAL_MS]).
 */
class LayoutInspectorPlugin(context: Context) : SlickerPlugin {
    override val id = "ui-debugger"

    private val app = context.applicationContext as Application
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "slicker-layout") }
    private val registry = MetadataRegistry()
    private val compose: ComposeScanner? = createComposeScanner(registry)
    private val scanner = ViewScanner(registry, compose)

    /** Activities, as a fallback when window roots can't be read via reflection. */
    private val activities = WeakHashMap<Activity, Boolean>()
    private val observed = WeakHashMap<View, ViewTreeObserver.OnDrawListener>()

    @Volatile private var connection: SlickerConnection? = null
    @Volatile private var dirty = true
    private var scheduled = false
    private var lastScan = 0L

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) { activities[a] = true }
            override fun onActivityResumed(a: Activity) = invalidate()
            override fun onActivityDestroyed(a: Activity) { activities.remove(a); invalidate() }
            override fun onActivityStarted(a: Activity) = Unit
            override fun onActivityPaused(a: Activity) = Unit
            override fun onActivityStopped(a: Activity) = Unit
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) = Unit
        })
    }

    override fun onConnect(connection: SlickerConnection) {
        registry.reset()
        this.connection = connection
        connection.receive("editAttribute") { params, responder ->
            val nodeId = params.get("nodeId")
            val path = params.getJSONArray("metadataIdPath")
            val attribute = registry.name(path.getInt(path.length() - 1))
            val value = params.opt("value")
            val hint = params.optString("compoundTypeHint").ifEmpty { null }
            var ok = false
            val done = CountDownLatch(1)
            main.post {
                ok = runCatching { scanner.edit(nodeId, attribute ?: "", value, hint) }.getOrDefault(false)
                invalidate()
                done.countDown()
            }
            done.await(2, TimeUnit.SECONDS)
            if (ok) responder.success(null) else responder.error("$attribute can't be edited here")
        }
        connection.receive("highlight") { params, responder ->
            val rect = params.optJSONObject("rect")
            main.post { highlight(rect) }
            responder.success(null)
        }
        connection.receive("onTraversalModeChange") { _, responder -> responder.success(null) }
        connection.receive("additionalNodeInspectionChange") { _, responder -> responder.success(null) }
        connection.receive("onCustomAction") { _, responder -> responder.success(JSONObject().put("result", JSONObject.NULL)) }
        dirty = true
        main.post { schedule() }
    }

    override fun onDisconnect() {
        connection = null
        main.post { highlight(null) }
    }

    private var highlighted: Pair<View, Drawable>? = null
    private var ignoreDrawsUntil = 0L

    /** Outlines [rect] (screen pixels) on top of the app; null removes the outline. */
    private fun highlight(rect: JSONObject?) {
        highlighted?.let { (view, drawable) -> view.overlay.remove(drawable) }
        highlighted = null
        val top = windowRoots().lastOrNull() ?: return
        if (rect == null) return
        val location = IntArray(2).also(top::getLocationOnScreen)
        val stroke = (3 * app.resources.displayMetrics.density).toInt()
        val drawable = GradientDrawable().apply {
            setStroke(stroke, 0xFFFF2D95.toInt())
            setColor(0x33FF2D95)
            val x = rect.getInt("x") - location[0]
            val y = rect.getInt("y") - location[1]
            setBounds(x, y, x + rect.getInt("width"), y + rect.getInt("height"))
        }
        ignoreDrawsUntil = SystemClock.uptimeMillis() + 200
        top.overlay.add(drawable)
        highlighted = top to drawable
    }

    private fun invalidate() {
        dirty = true
        if (connection != null) main.post { schedule() }
    }

    /** Main thread. Coalesces redraws into one scan every [MIN_INTERVAL_MS]. */
    private fun schedule() {
        if (scheduled || connection == null) return
        scheduled = true
        val wait = (lastScan + MIN_INTERVAL_MS - SystemClock.uptimeMillis()).coerceAtLeast(0)
        main.postDelayed({
            scheduled = false
            if (connection != null && dirty) {
                dirty = false
                lastScan = SystemClock.uptimeMillis()
                try {
                    scan()
                } catch (t: Throwable) {
                    Log.w(TAG, "Layout scan failed", t)
                    sendError(t)
                }
            }
        }, wait)
    }

    /** Main thread: reads the tree and draws the snapshot; JSON and PNG encoding go to [worker]. */
    private fun scan() {
        val started = SystemClock.uptimeMillis()
        val roots = windowRoots()
        roots.forEach(::observe)

        val metrics = app.resources.displayMetrics
        val root = Node(
            id = ROOT_ID,
            name = app.applicationInfo.loadLabel(app.packageManager).toString(),
            qualifiedName = app.packageName,
            bounds = boundsJson(0, 0, metrics.widthPixels, metrics.heightPixels),
            attributes = AttributesBuilder(registry).apply {
                section("Application") {
                    text("Package", app.packageName)
                    put("Screen size", sizeOf(metrics.widthPixels, metrics.heightPixels))
                    put("Density", numberOf(metrics.density))
                    put("Windows", numberOf(roots.size))
                }
            }.json,
            tags = listOf("Android", "TreeRoot"),
        )
        val nodes = mutableListOf(root)
        scanner.views.clear()
        compose?.clear()
        val location = IntArray(2)
        for (view in roots) {
            view.getLocationOnScreen(location)
            root.children.add(scanner.scanWindow(view, ROOT_ID, location[0], location[1], nodes).id)
        }
        val top = roots.lastOrNull()
        root.activeChild = top?.let { ViewScanner.idOf(it) }
        val bitmap = top?.let(::snapshot)
        val traversalMs = SystemClock.uptimeMillis() - started

        worker.execute {
            val current = connection ?: return@execute
            try {
                // init and all metadata go with every frame: a second desktop window, or one that
                // reloaded, only gets what is sent after it opened.
                current.send("init", initEvent())
                current.send("metadataUpdate", JSONObject().put("attributeMetadata", registry.all()))
                val frame = JSONObject()
                    .put("frameTime", System.currentTimeMillis())
                    .put("nodes", JSONArray(nodes.map { it.toJson() }))
                if (bitmap != null) {
                    val png = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, png)
                    bitmap.recycle()
                    frame.put(
                        "snapshot",
                        JSONObject()
                            .put("nodeId", ViewScanner.idOf(top))
                            .put("data", Base64.encodeToString(png.toByteArray(), Base64.NO_WRAP)),
                    )
                }
                current.send("frameScan", frame)
                Log.d(TAG, "Sent ${nodes.size} nodes (traversal ${traversalMs}ms)")
            } catch (t: Throwable) {
                Log.w(TAG, "Sending layout failed", t)
            }
        }
    }

    private fun initEvent() = JSONObject()
        .put("rootId", ROOT_ID)
        .put("supportedTraversalModes", JSONArray(listOf("view-hierarchy")))
        .put("currentTraversalMode", "view-hierarchy")

    private fun snapshot(view: View): Bitmap? {
        if (view.width <= 0 || view.height <= 0) return null
        // Keep the device-side outline out of the snapshot.
        val outline = highlighted?.takeIf { it.first === view }?.second
        outline?.let {
            // Removing and re-adding the outline redraws the window; don't rescan for that.
            ignoreDrawsUntil = SystemClock.uptimeMillis() + 200
            view.overlay.remove(it)
        }
        return runCatching {
            Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        }.getOrNull().also { outline?.let { view.overlay.add(it) } }
    }

    /** Redraws of any window mark the tree dirty. */
    private fun observe(view: View) {
        if (observed.containsKey(view)) return
        val listener = ViewTreeObserver.OnDrawListener {
            if (!dirty && SystemClock.uptimeMillis() > ignoreDrawsUntil) invalidate()
        }
        runCatching { view.viewTreeObserver.addOnDrawListener(listener) }
        observed[view] = listener
    }

    /** Visible window roots (activities, dialogs, popups), bottom to top. */
    private fun windowRoots(): List<View> {
        val all = reflectedRoots() ?: activities.keys.mapNotNull { it.window?.decorView }
        return all.filter { it.isAttachedToWindow && it.visibility == View.VISIBLE && it.width > 0 }
    }

    @Suppress("PrivateApi", "DiscouragedPrivateApi")
    private fun reflectedRoots(): List<View>? = runCatching {
        val global = Class.forName("android.view.WindowManagerGlobal")
        val instance = global.getMethod("getInstance").invoke(null)
        val field = global.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (field.get(instance) as List<View>).toList()
    }.getOrNull()

    private fun sendError(t: Throwable) {
        connection?.send(
            "traversalError",
            JSONObject()
                .put("nodeName", "Window")
                .put("errorType", t.javaClass.simpleName)
                .put("errorMessage", t.message ?: "")
                .put("stack", Log.getStackTraceString(t)),
        )
    }

    private companion object {
        const val TAG = "Slicker"
        const val ROOT_ID = 1
        const val MIN_INTERVAL_MS = 500L

        /** Compose is optional: don't touch its classes unless they're on the classpath. */
        fun createComposeScanner(registry: MetadataRegistry): ComposeScanner? = runCatching {
            Class.forName("androidx.compose.ui.platform.ViewRootForTest")
            ComposeScanner.create(registry)
        }.getOrNull()
    }
}
