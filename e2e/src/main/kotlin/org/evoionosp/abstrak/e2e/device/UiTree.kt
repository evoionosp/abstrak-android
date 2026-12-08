package org.evoionosp.abstrak.e2e.device

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

data class Bounds(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
) {
    val centerX: Int get() = (left + right) / 2
    val centerY: Int get() = (top + bottom) / 2
    val width: Int get() = right - left
    val height: Int get() = bottom - top

    companion object {
        private val pattern = Regex("""\[(-?\d+),(-?\d+)]\[(-?\d+),(-?\d+)]""")

        fun parse(value: String): Bounds {
            val (l, t, r, b) = pattern.find(value)?.destructured ?: return Bounds(0, 0, 0, 0)
            return Bounds(l.toInt(), t.toInt(), r.toInt(), b.toInt())
        }
    }
}

/** One node of a UiAutomator dump: Compose's semantics show up here as accessibility nodes. */
class UiNode(
    val text: String,
    val desc: String,
    val className: String,
    val clickable: Boolean,
    val enabled: Boolean,
    val focused: Boolean,
    val selected: Boolean,
    val checked: Boolean,
    val scrollable: Boolean,
    val password: Boolean,
    val bounds: Bounds,
    val parent: UiNode?,
) {
    val children = mutableListOf<UiNode>()

    /** The node a tap on this one should hit: itself when clickable, else its nearest clickable ancestor. */
    val clickTarget: UiNode
        get() = generateSequence(this) { it.parent }.firstOrNull { it.clickable } ?: this

    val isEditText: Boolean get() = className.endsWith("EditText")

    /** Text of this node and every node under it, the way TalkBack would merge it. */
    val allText: String
        get() = descendantsAndSelf().map { it.text.ifEmpty { it.desc } }.filter { it.isNotEmpty() }.joinToString(" ")

    fun descendantsAndSelf(): Sequence<UiNode> =
        sequenceOf(this) + children.asSequence().flatMap { it.descendantsAndSelf() }

    override fun toString(): String =
        "UiNode(text='$text', desc='$desc', class=${className.substringAfterLast('.')}, $bounds)"
}

class UiTree(
    val roots: List<UiNode>,
    val xml: String,
) {
    val nodes: List<UiNode> = roots.flatMap { it.descendantsAndSelf().toList() }

    fun find(predicate: (UiNode) -> Boolean): UiNode? = nodes.firstOrNull(predicate)

    fun findAll(predicate: (UiNode) -> Boolean): List<UiNode> = nodes.filter(predicate)

    fun text(value: String): UiNode? = find { it.text == value }

    fun textStartingWith(prefix: String): UiNode? = find { it.text.startsWith(prefix) }

    fun desc(value: String): UiNode? = find { it.desc == value }

    fun has(value: String): Boolean = nodes.any { it.text == value || it.desc == value }

    fun hasTextContaining(value: String): Boolean = nodes.any { it.text.contains(value) || it.desc.contains(value) }

    /** The first editable field whose hint (a text node inside it, or just before it) reads [label]. */
    fun field(label: String): UiNode? =
        nodes.firstOrNull { node -> node.isEditText && node.descendantsAndSelf().any { it.text == label } }
            ?: nodes.firstOrNull { node ->
                node.isEditText &&
                    nodes.any {
                        it.text == label && it.bounds.top >= node.bounds.top &&
                            it.bounds.bottom <= node.bounds.bottom
                    }
            }

    fun texts(): List<String> =
        nodes.mapNotNull {
            it.text.takeIf(String::isNotEmpty)
                ?: it.desc.takeIf(String::isNotEmpty)
        }

    companion object {
        fun parse(xml: String): UiTree {
            val body =
                xml.substring(
                    xml.indexOf("<?xml").coerceAtLeast(0),
                    xml.lastIndexOf("</hierarchy>") + "</hierarchy>".length,
                )
            val factory = DocumentBuilderFactory.newInstance()
            val document = factory.newDocumentBuilder().parse(InputSource(StringReader(body)))
            val hierarchy = document.documentElement
            val roots = childElements(hierarchy).map { build(it, null) }
            return UiTree(roots, body)
        }

        private fun childElements(element: Element): List<Element> =
            (0 until element.childNodes.length).mapNotNull { element.childNodes.item(it) as? Element }.filter {
                it.tagName ==
                    "node"
            }

        private fun build(
            element: Element,
            parent: UiNode?,
        ): UiNode {
            val node =
                UiNode(
                    text = element.getAttribute("text"),
                    desc = element.getAttribute("content-desc"),
                    className = element.getAttribute("class"),
                    clickable = element.getAttribute("clickable") == "true",
                    enabled = element.getAttribute("enabled") != "false",
                    focused = element.getAttribute("focused") == "true",
                    selected = element.getAttribute("selected") == "true",
                    checked = element.getAttribute("checked") == "true",
                    scrollable = element.getAttribute("scrollable") == "true",
                    password = element.getAttribute("password") == "true",
                    bounds = Bounds.parse(element.getAttribute("bounds")),
                    parent = parent,
                )
            childElements(element).forEach { node.children += build(it, node) }
            return node
        }
    }
}
