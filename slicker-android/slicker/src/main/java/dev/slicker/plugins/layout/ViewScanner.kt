package dev.slicker.plugins.layout

import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.lang.ref.WeakReference

/** One node sent to the desktop. [bounds] are relative to the parent node. */
internal class Node(
    val id: Any,
    val name: String,
    val qualifiedName: String,
    val bounds: JSONObject,
    val attributes: JSONObject,
    val tags: List<String>,
) {
    var parent: Any? = null
    val children = ArrayList<Any>()
    var activeChild: Any? = null
    var inline: JSONObject? = null
    var box: JSONObject? = null
    var lineNumber: Int? = null

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("parent", parent ?: JSONObject.NULL)
        .put("name", name)
        .put("qualifiedName", qualifiedName)
        .put("bounds", bounds)
        .put("attributes", attributes)
        .put("inlineAttributes", inline ?: JSONObject())
        .put("children", JSONArray(children))
        .put("tags", JSONArray(tags))
        .apply {
            activeChild?.let { put("activeChild", it) }
            box?.let { put("boxData", it) }
            lineNumber?.let { put("lineNumber", it) }
        }
}

/** Walks Android Views on the main thread and turns them into [Node]s. */
internal class ViewScanner(
    private val registry: MetadataRegistry,
    private val compose: ComposeScanner?,
) {
    /** Views from the last scan, so desktop edits can find them. */
    val views = HashMap<Any, WeakReference<View>>()

    fun scanWindow(root: View, parentId: Any, x: Int, y: Int, out: MutableList<Node>): Node =
        scan(root, parentId, x, y, out)

    private fun scan(view: View, parentId: Any, x: Int, y: Int, out: MutableList<Node>): Node {
        val id = idOf(view)
        views[id] = WeakReference(view)
        val node = Node(
            id = id,
            name = view.javaClass.simpleName.ifEmpty { view.javaClass.name.substringAfterLast('.') },
            qualifiedName = view.javaClass.name,
            bounds = boundsJson(x, y, view.width, view.height),
            attributes = attributes(view),
            tags = listOf("Android", "Native"),
        )
        node.parent = parentId
        val inline = JSONObject()
        resourceName(view)?.let { inline.put("id", it) }
        (view as? TextView)?.text?.takeIf { it.isNotEmpty() }?.let { inline.put("text", it.toString().take(40)) }
        if (inline.length() > 0) node.inline = inline
        node.box = boxData(view)
        out.add(node)

        if (compose != null && compose.isComposeOwner(view)) {
            compose.scan(view, node, out)
        } else if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i) ?: continue
                val childX = (child.left - view.scrollX + child.translationX).toInt()
                val childY = (child.top - view.scrollY + child.translationY).toInt()
                node.children.add(scan(child, id, childX, childY, out).id)
            }
        }
        return node
    }

    private fun attributes(view: View): JSONObject {
        val b = AttributesBuilder(registry)
        b.section("View") {
            text("Class", view.javaClass.name)
            text("Id", resourceName(view))
            put("Size", sizeOf(view.width, view.height))
            put("Position", coordinateOf(view.left, view.top))
            put("Padding", spaceOf(view.paddingLeft, view.paddingTop, view.paddingRight, view.paddingBottom), mutable = true)
            put("Visibility", enumOf(visibilityName(view.visibility)), mutable = true, possibleValues = VISIBILITIES)
            put("Alpha", numberOf(view.alpha), mutable = true, min = 0.0, max = 1.0)
            put("Enabled", boolOf(view.isEnabled), mutable = true)
            put("Clickable", boolOf(view.isClickable))
            put("Focusable", boolOf(view.isFocusable))
            put("Focused", boolOf(view.isFocused))
            put("Selected", boolOf(view.isSelected))
            put("Elevation", numberOf(view.elevation))
            if (view.translationX != 0f || view.translationY != 0f) {
                put("Translation", coordinateOf(view.translationX, view.translationY))
            }
            if (view.scaleX != 1f || view.scaleY != 1f) put("Scale", coordinateOf(view.scaleX, view.scaleY))
            if (view.rotation != 0f) put("Rotation", numberOf(view.rotation))
            text("Content description", view.contentDescription)
            (view.background as? ColorDrawable)?.let { put("Background", colorOf(it.color)) }
            view.background?.takeIf { it !is ColorDrawable }?.let { text("Background", it.javaClass.simpleName) }
            view.tag?.let { text("Tag", it.toString()) }
        }
        view.layoutParams?.let { lp ->
            b.section("Layout params") {
                text("Type", lp.javaClass.name.substringAfterLast('.'))
                text("Width", dimension(lp.width))
                text("Height", dimension(lp.height))
                if (lp is ViewGroup.MarginLayoutParams) {
                    put("Margin", spaceOf(lp.leftMargin, lp.topMargin, lp.rightMargin, lp.bottomMargin))
                }
                weightOf(lp)?.let { put("Weight", numberOf(it)) }
            }
        }
        if (view is TextView) {
            b.section("TextView") {
                text("Text", view.text, mutable = true)
                text("Hint", view.hint)
                put("Text size (px)", numberOf(view.textSize), mutable = true)
                put("Text color", colorOf(view.currentTextColor))
                put("Max lines", numberOf(view.maxLines))
                text("Typeface", view.typeface?.let { "style ${it.style}" })
                text("Gravity", "0x" + Integer.toHexString(view.gravity))
            }
        }
        if (view is ImageView) {
            b.section("ImageView") {
                text("Scale type", view.scaleType?.name)
                text("Drawable", view.drawable?.javaClass?.simpleName)
                view.drawable?.let { put("Intrinsic size", sizeOf(it.intrinsicWidth, it.intrinsicHeight)) }
            }
        }
        return b.json
    }

    /** Box model overlay: [left, right, top, bottom] for margin, border and padding. */
    private fun boxData(view: View): JSONObject {
        val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
        return JSONObject()
            .put("margin", JSONArray(listOf(lp?.leftMargin ?: 0, lp?.rightMargin ?: 0, lp?.topMargin ?: 0, lp?.bottomMargin ?: 0)))
            .put("border", JSONArray(listOf(0, 0, 0, 0)))
            .put("padding", JSONArray(listOf(view.paddingLeft, view.paddingRight, view.paddingTop, view.paddingBottom)))
    }

    /** Applies an edit from the desktop sidebar. Runs on the main thread. */
    fun edit(nodeId: Any, attribute: String, value: Any?, hint: String?): Boolean {
        val view = views[nodeId]?.get() ?: return compose?.edit(nodeId, attribute, value) ?: false
        when (attribute) {
            "Visibility" -> view.visibility = when (value.toString()) {
                "INVISIBLE" -> View.INVISIBLE
                "GONE" -> View.GONE
                else -> View.VISIBLE
            }
            "Alpha" -> view.alpha = (value as Number).toFloat()
            "Enabled" -> view.isEnabled = value as Boolean
            "Text" -> (view as? TextView)?.text = value.toString()
            "Text size (px)" -> (view as? TextView)?.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, (value as Number).toFloat())
            "Padding" -> {
                val n = (value as Number).toInt()
                view.setPadding(
                    if (hint == "LEFT") n else view.paddingLeft,
                    if (hint == "TOP") n else view.paddingTop,
                    if (hint == "RIGHT") n else view.paddingRight,
                    if (hint == "BOTTOM") n else view.paddingBottom,
                )
            }
            else -> return false
        }
        view.requestLayout()
        view.invalidate()
        return true
    }

    private fun weightOf(lp: ViewGroup.LayoutParams): Float? =
        (lp as? android.widget.LinearLayout.LayoutParams)?.weight?.takeIf { it != 0f }

    companion object {
        val VISIBILITIES = listOf("VISIBLE", "INVISIBLE", "GONE")

        fun idOf(view: View): Int = System.identityHashCode(view)

        fun visibilityName(v: Int) = when (v) {
            View.VISIBLE -> "VISIBLE"
            View.INVISIBLE -> "INVISIBLE"
            else -> "GONE"
        }

        fun dimension(value: Int) = when (value) {
            ViewGroup.LayoutParams.MATCH_PARENT -> "match_parent"
            ViewGroup.LayoutParams.WRAP_CONTENT -> "wrap_content"
            else -> "${value}px"
        }

        fun resourceName(view: View): String? {
            if (view.id == View.NO_ID || view.id <= 0) return null
            return try {
                "@id/" + view.resources.getResourceEntryName(view.id)
            } catch (_: Resources.NotFoundException) {
                null
            }
        }
    }
}
