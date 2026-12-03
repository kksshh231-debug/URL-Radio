/*
 * OpmlHelper.kt
 * Reads an OPML subscription list (a podcast app's export) into feed addresses
 *
 * OPML is what podcast apps hand each other: an <opml> document whose <body> holds
 * <outline> elements, one per subscription, carrying the feed address in xmlUrl. Categories
 * are outlines without an address that contain more outlines, sometimes several levels deep,
 * so the body is walked recursively and a feed remembers the folder path it was filed under.
 *
 * Deliberately free of Android classes, so the rules (entities, duplicates, broken files) can
 * be checked by JVM unit tests. See app/src/test/java/com/jamal2367/urlradio/podcast/
 * OpmlHelperTest.kt.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

object OpmlHelper {

    /** A file with more outlines than this is not a subscription list worth importing. */
    private const val MAX_OUTLINES = 5_000

    /** Why an OPML file could not be read. */
    enum class Problem {
        /** Not XML at all - a web page, an empty file, a zip. */
        NOT_XML,
        /** XML, but the document element is not <opml>. */
        NOT_OPML,
        /** A well-formed OPML without a single feed address in it. */
        NO_FEEDS,
    }

    class OpmlProblem(val problem: Problem, val detail: String = String()) :
        Exception(detail.ifEmpty { problem.name })

    /**
     * One subscription out of the file.
     *
     * [title] is what the file calls it; the app still takes the feed's own title once it has
     * read the feed. [category] is the folder path the file filed it under ("뉴스 / 데일리"),
     * empty for a subscription sitting directly in the body.
     */
    data class Feed(
        val title: String,
        val xmlUrl: String,
        val htmlUrl: String = String(),
        val category: String = String(),
    )

    /**
     * What a file holds, after it has been tidied up.
     *
     * [duplicates] counts the addresses that appeared more than once in the file itself - the
     * caller still has to leave out the ones it is already subscribed to.
     */
    data class Parsed(val feeds: List<Feed>, val duplicates: Int)

    /** Reads the bytes of a picked file, honouring the encoding its declaration names. */
    fun parseBytes(bytes: ByteArray): Parsed = parse(PodcastFeedParser.decode(bytes))

    /** Reads the text of a picked file; throws [OpmlProblem] when it is not a usable OPML. */
    fun parse(text: String): Parsed {
        if (text.isBlank()) throw OpmlProblem(Problem.NOT_XML, "empty file")

        val document = try {
            builder().parse(InputSource(StringReader(text)))
        } catch (e: Exception) {
            throw OpmlProblem(Problem.NOT_XML, e.localizedMessage ?: e.javaClass.simpleName)
        }

        val root: Element = document.documentElement
            ?: throw OpmlProblem(Problem.NOT_XML, "no document element")
        if (!root.tagName.equals("opml", ignoreCase = true)) {
            throw OpmlProblem(Problem.NOT_OPML, root.tagName)
        }

        // Standard files put the subscriptions in <body>. A file that has none is walked from
        // the root instead of being called empty - some hand-written exports have no body.
        val container: Element = childElements(root, "body").firstOrNull() ?: root

        val feeds: MutableList<Feed> = mutableListOf()
        val seen: MutableSet<String> = mutableSetOf()
        var duplicates = 0
        var outlines = 0

        fun walk(parent: Element, path: List<String>) {
            for (outline in childElements(parent, "outline")) {
                if (outlines >= MAX_OUTLINES) return
                outlines++
                val title: String = outlineTitle(outline)
                val xmlUrl: String = outline.getAttribute("xmlUrl").trim()
                if (xmlUrl.isEmpty()) {
                    // a category folder: its own outlines are the subscriptions inside it
                    val name: String = title
                    walk(outline, if (name.isEmpty()) path else path + name)
                    continue
                }
                if (!isFeedAddress(xmlUrl)) continue
                if (!seen.add(key(xmlUrl))) {
                    duplicates++
                    continue
                }
                feeds.add(
                    Feed(
                        title = title.ifEmpty { xmlUrl },
                        xmlUrl = xmlUrl,
                        htmlUrl = outline.getAttribute("htmlUrl").trim(),
                        category = path.joinToString(CATEGORY_SEPARATOR),
                    )
                )
            }
        }

        walk(container, emptyList())

        if (feeds.isEmpty()) throw OpmlProblem(Problem.NO_FEEDS, "no xmlUrl outlines")
        return Parsed(feeds = feeds, duplicates = duplicates)
    }

    /* ---- outlines ---- */

    private const val CATEGORY_SEPARATOR = " / "

    /*
     * Files write the name in title, in text, or in both. Leading and repeated whitespace is
     * dropped: a 284-entry list has enough titles that a stray newline in one shows up.
     */
    private fun outlineTitle(outline: Element): String {
        val raw: String = outline.getAttribute("title").ifEmpty { outline.getAttribute("text") }
        return raw.replace(Regex("\\s+"), " ").trim()
    }

    private fun isFeedAddress(address: String): Boolean =
        (address.startsWith("http://", ignoreCase = true) ||
            address.startsWith("https://", ignoreCase = true)) &&
            runCatching { java.net.URL(address).host?.isNotEmpty() == true }.getOrDefault(false)

    /* One subscription per address: case and a trailing slash are not a difference. */
    private fun key(address: String): String =
        address.trim().lowercase(Locale.ROOT).trimEnd('/')

    private fun childElements(parent: Element, tag: String): List<Element> {
        val result: MutableList<Element> = mutableListOf()
        val children: org.w3c.dom.NodeList = parent.childNodes
        for (index in 0 until children.length) {
            val node: Node = children.item(index)
            if (node.nodeType == Node.ELEMENT_NODE &&
                (node as Element).tagName.equals(tag, ignoreCase = true)
            ) {
                result.add(node)
            }
        }
        return result
    }

    /* Same hardening as the feed parser: a picked file must not open anything by itself. */
    private fun builder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        setFeatureQuietly("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeatureQuietly("http://xml.org/sax/features/external-general-entities", false)
        setFeatureQuietly("http://xml.org/sax/features/external-parameter-entities", false)
        setFeatureQuietly("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    }.newDocumentBuilder()

    private fun DocumentBuilderFactory.setFeatureQuietly(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }
}
