package dev.slicker.plugins.dependencies

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Properties
import java.util.zip.ZipFile

/**
 * Desktop plugin id "Dependencies". Lists what is inside the installed app: libraries (from the
 * `META-INF/<group>_<artifact>.version` and `*.properties` files that AndroidX, Kotlin, Play services,
 * Firebase and others ship), native libraries, manifest components and permissions.
 */
class DependenciesPlugin(context: Context) : SlickerPlugin {
    override val id = "Dependencies"

    private val app = context.applicationContext

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("inventory") { _, responder ->
            runCatching { inventory() }.fold({ responder.success(it) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    private fun inventory(): JSONObject {
        val pm = app.packageManager
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        @Suppress("DEPRECATION")
        val info = pm.getPackageInfo(app.packageName, flags)
        val apks = listOf(app.applicationInfo.sourceDir) + (app.applicationInfo.splitSourceDirs ?: emptyArray())

        val libraries = sortedMapOf<String, JSONObject>()
        val native = JSONArray()
        for (path in apks) {
            ZipFile(File(path)).use { zip ->
                for (entry in zip.entries()) {
                    val name = entry.name
                    when {
                        name.startsWith("META-INF/") && name.endsWith(".version") && name.indexOf('/', 9) < 0 -> {
                            val id = name.removePrefix("META-INF/").removeSuffix(".version")
                            // A few libraries ship a broken file (e.g. a Gradle task description).
                            val version = zip.getInputStream(entry).bufferedReader().readText().trim()
                                .takeIf { it.isNotEmpty() && it.length <= 40 && it.none(Char::isWhitespace) } ?: "unknown"
                            libraries[id] = library(id.replaceFirst('_', ':'), version, "META-INF/$id.version")
                        }
                        name.endsWith(".properties") && !name.contains('/') -> {
                            // Play services and Firebase: <artifact>.properties with version=...
                            val props = Properties().apply { zip.getInputStream(entry).use { load(it) } }
                            val version = props.getProperty("version") ?: continue
                            val client = props.getProperty("client") ?: name.removeSuffix(".properties")
                            libraries[client] = library(client, version, name)
                        }
                        name.startsWith("lib/") && name.endsWith(".so") -> native.put(
                            JSONObject().put("abi", name.split('/')[1]).put("name", name.substringAfterLast('/'))
                                .put("size", entry.size).put("apk", File(path).name),
                        )
                    }
                }
            }
        }
        return JSONObject()
            .put("app", appInfo(info))
            .put("libraries", JSONArray(libraries.values))
            .put("nativeLibraries", native)
            .put("components", components(info))
            .put("permissions", permissions(info))
    }

    private fun library(id: String, version: String, source: String) = JSONObject()
        .put("id", id)
        .put("group", id.substringBefore(':', ""))
        .put("version", version)
        .put("source", source)

    private fun appInfo(info: PackageInfo) = JSONObject()
        .put("package", info.packageName)
        .put("versionName", info.versionName ?: "")
        .put("versionCode", if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong())
        .put("minSdk", if (Build.VERSION.SDK_INT >= 24) app.applicationInfo.minSdkVersion else JSONObject.NULL)
        .put("targetSdk", app.applicationInfo.targetSdkVersion)
        .put("deviceSdk", Build.VERSION.SDK_INT)
        .put("splits", app.applicationInfo.splitSourceDirs?.size ?: 0)
        .put("firstInstall", info.firstInstallTime)
        .put("lastUpdate", info.lastUpdateTime)

    private fun components(info: PackageInfo): JSONArray {
        val out = JSONArray()
        fun add(type: String, name: String, exported: Boolean, enabled: Boolean, extra: String? = null) {
            out.put(
                JSONObject().put("type", type).put("name", name).put("exported", exported).put("enabled", enabled)
                    .put("extra", extra ?: JSONObject.NULL),
            )
        }
        info.activities?.forEach { add("Activity", it.name, it.exported, it.enabled) }
        info.services?.forEach { add("Service", it.name, it.exported, it.enabled, it.permission) }
        info.receivers?.forEach { add("Receiver", it.name, it.exported, it.enabled, it.permission) }
        info.providers?.forEach { add("Provider", it.name, it.exported, it.enabled, it.authority) }
        return out
    }

    private fun permissions(info: PackageInfo): JSONArray {
        val out = JSONArray()
        val names = info.requestedPermissions ?: return out
        val flags = info.requestedPermissionsFlags
        names.forEachIndexed { i, name ->
            val granted = flags != null && flags[i] and PackageInfo.REQUESTED_PERMISSION_GRANTED != 0
            val dangerous = runCatching {
                @Suppress("DEPRECATION")
                app.packageManager.getPermissionInfo(name, 0).protectionLevel and 0xf == 1
            }.getOrDefault(false)
            out.put(JSONObject().put("name", name).put("granted", granted).put("dangerous", dangerous))
        }
        return out
    }
}
