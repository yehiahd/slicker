package dev.slicker

import android.content.Context
import android.app.Application
import dev.slicker.core.ActivityTracker
import dev.slicker.core.SlickerClient
import dev.slicker.plugins.performance.PerformancePlugin
import dev.slicker.plugins.mainthread.MainThreadPlugin
import dev.slicker.plugins.startup.StartupPlugin
import dev.slicker.plugins.environments.EnvironmentsPlugin
import dev.slicker.plugins.storage.StoragePlugin
import dev.slicker.plugins.notifications.NotificationsPlugin
import dev.slicker.plugins.location.LocationPlugin
import dev.slicker.plugins.battery.BatteryPlugin
import dev.slicker.plugins.dependencies.DependenciesPlugin
import dev.slicker.plugins.actions.ActionsPlugin
import dev.slicker.plugins.analytics.AnalyticsPlugin
import dev.slicker.plugins.flags.FlagsPlugin
import dev.slicker.plugins.layout.LayoutInspectorPlugin
import dev.slicker.plugins.websockets.SlickerWebSocketFactory
import dev.slicker.plugins.websockets.WebSocketsPlugin
import dev.slicker.plugins.databases.DatabasesPlugin
import dev.slicker.plugins.network.SlickerInterceptor
import dev.slicker.plugins.network.NetworkPlugin
import dev.slicker.plugins.preferences.PreferencesPlugin
import android.os.Bundle
import dev.slicker.plugins.deeplinks.DeepLinksPlugin
import dev.slicker.plugins.device.DeviceSettingsPlugin
import dev.slicker.plugins.overview.OverviewPlugin
import dev.slicker.plugins.permissions.PermissionsPlugin
import okhttp3.Interceptor
import okhttp3.WebSocket

/**
 * Entry point. Call [start] from Application.onCreate and add [networkInterceptor] to your OkHttpClient.
 * Does nothing in non-debuggable builds.
 */
object Slicker {
    private val networkPlugin = NetworkPlugin()
    private val interceptor = SlickerInterceptor(networkPlugin)
    private val analyticsPlugin = AnalyticsPlugin()
    private val flagsPlugin = FlagsPlugin()
    private val actionsPlugin = ActionsPlugin()
    private val webSocketsPlugin = WebSocketsPlugin()
    private var environmentsPlugin: EnvironmentsPlugin? = null
    private var notificationsPlugin: NotificationsPlugin? = null

    @Volatile internal var client: SlickerClient? = null
        private set

    @Synchronized
    fun start(context: Context, config: SlickerConfig = SlickerConfig()) {
        if (client != null || !SlickerClient.isDebuggable(context)) return
        ActivityTracker.install(context.applicationContext as Application)
        client = SlickerClient(context, config).apply {
            addPlugin(networkPlugin)
            addPlugin(analyticsPlugin)
            flagsPlugin.init(context)
            addPlugin(flagsPlugin)
            addPlugin(actionsPlugin)
            addPlugin(webSocketsPlugin)
            addPlugin(DatabasesPlugin(context))
            addPlugin(PreferencesPlugin(context, config.preferenceFiles))
            addPlugin(LayoutInspectorPlugin(context))
            addPlugin(PerformancePlugin(config.strictMode))
            addPlugin(MainThreadPlugin(context.packageName))
            val startup = StartupPlugin(context).also(::addPlugin)
            val environments = EnvironmentsPlugin(context).also { environmentsPlugin = it }
            addPlugin(environments)
            addPlugin(StoragePlugin(context))
            addPlugin(NotificationsPlugin(context).also { notificationsPlugin = it })
            val location = LocationPlugin(context).also(::addPlugin)
            val battery = BatteryPlugin(context).also(::addPlugin)
            addPlugin(DependenciesPlugin(context))
            addPlugin(DeviceSettingsPlugin(context))
            addPlugin(DeepLinksPlugin(context))
            addPlugin(PermissionsPlugin(context))
            addPlugin(
                OverviewPlugin(
                    context,
                    simulations = { simulations(location, environments, battery) },
                    lastLaunch = startup::lastLaunch,
                    lastExit = startup::lastExit,
                ),
            )
            leaksPlugin(context)?.let(::addPlugin)
            start()
        }
    }

    @Synchronized
    fun stop() {
        client?.stop()
        client = null
    }

    fun networkInterceptor(): Interceptor = interceptor

