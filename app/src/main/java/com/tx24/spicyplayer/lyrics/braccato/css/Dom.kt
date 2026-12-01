package com.tx24.spicyplayer.lyrics.braccato.css

/** A node of the mini DOM the style engine cascades onto. */
sealed class Node {
    var parent: Element? = null
        internal set

    abstract fun textContent(): String

    /** Takes the node out of its parent. */
    fun remove() {
        parent?.removeChild(this)
    }
}

class TextNode(var text: String) : Node() {
    override fun textContent(): String = text
}

/**
 * An element: lowercased tag, attributes (names lowercased), children, and an inline style map
 * that acts like `el.style.setProperty` (author declarations above every selector; a value may end
 * in `!important`).
 */
class Element(tag: String) : Node() {
    val tag: String = tag.lowercase()

    private val childList = ArrayList<Node>()
    val children: List<Node> get() = childList

    private val attrs = LinkedHashMap<String, String>()
    val attributes: Map<String, String> get() = attrs

    private var classCache: LinkedHashSet<String>? = null

    val inlineStyle: MutableMap<String, String> = LinkedHashMap()

    var id: String?
        get() = attrs["id"]
        set(value) {
            if (value == null) removeAttr("id") else setAttr("id", value)
        }

    /** The class list, in order, without duplicates. */
    val classes: Set<String>
        get() {
            classCache?.let { return it }
            val set = LinkedHashSet<String>()
            attrs["class"]?.split(' ', '\t', '\n', '\r', '\u000c')?.forEach { if (it.isNotEmpty()) set.add(it) }
            classCache = set
            return set
        }

    fun attr(name: String): String? = attrs[name.lowercase()]

    fun hasAttr(name: String): Boolean = attrs.containsKey(name.lowercase())

    fun setAttr(name: String, value: String): Element {
        val key = name.lowercase()
        attrs[key] = value
        if (key == "class") classCache = null
        return this
    }

    fun removeAttr(name: String): Element {
        val key = name.lowercase()
        attrs.remove(key)
        if (key == "class") classCache = null
        return this
    }

    fun hasClass(name: String): Boolean = name in classes

    fun addClass(vararg names: String): Element {
        val set = LinkedHashSet(classes)
        for (n in names) n.split(' ').forEach { if (it.isNotEmpty()) set.add(it) }
        setAttr("class", set.joinToString(" "))
        return this
    }

    fun removeClass(vararg names: String): Element {
        val set = LinkedHashSet(classes)
        set.removeAll(names.toSet())
        setAttr("class", set.joinToString(" "))
        return this
    }

    fun toggleClass(name: String, on: Boolean): Element = if (on) addClass(name) else removeClass(name)

    /** Sets an inline declaration, like `style.setProperty`. */
    fun setStyle(property: String, value: String): Element {
        inlineStyle[property] = value
        return this
    }

    fun removeStyle(property: String): Element {
        inlineStyle.remove(property)
        return this
    }

    /** Appends [child] (moving it from any previous parent) and returns it. */
    fun <N : Node> append(child: N): N {
        child.parent?.removeChild(child)
        childList.add(child)
        child.parent = this
        return child
    }

    fun appendText(text: String): TextNode = append(TextNode(text))

    /** Creates a child element with the given classes and returns it. */
    fun child(tag: String, classNames: String = ""): Element {
        val el = Element(tag)
        if (classNames.isNotBlank()) el.setAttr("class", classNames.trim())
        return append(el)
    }

    fun insertBefore(child: Node, reference: Node?): Node {
        child.parent?.removeChild(child)
        val index = if (reference == null) -1 else childList.indexOf(reference)
        if (index < 0) childList.add(child) else childList.add(index, child)
        child.parent = this
        return child
    }

    fun removeChild(child: Node) {
        if (childList.remove(child)) child.parent = null
    }

    fun clearChildren() {
        for (c in childList) c.parent = null
        childList.clear()
    }

    val elementChildren: List<Element> get() = childList.filterIsInstance<Element>()

    val previousElementSibling: Element?
        get() {
            val siblings = parent?.childList ?: return null
            var k = siblings.indexOf(this) - 1
            while (k >= 0) {
                val n = siblings[k]
                if (n is Element) return n
                k--
            }
            return null
        }

    val nextElementSibling: Element?
        get() {
            val siblings = parent?.childList ?: return null
            var k = siblings.indexOf(this) + 1
            while (k < siblings.size) {
                val n = siblings[k]
                if (n is Element) return n
                k++
            }
            return null
        }

    /** 1-based position among the parent's element children (1 without a parent). */
    fun elementIndex(): Int = position(fromEnd = false, ofType = false)

    fun elementIndexFromEnd(): Int = position(fromEnd = true, ofType = false)

    /** 1-based position among the parent's element children with the same tag. */
    fun typeIndex(): Int = position(fromEnd = false, ofType = true)

    fun typeIndexFromEnd(): Int = position(fromEnd = true, ofType = true)

    internal fun position(fromEnd: Boolean, ofType: Boolean, filter: ((Element) -> Boolean)? = null): Int {
        val siblings = parent?.childList ?: return 1
        var n = 0
        val range = if (fromEnd) siblings.indices.reversed() else siblings.indices
        for (k in range) {
            val s = siblings[k] as? Element ?: continue
            if (ofType && s.tag != tag) continue
            if (filter != null && s !== this && !filter(s)) continue
            n++
            if (s === this) return n
        }
        return n
    }

    override fun textContent(): String {
        val sb = StringBuilder()
        appendText(this, sb)
        return sb.toString()
    }

    private fun appendText(node: Node, sb: StringBuilder) {
        when (node) {
            is TextNode -> sb.append(node.text)
            is Element -> node.childList.forEach { appendText(it, sb) }
        }
    }

    /** The topmost ancestor (this element when it has no parent). */
    val root: Element
        get() {
            var e = this
            while (true) e = e.parent ?: return e
        }

    /** Every descendant element in document order. */
    fun descendants(): Sequence<Element> = sequence {
        for (c in childList) if (c is Element) {
            yield(c)
            yieldAll(c.descendants())
        }
    }

    fun ancestors(): Sequence<Element> = generateSequence(parent) { it.parent }

    fun matches(selector: String): Boolean = Selectors.parse(selector)?.matches(this) ?: false

    fun querySelector(selector: String): Element? {
        val list = Selectors.parse(selector) ?: return null
        return descendants().firstOrNull { list.matches(it) }
    }

    fun querySelectorAll(selector: String): List<Element> {
        val list = Selectors.parse(selector) ?: return emptyList()
        return descendants().filter { list.matches(it) }.toList()
    }

    fun closest(selector: String): Element? {
        val list = Selectors.parse(selector) ?: return null
        return generateSequence(this) { it.parent }.firstOrNull { list.matches(it) }
    }

    override fun toString(): String {
        val sb = StringBuilder("<").append(tag)
        for ((k, v) in attrs) sb.append(' ').append(k).append("=\"").append(v).append('"')
        return sb.append('>').toString()
    }
}
