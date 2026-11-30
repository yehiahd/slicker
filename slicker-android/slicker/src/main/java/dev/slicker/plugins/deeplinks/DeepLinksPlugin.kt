package dev.slicker.plugins.deeplinks

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.XmlResourceParser
import android.net.Uri
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

/**
 * Desktop plugin id "DeepLinks". Lists the links the app declares (VIEW intent filters in its
 * manifest) and tells which Activity of the app opens a given URI. The desktop opens links over adb.
 */
class DeepLinksPlugin(context: Context) : SlickerPlugin {
    override val id = "DeepLinks"

    private val app = context.applicationContext

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("links") { _, responder ->
            runCatching { declaredLinks() }.fold({ responder.success(JSONObject().put("links", it)) }, { responder.error(it.message ?: "$it") })
        }
        connection.receive("resolve") { params, responder ->
            runCatching {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(params.getString("uri"))).setPackage(app.packageName)
                @Suppress("DEPRECATION")
                val match = app.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY).firstOrNull()
                JSONObject().put("activity", match?.activityInfo?.name ?: JSONObject.NULL)
            }.fold({ responder.success(it) }, { responder.error(it.message ?: "$it") })
        }
    }

    override fun onDisconnect() = Unit

    /** Reads the app's own compiled manifest for activities with a VIEW intent filter. */
    private fun declaredLinks(): JSONArray {
        val out = JSONArray()
        val parser: XmlResourceParser = app.assets.openXmlResourceParser("AndroidManifest.xml")
        val ns = "http://schemas.android.com/apk/res/android"
        var activity: String? = null
        var inFilter = false
        var isView = false
        var autoVerify = false
        val schemes = mutableSetOf<String>()
        val hosts = mutableSetOf<String>()
        val paths = mutableSetOf<String>()
        parser.use {
            while (it.next() != XmlPullParser.END_DOCUMENT) {
                when (it.eventType) {
                    XmlPullParser.START_TAG -> when (it.name) {
                        "activity", "activity-alias" -> activity = it.getAttributeValue(ns, "name")
                        "intent-filter" -> {
                            inFilter = true; isView = false
                            autoVerify = it.getAttributeValue(ns, "autoVerify") == "true"
                            schemes.clear(); hosts.clear(); paths.clear()
                        }
                        "action" -> if (inFilter && it.getAttributeValue(ns, "name") == Intent.ACTION_VIEW) isView = true
                        "data" -> if (inFilter) {
                            it.getAttributeValue(ns, "scheme")?.let(schemes::add)
                            it.getAttributeValue(ns, "host")?.let(hosts::add)
                            listOf("path", "pathPrefix", "pathPattern", "pathAdvancedPattern", "pathSuffix").forEach { key ->
                                it.getAttributeValue(ns, key)?.let { v -> paths.add(if (key == "path") v else "$v ($key)") }
                            }
                        }
                    }
                    XmlPullParser.END_TAG -> when (it.name) {
                        "intent-filter" -> {
                            if (isView && schemes.isNotEmpty() && activity != null) {
                                val name = activity!!.let { a -> if (a.startsWith(".")) app.packageName + a else a }
                                val examples = JSONArray()
                                schemes.forEach { s ->
                                    (hosts.ifEmpty { setOf("") }).forEach { h ->
                                        val path = paths.firstOrNull()?.substringBefore(" (")?.takeIf { p -> !p.contains('*') } ?: ""
                                        examples.put(if (h.isEmpty()) "$s:$path" else "$s://$h$path")
                                    }
                                }
                                out.put(
                                    JSONObject()
                                        .put("activity", name)
                                        .put("schemes", JSONArray(schemes.toList()))
                                        .put("hosts", JSONArray(hosts.toList()))
                                        .put("paths", JSONArray(paths.toList()))
                                        .put("autoVerify", autoVerify)
                                        .put("examples", examples),
                                )
                            }
                            inFilter = false
                        }
                        "activity", "activity-alias" -> activity = null
                    }
                }
            }
        }
        return out
    }
}
