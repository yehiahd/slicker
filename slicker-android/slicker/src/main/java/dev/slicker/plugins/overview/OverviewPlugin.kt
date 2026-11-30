package dev.slicker.plugins.overview

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.os.Process
import android.os.SystemClock
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject

/**
 * Desktop plugin id "Overview": one page per app with its build, process, the simulations other
 * plugins have turned on, and the last start and exit. Each simulation names the plugin it comes
 * from so the desktop can link to it.
 */
class OverviewPlugin(
    context: Context,
    private val simulations: () -> List<Simulation>,
    private val lastLaunch: () -> JSONObject?,
    private val lastExit: () -> JSONObject?,
) : SlickerPlugin {
    override val id = "Overview"

    /** Something that makes the app see a fake world, and the desktop plugin that controls it. */
    class Simulation(val plugin: String, val title: String, val detail: String)

    private val app = context.applicationContext

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("summary") { _, responder ->
            runCatching { summary() }.fold({ responder.success(it) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    private fun summary(): JSONObject {
        val pm = app.packageManager
        val info = pm.getPackageInfo(app.packageName, 0)
        @Suppress("DEPRECATION")
        val versionCode = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        val sims = JSONArray()
        runCatching { simulations() }.getOrDefault(emptyList()).forEach {
            sims.put(JSONObject().put("plugin", it.plugin).put("title", it.title).put("detail", it.detail))
        }
        return JSONObject()
            .put(
                "app",
                JSONObject()
                    .put("name", app.applicationInfo.loadLabel(pm).toString())
                    .put("package", app.packageName)
                    .put("versionName", info.versionName ?: "")
                    .put("versionCode", versionCode)
                    .put("debuggable", app.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0)
                    .put("targetSdk", app.applicationInfo.targetSdkVersion)
                    .put("lastUpdate", info.lastUpdateTime),
            )
            .put(
                "device",
                JSONObject()
                    .put("model", "${Build.MANUFACTURER} ${Build.MODEL}")
                    .put("android", Build.VERSION.RELEASE)
                    .put("sdk", Build.VERSION.SDK_INT),
            )
            .put(
                "process",
                JSONObject()
                    .put("pid", Process.myPid())
                    .put("uptimeMs", if (Build.VERSION.SDK_INT >= 24) SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() else JSONObject.NULL),
            )
            .put("simulations", sims)
            .put("lastLaunch", runCatching { lastLaunch() }.getOrNull() ?: JSONObject.NULL)
            .put("lastExit", runCatching { lastExit() }.getOrNull() ?: JSONObject.NULL)
    }
}
