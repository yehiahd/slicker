package dev.slicker.plugins.device

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONObject

/**
 * Desktop plugin id "DeviceSettings". Reports the display and developer settings the app currently
 * sees (dark mode, font scale, locale, density, animation scales, "Don't keep activities"); the
 * desktop changes them over adb.
 */
class DeviceSettingsPlugin(context: Context) : SlickerPlugin {
    override val id = "DeviceSettings"

    private val app = context.applicationContext

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("settings") { _, responder ->
            runCatching { settings() }.fold({ responder.success(it) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    private fun settings(): JSONObject {
        val config = app.resources.configuration
        val metrics = app.resources.displayMetrics
        val resolver = app.contentResolver
        fun global(name: String) = runCatching { Settings.Global.getFloat(resolver, name) }.getOrDefault(1f).toDouble()
        return JSONObject()
            .put("darkMode", config.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
            .put("fontScale", config.fontScale.toDouble())
            .put("locales", config.locales.toLanguageTags())
            .put("densityDpi", metrics.densityDpi)
            .put("screen", "${metrics.widthPixels}x${metrics.heightPixels}")
            .put("orientation", if (config.orientation == Configuration.ORIENTATION_LANDSCAPE) "landscape" else "portrait")
            .put("windowAnimationScale", global(Settings.Global.WINDOW_ANIMATION_SCALE))
            .put("transitionAnimationScale", global(Settings.Global.TRANSITION_ANIMATION_SCALE))
            .put("animatorDurationScale", global(Settings.Global.ANIMATOR_DURATION_SCALE))
            .put(
                "dontKeepActivities",
                runCatching { Settings.Global.getInt(resolver, Settings.Global.ALWAYS_FINISH_ACTIVITIES) == 1 }.getOrDefault(false),
            )
    }
}