    /**
     * Wraps [factory] (usually your OkHttpClient) so its WebSockets show up in the desktop
     * WebSockets plugin: connection events and every message sent and received.
     *
     * ```
     * val socket = Slicker.webSocketFactory(client).newWebSocket(request, listener)
     *
     * // Socket.IO
     * options.webSocketFactory = Slicker.webSocketFactory(client)
     * ```
     */
    @JvmStatic
    fun webSocketFactory(factory: WebSocket.Factory): WebSocket.Factory =
        SlickerWebSocketFactory(factory, webSocketsPlugin)

    /**
     * Shows an analytics event in the desktop Analytics plugin. Call it next to your real tracking
     * call (or from your analytics wrapper). [source] is an optional label such as "Firebase".
     * Values can be strings, numbers, booleans, lists, maps or Bundles; anything else uses toString().
     */
    @JvmStatic
    @JvmOverloads
    fun logEvent(name: String, properties: Map<String, Any?> = emptyMap(), source: String? = null) {
        if (client == null) return
        analyticsPlugin.logEvent(name, properties, source)
    }

    /** Same as [logEvent], for Firebase-style Bundle parameters. */
    @JvmStatic
    @JvmOverloads
    fun logEvent(name: String, params: Bundle?, source: String? = null) {
        if (client == null) return
        val properties = params?.keySet()?.associateWith {
            @Suppress("DEPRECATION")
            params.get(it)
        } ?: emptyMap()
        analyticsPlugin.logEvent(name, properties, source)
    }

    /**
     * Reads a feature flag. Pass the value your app would use (a default, or what Remote Config
     * returned); you get it back unless an override is set in the desktop Flags plugin.
     *
     * ```
     * val newCheckout = Slicker.flag("new_checkout", remoteConfig.getBoolean("new_checkout"))
     * ```
     * The flag shows up on the desktop the first time it is read.
     */
    @JvmStatic
    fun flag(key: String, value: Boolean): Boolean = flagsPlugin.read(key, value)

    @JvmStatic
    fun flag(key: String, value: String): String = flagsPlugin.read(key, value)

    @JvmStatic
    fun flag(key: String, value: Int): Int = flagsPlugin.read(key, value)

    @JvmStatic
    fun flag(key: String, value: Long): Long = flagsPlugin.read(key, value)

    @JvmStatic
    fun flag(key: String, value: Double): Double = flagsPlugin.read(key, value)

    /** Called on the main thread with the flag's key when an override is set or cleared. */
    @JvmStatic
    fun onFlagChanged(listener: (key: String) -> Unit) = flagsPlugin.addListener(listener)

    /**
     * Adds a button to the desktop Actions plugin. Pressing it runs [action] on the main thread.
     * Adding an action with the same [name] again replaces it.
     *
     * ```
     * Slicker.addAction("Log out", group = "Account") { session.logout() }
     * ```
     */
    @JvmStatic
    @JvmOverloads
    fun addAction(name: String, group: String? = null, description: String? = null, action: () -> Unit) =
        actionsPlugin.add(name, group, description, null) { action() }

    /**
     * Adds a button with a text field to the desktop Actions plugin. The field starts with [input];
     * pressing the button runs [action] on the main thread with the text that was entered.
     *
     * ```
     * Slicker.addAction("Set base URL", group = "Environment", input = config.baseUrl) { url ->
     *     config.setBaseUrl(url)
     * }
     * ```
     */
    @JvmStatic
    @JvmOverloads
    fun addAction(
        name: String,
        group: String? = null,
        description: String? = null,
        input: String,
        action: (String) -> Unit,
    ) = actionsPlugin.add(name, group, description, input, action)

    @JvmStatic
    fun removeAction(name: String) = actionsPlugin.remove(name)

    /**
     * Declares a setting the desktop Environments plugin can switch, such as your API base URL, and
     * returns its current value: [default] until another value is picked on the desktop. [options]
     * maps labels to values ("Staging" to "https://staging.example.com"); any custom value can be
     * typed too. The choice is saved on the device; restart the app from the desktop to apply it
     * everywhere, or listen with [onEnvironmentChanged].
     *
     * ```
     * val baseUrl = Slicker.environment(
     *     "API",
     *     default = "https://api.example.com",
     *     options = mapOf("Production" to "https://api.example.com", "Staging" to "https://staging.example.com"),
     * )
     * ```
     */
    @JvmStatic
    @JvmOverloads
    fun environment(
        name: String,
        default: String,
        options: Map<String, String> = emptyMap(),
        description: String? = null,
    ): String = environmentsPlugin?.read(name, default, options, description) ?: default

