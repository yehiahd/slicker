package dev.slicker.plugins.environments

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.system.exitProcess

/**
 * Desktop plugin id "Environments". The app declares settings such as its API base URL with
 * Slicker.environment(); the desktop picks a value, which is saved on the device and returned from
 * then on. Optionally restarts the app so the new value is used everywhere.
 */
class EnvironmentsPlugin(private val context: Context) : SlickerPlugin {
    override val id = "Environments"

    private class Environment(
        val name: String,
        val default: String,
        val options: Map<String, String>,
        val description: String?,
    )

    private val prefs = context.getSharedPreferences("slicker_environments", Context.MODE_PRIVATE)
    private val environments = LinkedHashMap<String, Environment>()
    private val listeners = CopyOnWriteArrayList<(String) -> Unit>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var connection: SlickerConnection? = null

    @Synchronized
    fun read(name: String, default: String, options: Map<String, String>, description: String?): String {
        val existing = environments[name]
        if (existing == null || existing.default != default || existing.options != options) {
            environments[name] = Environment(name, default, options, description)
            send()
        }
        return prefs.getString(name, null) ?: default
    }

    fun addListener(listener: (String) -> Unit) {
        listeners.add(listener)
    }

    override fun onConnect(connection: SlickerConnection) {
        this.connection = connection
        connection.receive("set") { params, responder ->
            val name = params.getString("name")
            val value = if (params.isNull("value")) null else params.getString("value")
            prefs.edit().apply { if (value == null) remove(name) else putString(name, value) }.commit()
            send()
            main.post { listeners.forEach { it(name) } }
            responder.success(null)
        }
        connection.receive("restart") { _, responder ->
            responder.success(null)
            main.postDelayed({ restart() }, 300)
        }
        send()
    }

    /** Environments not on their default value, name to value (for Overview). */
    internal fun overridden(): Map<String, String> =
        environments.keys.filter(prefs::contains).associateWith { prefs.getString(it, null) ?: "" }

    override fun onDisconnect() {
        connection = null
    }

    @Synchronized
    private fun send() {
        val current = connection ?: return
        val list = JSONArray()
        environments.values.forEach { env ->
            val options = JSONArray()
            env.options.forEach { (label, value) -> options.put(JSONObject().put("label", label).put("value", value)) }
            list.put(
                JSONObject()
                    .put("name", env.name)
                    .put("default", env.default)
                    .put("value", prefs.getString(env.name, null) ?: env.default)
                    .put("overridden", prefs.contains(env.name))
                    .put("options", options)
                    .put("description", env.description ?: JSONObject.NULL),
            )
        }
        current.send("environments", JSONObject().put("environments", list))
    }

    /** Relaunches the app's launcher Activity in a fresh process. */
    private fun restart() {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Process.killProcess(Process.myPid())
        exitProcess(0)
    }
}
