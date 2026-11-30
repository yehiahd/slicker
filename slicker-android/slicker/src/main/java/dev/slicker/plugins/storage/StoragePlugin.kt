package dev.slicker.plugins.storage

import android.content.Context
import android.util.Base64
import dev.slicker.core.SlickerConnection
import dev.slicker.core.SlickerPlugin
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Desktop plugin id "Storage". Browse the app's private and external folders: list, preview,
 * download, upload and delete files, and read Preferences DataStore files.
 * Only paths inside the app's own folders are allowed.
 */
class StoragePlugin(private val context: Context) : SlickerPlugin {
    override val id = "Storage"

    private fun roots(): List<Pair<String, File>> {
        val data = File(context.applicationInfo.dataDir)
        return listOfNotNull(
            "App data" to data,
            "files" to context.filesDir,
            "cache" to context.cacheDir,
            "no_backup" to context.noBackupFilesDir,
            "databases" to File(data, "databases"),
            "shared_prefs" to File(data, "shared_prefs"),
            "DataStore" to File(context.filesDir, "datastore"),
            context.getExternalFilesDir(null)?.let { "External files" to it },
            context.externalCacheDir?.let { "External cache" to it },
        )
    }

    private fun allowed(file: File): Boolean {
        val path = file.canonicalPath
        return roots().any { (_, root) -> path == root.canonicalPath || path.startsWith(root.canonicalPath + "/") }
    }

    private fun resolve(params: JSONObject): File {
        val file = File(params.getString("path"))
        require(allowed(file)) { "Only the app's own folders can be accessed" }
        return file
    }

    override fun onConnect(connection: SlickerConnection) {
        connection.receive("roots") { _, responder ->
            val list = JSONArray()
            roots().forEach { (name, dir) ->
                list.put(JSONObject().put("name", name).put("path", dir.absolutePath).put("exists", dir.exists()))
            }
            responder.success(JSONObject().put("roots", list))
        }
        connection.receive("list") { params, responder ->
            runCatching {
                val dir = resolve(params)
                val entries = JSONArray()
                (dir.listFiles() ?: emptyArray())
                    .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
                    .forEach { f ->
                        entries.put(
                            JSONObject()
                                .put("name", f.name)
                                .put("path", f.absolutePath)
                                .put("isDir", f.isDirectory)
                                .put("size", if (f.isDirectory) sizeOf(f) else f.length())
                                .put("children", if (f.isDirectory) (f.list()?.size ?: 0) else 0)
                                .put("modified", f.lastModified()),
                        )
                    }
                JSONObject().put("path", dir.absolutePath).put("entries", entries)
            }.fold({ responder.success(it) }, { responder.error(it.message ?: "Could not list folder") })
        }
        connection.receive("read") { params, responder ->
            runCatching {
                val file = resolve(params)
                val max = params.optInt("maxBytes", MAX_READ)
                val size = file.length()
                val bytes = file.inputStream().use { input ->
                    val buffer = ByteArray(minOf(size, max.toLong()).toInt())
                    var read = 0
                    while (read < buffer.size) {
                        val n = input.read(buffer, read, buffer.size - read)
                        if (n < 0) break
                        read += n
                    }
                    buffer.copyOf(read)
                }
                val result = JSONObject()
                    .put("path", file.absolutePath)
                    .put("size", size)
                    .put("truncated", size > bytes.size)
                    .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP))
                if (file.name.endsWith(".preferences_pb")) {
                    runCatching { result.put("datastore", PreferencesProto.decode(file.readBytes())) }
                }
                result
            }.fold({ responder.success(it) }, { responder.error(it.message ?: "Could not read file") })
        }
        connection.receive("deleteFile") { params, responder ->
            runCatching {
                val file = resolve(params)
                require(roots().none { it.second.canonicalPath == file.canonicalPath }) { "Top-level folders can't be deleted" }
                check(file.deleteRecursively()) { "Could not delete ${file.name}" }
            }.fold({ responder.success(null) }, { responder.error(it.message ?: "Could not delete") })
        }
        connection.receive("write") { params, responder ->
            runCatching {
                val dir = resolve(params)
                require(dir.isDirectory) { "Upload target must be a folder" }
                val name = File(params.getString("name")).name
                val target = File(dir, name)
                target.writeBytes(Base64.decode(params.getString("data"), Base64.DEFAULT))
                target.absolutePath
            }.fold({ responder.success(JSONObject().put("path", it)) }, { responder.error(it.message ?: "Could not upload") })
        }
    }

    override fun onDisconnect() = Unit

    private fun sizeOf(dir: File): Long = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private companion object {
        const val MAX_READ = 2 * 1024 * 1024
    }
}

