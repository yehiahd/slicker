package dev.slicker.plugins.layout

import android.view.View
import androidx.compose.runtime.tooling.CompositionData
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutInfo
import androidx.compose.ui.layout.ModifierInfo
import androidx.compose.ui.platform.InspectableValue
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.platform.isDebugInspectorInfoEnabled
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.tooling.data.CallGroup
import androidx.compose.ui.tooling.data.Group
import androidx.compose.ui.tooling.data.NodeGroup
import androidx.compose.ui.tooling.data.UiToolingDataApi
import androidx.compose.ui.tooling.data.asTree
import androidx.compose.ui.unit.IntRect
import org.json.JSONObject

/**
 * Turns Jetpack Compose content into [Node]s. Compose is optional for apps, so this class is only
 * created when Compose is on the classpath (see [create]).
 *
 * Two sources, best first:
 * 1. The composition's slot table (what Android Studio's Layout Inspector uses): composable names,
 *    source lines, parameters and modifiers. Needs `isDebugInspectorInfoEnabled`, set by [create]
 *    before the app's first setContent, and `androidx.compose.ui:ui-tooling-data` at runtime.
 * 2. The semantics tree (public test API): text, roles, test tags, actions. Always available.
 */
internal class ComposeScanner private constructor(
    private val registry: MetadataRegistry,
    private val hasTooling: Boolean,
) {
    private val slotTableId: Int? = runCatching {
        Class.forName("androidx.compose.ui.R\$id").getField("inspection_slot_table_set").getInt(null)
    }.getOrNull()

    /** Semantics of the nodes sent in the last scan, so desktop edits can act on them. */
    private val editable = HashMap<String, SemanticsNode>()
    /** Semantics by id for the owner being scanned, to link slot-table nodes to them. */
    private var semanticsById: Map<Int, SemanticsNode> = emptyMap()

    fun isComposeOwner(view: View) = view is ViewRootForTest

    fun clear() = editable.clear()

    @OptIn(InternalComposeUiApi::class)
    fun scan(owner: View, ownerNode: Node, out: MutableList<Node>) {
        semanticsById = runCatching {
            val all = HashMap<Int, SemanticsNode>()
            fun add(n: SemanticsNode) {
                all[n.id] = n
                n.children.forEach(::add)
            }
            add((owner as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode)
            all
        }.getOrDefault(emptyMap())
        val location = IntArray(2).also { owner.getLocationInWindow(it) }
        val origin = Origin(ownerNode.id, location[0], location[1])
        val scanned = hasTooling && runCatching { scanSlotTable(owner, origin, ownerNode, out) }.getOrDefault(false)
        if (!scanned) scanSemantics(owner as ViewRootForTest, origin, ownerNode, out)
    }

    /** Parent id and its window position, to make child bounds relative. */
    private class Origin(val id: Any, val x: Int, val y: Int)

    // ---- Slot table ----------------------------------------------------------------------------

    @OptIn(UiToolingDataApi::class)
    private fun scanSlotTable(owner: View, origin: Origin, ownerNode: Node, out: MutableList<Node>): Boolean {
        val id = slotTableId ?: return false
        @Suppress("UNCHECKED_CAST")
        val tables = (owner.getTag(id) ?: (owner.parent as? View)?.getTag(id)) as? Set<CompositionData>
        if (tables.isNullOrEmpty()) return false
        tables.toList().forEachIndexed { index, data ->
            walk(data.asTree(), "${ownerNode.id}:$index", origin, ownerNode, null, out)
        }
        return ownerNode.children.isNotEmpty()
    }

    @OptIn(UiToolingDataApi::class)
    private fun walk(group: Group, path: String, origin: Origin, parent: Node, parentName: String?, out: MutableList<Node>) {
        val name = group.name
        val box = group.box
        val keep = group is CallGroup && name != null && name.firstOrNull()?.isUpperCase() == true &&
            name !in SKIPPED && box.width > 0 && box.height > 0 && name != parentName
        if (!keep) {
            group.children.forEachIndexed { i, child -> walk(child, "$path/$i", origin, parent, parentName, out) }
            return
        }
        val nodeId = "$path/$name"
        val node = Node(
            id = nodeId,
            name = name!!,
            qualifiedName = group.location?.sourceFile?.let { "$it:$name" } ?: name,
            bounds = boundsJson(box.left - origin.x, box.top - origin.y, box.width, box.height),
            attributes = slotAttributes(group as CallGroup, box, nodeId),
            tags = listOf("Compose", "Declarative"),
        )
        node.parent = parent.id
        node.lineNumber = group.location?.lineNumber?.takeIf { it >= 0 }?.plus(1)
        val inline = JSONObject()
        group.parameters.firstOrNull { it.name == "text" && !it.fromDefault }?.value
            ?.let { inline.put("text", describe(it).take(40)) }
        group.location?.let { loc -> loc.sourceFile?.let { inline.put("source", "$it:${loc.lineNumber + 1}") } }
        if (inline.length() > 0) node.inline = inline
        parent.children.add(nodeId)
        out.add(node)
        val childOrigin = Origin(nodeId, box.left, box.top)
        group.children.forEachIndexed { i, child -> walk(child, "$nodeId/$i", childOrigin, node, name, out) }
    }

    @OptIn(UiToolingDataApi::class)
    private fun slotAttributes(group: CallGroup, box: IntRect, nodeId: String): JSONObject {
        val b = AttributesBuilder(registry)
        b.section("Composable") {
            text("Name", group.name)
            group.location?.let { loc -> text("Source", "${loc.sourceFile ?: "?"}:${loc.lineNumber + 1}") }
            put("Size", sizeOf(box.width, box.height))
            put("Position in window", coordinateOf(box.left, box.top))
        }
        b.section("Parameters") {
            // Only what the code passed; unset values ("Unspecified", null) are noise.
            group.parameters
                .filter { !it.fromDefault && !it.name.startsWith("$") && it.value !is Function<*> }
                .forEach { param ->
                    val value = param.value
                    if (param.inlineClass == COLOR_CLASS && value is Long) {
                        if (Color(value.toULong()) != Color.Unspecified) {
                            put(param.name, colorOf(Color(value.toULong()).toArgb()))
                        }
                        return@forEach
                    }
                    val shown = param.inlineClass?.let { valueClassString(it, value) } ?: describe(value)
                    if (shown != "null" && shown != "Unspecified" && !shown.endsWith(".Unspecified")) {
                        text(param.name, shown)
                    }
                }
        }
        val layoutNode = firstLayoutNode(group)
        modifiers(b, layoutNode?.modifierInfo ?: group.modifierInfo)
        (layoutNode?.node as? LayoutInfo)?.let { info ->
            semanticsById[runCatching { info.semanticsId }.getOrDefault(-1)]?.let { actions(b, nodeId, it) }
        }
        return b.json
    }

    /**
     * Editable values backed by semantics actions: typing into a text field, toggling a switch or
     * checkbox, and tapping anything clickable.
     */
    private fun actions(b: AttributesBuilder, nodeId: String, semantics: SemanticsNode) {
        val config = semantics.config
        val setText = config.getOrNull(SemanticsActions.SetText) != null
        val click = config.getOrNull(SemanticsActions.OnClick) != null
        val toggle = config.getOrNull(SemanticsProperties.ToggleableState)
        if (!setText && !click) return
        editable[nodeId] = semantics
        b.section("Actions") {
            if (setText) {
                put("Text field", textOf(config.getOrNull(SemanticsProperties.EditableText)?.text ?: ""), mutable = true)
            }
            if (toggle != null && click) put("Checked", boolOf(toggle == ToggleableState.On), mutable = true)
            if (click) put("Tap (set to true)", boolOf(false), mutable = true)
        }
    }

    /** Applies a desktop edit to a Compose node. Main thread. */
    fun edit(nodeId: Any, attribute: String, value: Any?): Boolean {
        val semantics = editable[nodeId.toString()] ?: return false
        val config = semantics.config
        return when (attribute) {
            "Text field" -> config.getOrNull(SemanticsActions.SetText)?.action?.invoke(AnnotatedString(value.toString())) ?: false
            "Checked" -> {
                val on = config.getOrNull(SemanticsProperties.ToggleableState) == ToggleableState.On
                if (on == (value as? Boolean)) true
                else config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false
            }
            "Tap (set to true)" -> value != true || (config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() ?: false)
            else -> false
        }
    }

    /** Modifiers live on the layout node a composable emits, not on the call itself. */
    @OptIn(UiToolingDataApi::class)
    private fun firstLayoutNode(group: Group): NodeGroup? {
        val queue = ArrayDeque(group.children)
        while (queue.isNotEmpty()) {
            val child = queue.removeFirst()
            if (child is NodeGroup) return child
            queue.addAll(child.children)
        }
        return null
    }

    // ---- Semantics -----------------------------------------------------------------------------

    @OptIn(InternalComposeUiApi::class)
    private fun scanSemantics(root: ViewRootForTest, origin: Origin, ownerNode: Node, out: MutableList<Node>) {
        val semantics = root.semanticsOwner.unmergedRootSemanticsNode
        semantics.children.forEach { walkSemantics(it, origin, ownerNode, out) }
    }

    private fun walkSemantics(semantics: SemanticsNode, origin: Origin, parent: Node, out: MutableList<Node>) {
        val r = semantics.boundsInWindow
        val x = r.left.toInt()
        val y = r.top.toInt()
        val nodeId = "${parent.id}/s${semantics.id}"
        val config = semantics.config
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ")
        val role = config.getOrNull(SemanticsProperties.Role)?.toString()
        val tag = config.getOrNull(SemanticsProperties.TestTag)
        val name = role ?: if (text != null) "Text" else tag
            ?: if (config.getOrNull(SemanticsActions.OnClick) != null) "Clickable" else "Node"
        val b = AttributesBuilder(registry)
        b.section("Semantics") {
            text("Text", text)
            text("Content description", config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" "))
            text("Role", role)
            text("Test tag", tag)
            text("Editable text", config.getOrNull(SemanticsProperties.EditableText)?.text)
            put("Clickable", boolOf(config.getOrNull(SemanticsActions.OnClick) != null))
            put("Enabled", boolOf(config.getOrNull(SemanticsProperties.Disabled) == null))
            config.getOrNull(SemanticsProperties.Selected)?.let { put("Selected", boolOf(it)) }
            config.getOrNull(SemanticsProperties.ToggleableState)?.let { text("Toggle state", it.name) }
            put("Size", sizeOf(r.width.toInt(), r.height.toInt()))
            put("Position in window", coordinateOf(x, y))
        }
        modifiers(b, runCatching { semantics.layoutInfo.getModifierInfo() }.getOrDefault(emptyList()))
        actions(b, nodeId, semantics)
        val node = Node(
            id = nodeId,
            name = name,
            qualifiedName = name,
            bounds = boundsJson(x - origin.x, y - origin.y, r.width.toInt(), r.height.toInt()),
            attributes = b.json,
            tags = listOf("Compose", "Declarative"),
        )
        node.parent = parent.id
        text?.let { node.inline = JSONObject().put("text", it.take(40)) }
        parent.children.add(nodeId)
        out.add(node)
        val childOrigin = Origin(nodeId, x, y)
        semantics.children.forEach { walkSemantics(it, childOrigin, node, out) }
    }

    // ---- Shared --------------------------------------------------------------------------------

    private fun modifiers(b: AttributesBuilder, infos: List<ModifierInfo>) {
        b.section("Modifiers") {
            infos.forEachIndexed { i, info ->
                val modifier = info.modifier
                val inspectable = modifier as? InspectableValue
                val label = inspectable?.nameFallback ?: modifier.javaClass.simpleName.removeSuffix("Element")
                val args = inspectable?.inspectableElements
                    ?.joinToString(", ") { "${it.name}=${describe(it.value)}" }
                    ?: inspectable?.valueOverride?.let { describe(it) }
                text("${i + 1}. $label", args ?: "")
            }
        }
    }

    /** Kotlin value classes (TextUnit, Dp, ...) arrive unboxed; their static toString-impl decodes them. */
    private fun valueClassString(className: String, raw: Any?): String? {
        if (raw == null) return null
        return runCatching {
            val primitive = when (raw) {
                is Long -> Long::class.javaPrimitiveType
                is Int -> Int::class.javaPrimitiveType
                is Float -> Float::class.javaPrimitiveType
                else -> raw.javaClass
            }
            Class.forName(className).getMethod("toString-impl", primitive).invoke(null, raw) as String
        }.getOrNull()
    }

    private fun describe(value: Any?): String = when (value) {
        null -> "null"
        is CharSequence -> value.toString()
        is Function<*> -> "λ"
        else -> value.toString().let { if (it.length > 200) it.take(200) + "…" else it }
    }

    companion object {
        private const val COLOR_CLASS = "androidx.compose.ui.graphics.Color"

        /** Internal composables that only add noise to the tree; their children are kept. */
        private val SKIPPED = setOf(
            "Layout", "ReusableComposeNode", "ComposeNode", "SubcomposeLayout", "CompositionLocalProvider",
            "ProvideTextStyle", "ProvideContentColorTextStyle", "ProvideContentColor", "Providers",
            "ReusableContentHost", "LookaheadScope", "LayoutWithLinksAndInlineContent", "BasicText",
            "SideEffect", "DisposableEffect", "LaunchedEffect", "Content", "ProvideAndroidCompositionLocals",
            "ProvideCommonCompositionLocals", "Recompose", "CoreText",
        )

        /**
         * Returns a scanner when Compose UI is on the classpath. Also turns on inspector info so
         * compositions created from now on keep their slot tables for us.
         */
        fun create(registry: MetadataRegistry): ComposeScanner? {
            val hasCompose = runCatching { Class.forName("androidx.compose.ui.platform.ViewRootForTest") }.isSuccess
            if (!hasCompose) return null
            runCatching { isDebugInspectorInfoEnabled = true }
            val hasTooling = runCatching { Class.forName("androidx.compose.ui.tooling.data.SlotTreeKt") }.isSuccess
            return ComposeScanner(registry, hasTooling)
        }
    }
}