    /** Called on the main thread with the environment's name when it is changed from the desktop. */
    @JvmStatic
    fun onEnvironmentChanged(listener: (name: String) -> Unit) {
        environmentsPlugin?.addListener(listener)
    }

    /**
     * Shows a push message in the desktop Notifications plugin. Call it first thing in your
     * FirebaseMessagingService.onMessageReceived with the RemoteMessage (read by reflection, so
     * Slicker has no Firebase dependency).
     *
     * ```
     * override fun onMessageReceived(message: RemoteMessage) {
     *     Slicker.logPush(message)
     *     ...
     * }
     * ```
     */
    @JvmStatic
    fun logPush(remoteMessage: Any) {
        notificationsPlugin?.logRemoteMessage(remoteMessage)
    }

    /** Same as [logPush] for pushes from other providers: the data payload plus optional title and body. */
    @JvmStatic
    @JvmOverloads
    fun logPush(data: Map<String, String>, title: String? = null, body: String? = null, source: String = "Push") {
        notificationsPlugin?.logPush(source, null, data, title, body, null)
    }

    /**
     * Lets the desktop Notifications plugin send test pushes into your app. [handler] runs on the main
     * thread with the data payload, title and body; handle them the way you handle a real push.
     *
     * ```
     * Slicker.onTestPush { data, title, body -> pushHandler.handle(data, title, body) }
     * ```
     */
    @JvmStatic
    fun onTestPush(handler: (data: Map<String, String>, title: String?, body: String?) -> Unit) {
        notificationsPlugin?.testPushHandler = handler
    }

    /** LeakCanary is optional: apps can exclude it, so only touch it when it's on the classpath. */
    /** What currently makes the app see a fake world, for the Overview page. */
    private fun simulations(
        location: LocationPlugin,
        environments: EnvironmentsPlugin,
        battery: BatteryPlugin,
    ): List<OverviewPlugin.Simulation> = buildList {
        location.fakeLocation()?.let {
            add(OverviewPlugin.Simulation("Location", "Fake location", "%.4f, %.4f".format(it.latitude, it.longitude)))
        }
        val conditions = networkPlugin.conditions
        if (conditions.active) {
            val parts = listOfNotNull(
                "offline".takeIf { conditions.offline },
                conditions.latencyMs.takeIf { it > 0 }?.let { "+$it ms" },
                conditions.bandwidthKbps.takeIf { it > 0 }?.let { "$it KB/s" },
                conditions.failurePercent.takeIf { it > 0 }?.let { "$it% fail" },
            )
            add(OverviewPlugin.Simulation("Network", "Network conditions", parts.joinToString(", ")))
        }
        networkPlugin.mocks.size.takeIf { it > 0 }?.let {
            add(OverviewPlugin.Simulation("Network", "Mocked responses", "$it route(s)"))
        }
        flagsPlugin.overriddenKeys().takeIf { it.isNotEmpty() }?.let {
            add(OverviewPlugin.Simulation("Flags", "Feature flag overrides", it.joinToString(", ")))
        }
        environments.overridden().takeIf { it.isNotEmpty() }?.let {
            add(OverviewPlugin.Simulation("Environments", "Environments changed", it.entries.joinToString(", ") { (k, v) -> "$k = $v" }))
        }
        runCatching { battery.state() }.getOrNull()?.let { s ->
            val parts = listOfNotNull(
                "Doze".takeIf { s.optBoolean("deviceIdle") },
                "power save".takeIf { s.optBoolean("powerSaveMode") },
                "background restricted".takeIf { s.optBoolean("backgroundRestricted") },
                s.optString("standbyBucket").takeIf { it == "rare" || it == "restricted" }?.let { "bucket $it" },
            )
            if (parts.isNotEmpty()) add(OverviewPlugin.Simulation("Battery", "Battery & background", parts.joinToString(", ")))
        }
    }

    private fun leaksPlugin(context: Context): dev.slicker.plugins.leaks.LeaksPlugin? = runCatching {
        Class.forName("leakcanary.LeakCanary")
        dev.slicker.plugins.leaks.LeaksPlugin(context).apply { install() }
    }.getOrNull()
}