/**
 * Minimal reader for Preferences DataStore files (protobuf `PreferenceMap`), so apps don't need the
 * DataStore library on the Slicker side. Value fields: 1 bool, 2 float, 3 int, 4 long, 5 string,
 * 6 string set, 7 double, 8 bytes.
 */
internal object PreferencesProto {
    fun decode(bytes: ByteArray): JSONArray {
        val out = JSONArray()
        val r = Reader(bytes)
        while (r.hasMore()) {
            val tag = r.varint().toInt()
            if (tag ushr 3 == 1 && tag and 7 == 2) {
                val entry = Reader(r.bytes())
                var key = ""
                var value: Pair<String, Any?> = "unknown" to null
                while (entry.hasMore()) {
                    val t = entry.varint().toInt()
                    when (t ushr 3) {
                        1 -> key = String(entry.bytes())
                        2 -> value = value(Reader(entry.bytes()))
                        else -> entry.skip(t and 7)
                    }
                }
                out.put(JSONObject().put("key", key).put("type", value.first).put("value", value.second ?: JSONObject.NULL))
            } else {
                r.skip(tag and 7)
            }
        }
        return out
    }

    private fun value(r: Reader): Pair<String, Any?> {
        var result: Pair<String, Any?> = "unknown" to null
        while (r.hasMore()) {
            val tag = r.varint().toInt()
            result = when (tag ushr 3) {
                1 -> "boolean" to (r.varint() != 0L)
                2 -> "float" to java.lang.Float.intBitsToFloat(r.fixed32())
                3 -> "int" to r.varint().toInt()
                4 -> "long" to r.varint()
                5 -> "string" to String(r.bytes())
                6 -> {
                    val set = JSONArray()
                    val s = Reader(r.bytes())
                    while (s.hasMore()) {
                        val t = s.varint().toInt()
                        if (t ushr 3 == 1) set.put(String(s.bytes())) else s.skip(t and 7)
                    }
                    "string set" to set
                }
                7 -> "double" to java.lang.Double.longBitsToDouble(r.fixed64())
                8 -> "bytes" to Base64.encodeToString(r.bytes(), Base64.NO_WRAP)
                else -> { r.skip(tag and 7); result }
            }
        }
        return result
    }

    private class Reader(private val b: ByteArray) {
        private var i = 0
        fun hasMore() = i < b.size
        fun varint(): Long {
            var shift = 0
            var result = 0L
            while (true) {
                val byte = b[i++].toInt()
                result = result or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return result
                shift += 7
            }
        }
        fun fixed32(): Int {
            var v = 0
            for (k in 0 until 4) v = v or ((b[i++].toInt() and 0xff) shl (8 * k))
            return v
        }
        fun fixed64(): Long {
            var v = 0L
            for (k in 0 until 8) v = v or ((b[i++].toLong() and 0xff) shl (8 * k))
            return v
        }
        fun bytes(): ByteArray {
            val len = varint().toInt()
            return b.copyOfRange(i, i + len).also { i += len }
        }
        fun skip(wireType: Int) {
            when (wireType) {
                0 -> varint()
                1 -> i += 8
                2 -> i += varint().toInt()
                5 -> i += 4
                else -> i = b.size
            }
        }
    }
}
