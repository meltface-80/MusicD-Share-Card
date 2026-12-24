package com.musicd.sharecard.sonos

import com.musicd.sharecard.Log
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/**
 * The XML reading shared by everything that talks to a player.
 *
 * Every document here came over the network, so the parser is locked down
 * against external entities before it sees a byte. `disallow-doctype-decl` alone
 * would do it; the other features are for parsers that ignore that one.
 */
internal object Xml {

    private const val TAG = "Xml"

    /**
     * Built once, and never allowed to throw. This runs in a static initialiser,
     * so an exception would stop the class loading for the life of the process.
     * Android refuses some of these settings, so every one goes through [quietly].
     */
    private val factory: DocumentBuilderFactory? = buildFactory()

    private fun buildFactory(): DocumentBuilderFactory? = try {
        DocumentBuilderFactory.newInstance().apply {
            // The one that matters: no reply has a legitimate DOCTYPE, and this
            // closes XXE and billion-laughs together.
            quietly("disallow-doctype-decl", loud = true) {
                setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            }
            quietly("external-general-entities") {
                setFeature("http://xml.org/sax/features/external-general-entities", false)
            }
            quietly("external-parameter-entities") {
                setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            }
            quietly("load-external-dtd") {
                setFeature(
                    "http://apache.org/xml/features/nonvalidating/load-external-dtd", false
                )
            }
            // Android's factory throws UnsupportedOperationException here.
            quietly("XInclude") { isXIncludeAware = false }
            quietly("expand-entity-references") { isExpandEntityReferences = false }

            // This must stay false. A namespace-aware parser rejects the whole
            // document over one undeclared prefix, which real Sonos replies
            // contain. Nothing reads a namespace: see [localName].
            quietly("namespace-aware") { isNamespaceAware = false }
        }
    } catch (e: Throwable) {
        // Throwable: a class missing on the platform is an Error, and an app
        // without a parser must still be able to say so.
        Log.e(TAG, "could not build an XML parser factory", e)
        null
    }

    /** Applies one optional setting. [loud] marks a refusal worth a warning. */
    private inline fun quietly(what: String, loud: Boolean = false, body: () -> Unit) {
        try {
            body()
        } catch (e: Throwable) {
            if (loud) {
                Log.w(TAG, "this platform's XML parser would not accept $what: ${e.message}")
            } else {
                Log.d(TAG, "XML parser setting $what not supported: ${e.message}")
            }
        }
    }

    /** The document's root, or null: malformed XML from a player is a miss. */
    fun parse(text: String): Element? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val factory = this.factory ?: return null
        return try {
            // The factory is only safe to share because it is never changed
            // after construction, and builders are not thread safe.
            val builder = synchronized(factory) { factory.newDocumentBuilder() }
            builder.parse(ByteArrayInputStream(trimmed.toByteArray(Charsets.UTF_8)))
                .documentElement
        } catch (expected: Throwable) {
            // Throwable: an unfamiliar parser can answer with an Error.
            null
        }
    }

    /** The tag name without its namespace prefix. */
    fun localName(node: Node): String =
        node.localName ?: node.nodeName.substringAfterLast(':')

    fun children(node: Node): List<Element> {
        val kids = node.childNodes
        val out = ArrayList<Element>(kids.length)
        for (i in 0 until kids.length) {
            (kids.item(i) as? Element)?.let(out::add)
        }
        return out
    }

    /** Every element from [root] down, itself included, in document order. */
    fun descendants(root: Element): Sequence<Element> = sequence {
        val stack = ArrayDeque<Element>()
        stack.addLast(root)
        while (stack.isNotEmpty()) {
            val node = stack.removeLast()
            yield(node)
            // Reversed, so document order comes back out of the stack.
            for (child in children(node).asReversed()) stack.addLast(child)
        }
    }

    fun find(root: Element, name: String): Element? =
        descendants(root).firstOrNull { localName(it) == name }

    /** The text of a direct child, or null when there is no such child. */
    fun childText(parent: Node, name: String): String? =
        children(parent).firstOrNull { localName(it) == name }?.let(::text)

    fun text(element: Element?): String = element?.textContent?.trim().orEmpty()
}
