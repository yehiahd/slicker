package dev.slicker.plugins.layout

import org.json.JSONArray
import org.json.JSONObject

/**
 * Attribute names and types for the desktop "Layout Inspector". Every attribute is described once by a
 * metadata entry (id, section, name, editable); nodes then refer to it by id.
 */
internal class MetadataRegistry {
    private val ids = HashMap<String, Int>()
    private val names = HashMap<Int, String>()
    private val all = JSONObject()

    @Synchronized
    fun id(
        namespace: String,
        name: String,
        type: String,
        mutable: Boolean = false,
        possibleValues: List<String>? = null,
        min: Double? = null,
        max: Double? = null,
    ): Int {
        val key = "$namespace/$name"
        ids[key]?.let { return it }
        val id = ids.size + 1
        ids[key] = id
        names[id] = name
        val meta = JSONObject()
            .put("id", id)
            .put("type", type)
            .put("namespace", namespace)
            .put("name", name)
            .put("mutable", mutable)
        possibleValues?.let { values ->
            meta.put("possibleValues", JSONArray(values.map { enumOf(it) }))
        }
        min?.let { meta.put("minValue", it) }
        max?.let { meta.put("maxValue", it) }
        all.put(id.toString(), meta)
        return id
    }

    @Synchronized
    fun name(id: Int): String? = names[id]

    /** Everything registered so far, so a desktop window opened later can still show it. */
    @Synchronized
    fun all(): JSONObject = JSONObject(all.toString())

    @Synchronized
    fun reset() {
        all.keys().asSequence().toList().forEach { all.remove(it) }
        ids.clear()
        names.clear()
    }
}

internal fun textOf(value: String) = JSONObject().put("type", "text").put("value", value)
internal fun numberOf(value: Number) = JSONObject().put("type", "number").put("value", value)
internal fun boolOf(value: Boolean) = JSONObject().put("type", "boolean").put("value", value)
internal fun enumOf(value: String) = JSONObject().put("type", "enum").put("value", value)

internal fun colorOf(argb: Int) = JSONObject().put("type", "color").put(
    "value",
    JSONObject()
        .put("r", (argb shr 16) and 0xff)
        .put("g", (argb shr 8) and 0xff)
        .put("b", argb and 0xff)
        .put("a", ((argb ushr 24) and 0xff) / 255.0),
)

internal fun sizeOf(width: Number, height: Number) = JSONObject().put("type", "size")
    .put("value", JSONObject().put("width", width).put("height", height))

internal fun spaceOf(left: Number, top: Number, right: Number, bottom: Number) = JSONObject()
    .put("type", "space")
    .put("value", JSONObject().put("left", left).put("top", top).put("right", right).put("bottom", bottom))

internal fun coordinateOf(x: Number, y: Number) = JSONObject().put("type", "coordinate")
    .put("value", JSONObject().put("x", x).put("y", y))

internal fun boundsJson(x: Int, y: Int, width: Int, height: Int) = JSONObject()
    .put("x", x).put("y", y).put("width", width).put("height", height)

/** Builds a node's `attributes`: sections (e.g. "View", "TextView"), each holding fields. */
internal class AttributesBuilder(private val registry: MetadataRegistry) {
    val json = JSONObject()

    fun section(name: String, fill: SectionBuilder.() -> Unit) {
        val section = SectionBuilder(registry, name).apply(fill)
        if (section.fields.length() == 0) return
        val id = registry.id(name, name, "object")
        json.put(id.toString(), JSONObject().put("type", "object").put("fields", section.fields))
    }
}

internal class SectionBuilder(private val registry: MetadataRegistry, private val section: String) {
    val fields = JSONObject()

    fun put(
        name: String,
        value: JSONObject?,
        mutable: Boolean = false,
        possibleValues: List<String>? = null,
        min: Double? = null,
        max: Double? = null,
    ) {
        if (value == null) return
        val id = registry.id(section, name, value.getString("type"), mutable, possibleValues, min, max)
        fields.put(id.toString(), value)
    }

    fun text(name: String, value: CharSequence?, mutable: Boolean = false) {
        if (value != null) put(name, textOf(value.toString()), mutable)
    }
}
