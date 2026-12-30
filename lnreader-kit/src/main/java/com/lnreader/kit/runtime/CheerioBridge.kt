package com.lnreader.kit.runtime

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.util.concurrent.atomic.AtomicInteger

/**
 * Handle-based Jsoup DOM bridge for QuickJS.
 *
 * Each parsed document and element is assigned an integer ID so JS code
 * interacts with Jsoup without passing JVM objects across the JNI boundary.
 */
class CheerioBridge(
    private val json: Json = Json,
) {
    private val nextId = AtomicInteger(1)
    private val nodes = HashMap<Int, Element>()

    private fun register(el: Element): Int {
        val id = nextId.getAndIncrement()
        nodes[id] = el
        return id
    }

    private fun registerAll(elements: Iterable<Element>): String {
        val ids = elements.map { register(it) }
        return json.encodeToString(ids)
    }

    private fun resolveIds(idsJson: String): List<Element> {
        if (idsJson.isBlank()) return emptyList()
        val arr = json.parseToJsonElement(idsJson).jsonArray
        return arr.mapNotNull { el ->
            val id = el.jsonPrimitive.intOrNull ?: return@mapNotNull null
            nodes[id]
        }
    }

    fun parseDocument(html: String): Int {
        val doc = Jsoup.parse(html)
        return register(doc)
    }

    fun parseFragment(html: String): String {
        val children = Jsoup.parseBodyFragment(html).body().children()
        return registerAll(children)
    }

    fun select(docId: Int, selector: String): String {
        if (selector.isBlank()) return "[]"
        val doc = nodes[docId] ?: return "[]"
        return registerAll(doc.select(selector))
    }

    fun find(idsJson: String, selector: String): String {
        if (selector.isBlank()) return "[]"
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            result.addAll(el.select(selector))
        }
        return registerAll(result)
    }

    fun text(idsJson: String): String =
        resolveIds(idsJson).joinToString("") { it.text() }

    fun docText(docId: Int): String =
        (nodes[docId] as? Document)?.text() ?: nodes[docId]?.text() ?: ""

    fun html(idsJson: String): String? =
        resolveIds(idsJson).firstOrNull()?.html()

    fun outerHtml(idsJson: String): String =
        resolveIds(idsJson).joinToString("") { it.outerHtml() }

    fun docOuterHtml(docId: Int): String =
        nodes[docId]?.outerHtml() ?: ""

    fun attr(idsJson: String, name: String): String? {
        val first = resolveIds(idsJson).firstOrNull() ?: return null
        return if (first.hasAttr(name)) first.attr(name) else null
    }

    fun setAttr(idsJson: String, name: String, value: String) {
        for (el in resolveIds(idsJson)) {
            el.attr(name, value)
        }
    }

    fun removeAttr(idsJson: String, name: String) {
        for (el in resolveIds(idsJson)) {
            el.removeAttr(name)
        }
    }

    fun hasClass(idsJson: String, className: String): Boolean =
        resolveIds(idsJson).any { it.hasClass(className) }

    fun addClass(idsJson: String, className: String) {
        for (el in resolveIds(idsJson)) {
            el.addClass(className)
        }
    }

    fun removeClass(idsJson: String, className: String) {
        for (el in resolveIds(idsJson)) {
            el.removeClass(className)
        }
    }

    fun parent(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            val p = el.parent() ?: continue
            if (p.tagName() == "#root") continue
            if (selector.isNullOrBlank() || p.`is`(selector)) {
                result.add(p)
            }
        }
        return registerAll(result)
    }

    fun parents(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            for (p in el.parents()) {
                if (p.tagName() == "#root") continue
                if (selector.isNullOrBlank() || p.`is`(selector)) {
                    result.add(p)
                }
            }
        }
        return registerAll(result)
    }

    fun closest(idsJson: String, selector: String): String {
        if (selector.isBlank()) return "[]"
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            val match = el.closest(selector)
            if (match != null) result.add(match)
        }
        return registerAll(result)
    }

    fun children(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            for (child in el.children()) {
                if (selector.isNullOrBlank() || child.`is`(selector)) {
                    result.add(child)
                }
            }
        }
        return registerAll(result)
    }

    fun next(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            val sib = el.nextElementSibling() ?: continue
            if (selector.isNullOrBlank() || sib.`is`(selector)) {
                result.add(sib)
            }
        }
        return registerAll(result)
    }

    fun prev(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            val sib = el.previousElementSibling() ?: continue
            if (selector.isNullOrBlank() || sib.`is`(selector)) {
                result.add(sib)
            }
        }
        return registerAll(result)
    }

    fun siblings(idsJson: String, selector: String?): String {
        val result = LinkedHashSet<Element>()
        for (el in resolveIds(idsJson)) {
            for (sib in el.siblingElements()) {
                if (selector.isNullOrBlank() || sib.`is`(selector)) {
                    result.add(sib)
                }
            }
        }
        return registerAll(result)
    }

    fun filter(idsJson: String, selector: String): String {
        if (selector.isBlank()) return "[]"
        return registerAll(resolveIds(idsJson).filter { it.`is`(selector) })
    }

    fun not(idsJson: String, selector: String): String {
        if (selector.isBlank()) return idsJson
        return registerAll(resolveIds(idsJson).filter { !it.`is`(selector) })
    }

    fun isMatch(idsJson: String, selector: String): Boolean {
        if (selector.isBlank()) return false
        return resolveIds(idsJson).any { it.`is`(selector) }
    }

    fun remove(idsJson: String, selector: String?) {
        val els = resolveIds(idsJson)
        if (selector.isNullOrBlank()) {
            for (el in els) el.remove()
        } else {
            for (el in els) el.select(selector).remove()
        }
    }

    fun empty(idsJson: String) {
        for (el in resolveIds(idsJson)) el.empty()
    }

    fun append(idsJson: String, html: String) {
        for (el in resolveIds(idsJson)) el.append(html)
    }

    fun prepend(idsJson: String, html: String) {
        for (el in resolveIds(idsJson)) el.prepend(html)
    }

    fun after(idsJson: String, html: String) {
        for (el in resolveIds(idsJson)) el.after(html)
    }

    fun before(idsJson: String, html: String) {
        for (el in resolveIds(idsJson)) el.before(html)
    }

    fun replaceWith(idsJson: String, html: String) {
        for (el in resolveIds(idsJson)) {
            val fragment = Jsoup.parseBodyFragment(html).body().childNodes()
            if (fragment.isNotEmpty()) {
                el.replaceWith(fragment[0])
            } else {
                el.remove()
            }
        }
    }

    fun clone(idsJson: String): String =
        registerAll(resolveIds(idsJson).map { it.clone() })

    fun attrsJson(elId: Int): String {
        val el = nodes[elId] ?: return "{}"
        val obj = buildJsonObject {
            for (attr in el.attributes()) {
                put(attr.key, JsonPrimitive(attr.value))
            }
        }
        return json.encodeToString(JsonObject.serializer(), obj)
    }

    fun tagName(elId: Int): String = nodes[elId]?.tagName() ?: ""

    /**
     * Walks a parsed document in document order and returns JSON events for `htmlparser2`.
     */
    fun walkHtml(html: String): String {
        val doc = Jsoup.parseBodyFragment(html)
        val events = buildJsonArray {
            fun visit(node: Node) {
                when (node) {
                    is TextNode -> {
                        val text = node.wholeText
                        if (text.isNotEmpty()) {
                            add(
                                buildJsonArray {
                                    add(JsonPrimitive("text"))
                                    add(JsonNull)
                                    add(JsonPrimitive(text))
                                }
                            )
                        }
                    }
                    is Element -> {
                        val isBody = node.tagName() == "body" && node.parent()?.tagName() == "html"
                        if (!isBody) {
                            add(
                                buildJsonArray {
                                    add(JsonPrimitive("open"))
                                    add(JsonPrimitive(node.tagName()))
                                    add(
                                        buildJsonObject {
                                            for (attr in node.attributes()) {
                                                put(attr.key, JsonPrimitive(attr.value))
                                            }
                                        }
                                    )
                                }
                            )
                        }
                        for (child in node.childNodes()) {
                            visit(child)
                        }
                        if (!isBody) {
                            add(
                                buildJsonArray {
                                    add(JsonPrimitive("close"))
                                    add(JsonPrimitive(node.tagName()))
                                    add(JsonNull)
                                }
                            )
                        }
                    }
                }
            }
            visit(doc.body())
        }
        return json.encodeToString(JsonArray.serializer(), events)
    }

    fun clear() {
        nodes.clear()
    }
}
