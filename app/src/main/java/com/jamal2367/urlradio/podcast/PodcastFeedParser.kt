/*
 * PodcastFeedParser.kt
 * Reads a podcast RSS feed into a Podcast - channel data plus its episodes
 *
 * Deliberately free of Android classes, so the parsing rules (dates, itunes:duration,
 * enclosure selection, merging with what is already stored) can be checked by JVM unit
 * tests. See app/src/test/java/com/jamal2367/urlradio/podcast/PodcastFeedParserTest.kt.
 *
 * What is read: RSS 2.0 channel title / description / itunes:author / itunes:image, and per
 * item the title, description, pubDate, guid, itunes:duration, itunes:image and the audio
 * address from <enclosure> (else media:content, else a direct audio <link>). Namespaced tags
 * are matched by their literal name ("itunes:duration"), which is what a non namespace-aware
 * parse gives, and which handles the prefixes feeds actually use.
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
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.xml.parsers.DocumentBuilderFactory

object PodcastFeedParser {

    /** Why a feed could not be read. */
    enum class Problem {
        /** The answer was not XML at all - a web page, an empty body. */
        NOT_XML,
        /** XML, but not a podcast feed: no <channel> with a title. */
        NOT_A_FEED,
        /** A feed without a single episode. Subscribable, but there is nothing to play. */
        NO_EPISODES,
    }

    class FeedProblem(val problem: Problem, val detail: String = String()) :
        Exception(detail.ifEmpty { problem.name })

    /** A feed carries at most this many episodes; a very long archive stays readable. */
    private const val MAX_EPISODES = 500

    /** Descriptions are shown, not read in full - this keeps the library file small. */
    private const val MAX_DESCRIPTION_LENGTH = 4_000

    /**
     * Reads [xml] into a podcast for [feedUrl]. An [existing] subscription keeps its uuid and
     * the episodes that have since left the feed - refreshing must never lose an episode the
     * user is half way through.
     */
    fun parse(xml: String, feedUrl: String, existing: Podcast? = null): Podcast {
        val document = try {
            // Parsed from the characters as they are: going back through bytes would let the
            // prolog's declared encoding be applied a second time to text that has already
            // been decoded (a cp949 Korean feed would come out as mojibake).
            builder().parse(InputSource(StringReader(xml)))
        } catch (e: Exception) {
            throw FeedProblem(Problem.NOT_XML, e.localizedMessage ?: e.javaClass.simpleName)
        }

        val root: Element = document.documentElement
            ?: throw FeedProblem(Problem.NOT_XML, "no document element")
        val channel: Element = when (root.tagName.lowercase(Locale.ROOT)) {
            "rss" -> childElements(root, "channel").firstOrNull()
            "channel" -> root
            else -> null
        } ?: throw FeedProblem(Problem.NOT_A_FEED, root.tagName)

        val channelTitle: String = textOf(channel, "title").ifEmpty {
            textOf(channel, "itunes:title")
        }
        if (channelTitle.isEmpty()) throw FeedProblem(Problem.NOT_A_FEED, "no channel title")

        val channelImage: String = imageHref(channel).ifEmpty {
            childElements(channel, "image").firstOrNull()?.let { textOf(it, "url") }.orEmpty()
        }

        // The whole item list is read and sorted before the newest [MAX_EPISODES] are kept.
        // Taking the first 500 first would cut the wrong end of a feed that lists its oldest
        // episode first - XSFM's archive runs 2014 to 2026 that way, so the newest episodes
        // were exactly the ones dropped.
        val episodes: List<PodcastEpisode> = newestFirst(
            childElements(channel, "item").mapNotNull { item -> episodeOf(item, channelImage) }
        ).take(MAX_EPISODES)

        val previous: Map<String, PodcastEpisode> = existing?.episodes
            ?.associateBy { it.id }.orEmpty()
        val freshIds: Set<String> = episodes.map { it.id }.toSet()
        // Episodes the feed no longer lists stay after the ones it does; a feed that is cut
        // down to the last 20 items would otherwise silently empty the archive.
        val keptOld: List<PodcastEpisode> = existing?.episodes
            ?.filter { it.id !in freshIds && it.id.isNotEmpty() }
            .orEmpty()
        // What the feed says wins over what was stored. Not java.util.List.replaceAll: that is
        // a Java 8 default method, and the app still runs on Android 6 (API 23).
        val merged: List<PodcastEpisode> = ArrayList<PodcastEpisode>(episodes.size).apply {
            episodes.forEach { fresh -> add(previous[fresh.id]?.let { merge(fresh, it) } ?: fresh) }
        }
        // A feed that repeats an id would otherwise give the list two rows with one key.
        val combined: List<PodcastEpisode> = newestFirst(merged + keptOld).distinctBy { it.id }

        return Podcast(
            uuid = existing?.uuid ?: java.util.UUID.randomUUID().toString(),
            feedUrl = feedUrl,
            title = channelTitle,
            author = textOf(channel, "itunes:author").ifEmpty {
                textOf(channel, "author").ifEmpty { textOf(channel, "managingEditor") }
            },
            description = clean(textOf(channel, "description").ifEmpty { textOf(channel, "itunes:summary") }),
            imageUrl = channelImage,
            homepage = textOf(channel, "link"),
            lastUpdated = Date(),
            episodes = combined.toMutableList(),
            // refreshing a feed must not cost it the folder it was filed in
            folderId = existing?.folderId ?: String(),
            // nor the favourite mark it was given
            starred = existing?.starred ?: false,
        )
    }

    /** True when a feed parsed but has no episode to play - subscribable, but nothing yet. */
    fun hasNoEpisodes(podcast: Podcast): Boolean = podcast.episodes.isEmpty()

    /* An episode carries the address it plays from; one without any is not an episode. */
    private fun episodeOf(item: Element, channelImage: String): PodcastEpisode? {
        // the address is also cleaned of the entities a feed escaped a second time, so
        // "&amp;" never reaches the player as part of a query string
        val audioUrl: String = PodcastAudioAddress.clean(
            enclosureUrl(item)
                .ifEmpty { mediaContentUrl(item) }
                .ifEmpty { audioLink(item) }
        )
        if (audioUrl.isEmpty()) return null
        val guid: String = textOf(item, "guid").ifEmpty { textOf(item, "id") }
        val episodeImage: String = imageHref(item)
        return PodcastEpisode(
            id = guid.ifEmpty { audioUrl },
            title = textOf(item, "title").ifEmpty { textOf(item, "itunes:title") },
            description = clean(
                textOf(item, "description")
                    .ifEmpty { textOf(item, "itunes:summary") }
                    .ifEmpty { textOf(item, "content:encoded") }
            ),
            audioUrl = audioUrl,
            pageUrl = textOf(item, "link"),
            imageUrl = episodeImage.ifEmpty { channelImage },
            publishedDate = parseRfc822Date(textOf(item, "pubDate").ifEmpty { textOf(item, "published") }),
            durationSeconds = parseDurationSeconds(textOf(item, "itunes:duration")),
            guid = guid,
        )
    }

    /* The feed says something new about an episode that is already stored. */
    private fun merge(fresh: PodcastEpisode, stored: PodcastEpisode): PodcastEpisode = fresh.copy(
        // a feed that drops its description for a moment must not blank it out
        description = fresh.description.ifEmpty { stored.description },
        durationSeconds = if (fresh.durationSeconds > 0L) fresh.durationSeconds else stored.durationSeconds,
        publishedDate = if (fresh.publishedDate.time > 0L) fresh.publishedDate else stored.publishedDate,
        imageUrl = fresh.imageUrl.ifEmpty { stored.imageUrl },
    )

    /* Newest first; episodes without a date keep their place after the dated ones. */
    private fun newestFirst(episodes: List<PodcastEpisode>): List<PodcastEpisode> =
        episodes.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<PodcastEpisode>> { it.value.publishedDate.time }
                    .thenBy { it.index }
            )
            .map { it.value }

    /* ---- audio address ---- */

    private fun enclosureUrl(item: Element): String =
        childElements(item, "enclosure")
            .map { it.getAttribute("url")?.trim().orEmpty() }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()

    private fun mediaContentUrl(item: Element): String =
        childElements(item, "media:content")
            .firstOrNull { node ->
                val type: String = node.getAttribute("type").orEmpty().lowercase(Locale.ROOT)
                type.isEmpty() || type.startsWith("audio") || type.startsWith("video")
            }
            ?.getAttribute("url")
            ?.trim()
            .orEmpty()

    /* Some feeds list the audio file as the item's own <link> */
    private val audioFile = Regex("\\.(mp3|m4a|m4b|aac|ogg|opus|oga|flac|wav|mp4)(\\?.*)?$", RegexOption.IGNORE_CASE)

    private fun audioLink(item: Element): String =
        childElements(item, "link")
            .map { it.textContent?.trim().orEmpty() }
            .firstOrNull { audioFile.containsMatchIn(it) }
            .orEmpty()

    /* ---- images ---- */

    private fun imageHref(parent: Element): String {
        childElements(parent, "itunes:image").firstOrNull()?.let { node ->
            val href: String = node.getAttribute("href")?.trim().orEmpty()
            if (href.isNotEmpty()) return href
            val text: String = node.textContent?.trim().orEmpty()
            if (text.isNotEmpty()) return text
        }
        childElements(parent, "image").firstOrNull()?.let { node ->
            val href: String = node.getAttribute("href")?.trim().orEmpty()
            if (href.isNotEmpty()) return href
        }
        return String()
    }

    /* ---- dates ---- */

    private val rfc822Patterns = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm Z",
        "EEE, d MMM yyyy HH:mm:ss Z",
        "dd MMM yyyy HH:mm:ss Z",
        "EEE, dd MMM yyyy HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy-MM-dd",
    )

    /* yyyy-MM-ddTHH:mm(:ss)?(.fraction)?(Z|+hh:mm)? */
    private val isoDate = Regex(
        "^(\\d{4})-(\\d{2})-(\\d{2})[T ](\\d{2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*(Z|[+-]\\d{2}:?\\d{2})?$"
    )

    /**
     * Reads an RFC 822 date as feeds write it ("Tue, 02 Dec 2026 10:00:00 +0900"), and the
     * ISO 8601 form some feeds use instead. An unreadable date is [Date] 0 - sorting and the
     * list cope with that better than a guessed date.
     */
    fun parseRfc822Date(raw: String?): Date {
        var text: String = raw?.trim().orEmpty()
        if (text.isEmpty()) return Date(0L)
        // "… 10:00:00 Z" / "… UT" - SimpleDateFormat wants an offset
        text = text.replace(Regex("\\s+(Z|UT|UTC|GMT)$", RegexOption.IGNORE_CASE), " +0000")
        rfc822Patterns.forEach { pattern ->
            parseWith(pattern, text)?.let { return it }
        }
        isoDate.find(text)?.let { match ->
            val groups = match.groupValues
            val offset: String = when (val zone = groups[7]) {
                "", "Z" -> "+0000"
                else -> if (zone.contains(':')) zone.replace(":", "") else zone
            }
            val seconds: String = groups[6].ifEmpty { "00" }
            val normalized = "${groups[1]}-${groups[2]}-${groups[3]}T${groups[4]}:${groups[5]}:$seconds$offset"
            parseWith("yyyy-MM-dd'T'HH:mm:ssZ", normalized)?.let { return it }
        }
        return Date(0L)
    }

    /*
     * Parses the whole string or nothing: SimpleDateFormat on its own happily reads the
     * "2026-12-02" at the front of "2026-12-02T01:00:00Z" and drops the rest, which turned an
     * ISO timestamp into midnight.
     */
    private fun parseWith(pattern: String, text: String): Date? = runCatching {
        val format = SimpleDateFormat(pattern, Locale.ENGLISH).apply {
            // feeds are English; a lenient parse reads "1 Jan" as well as "01 Jan"
            isLenient = true
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val position = ParsePosition(0)
        val date: Date? = format.parse(text, position)
        if (date != null && position.index == text.length) date else null
    }.getOrNull()

    /* ---- durations ---- */

    /**
     * itunes:duration as seconds. Feeds write "3723", "1:02:03", "02:03" or "3723.5"; an
     * unreadable value is 0, which the UI shows as an unknown length.
     */
    fun parseDurationSeconds(raw: String?): Long {
        val text: String = raw?.trim().orEmpty()
        if (text.isEmpty()) return 0L
        text.toDoubleOrNull()?.let { return it.toLong().coerceAtLeast(0L) }
        val parts: List<String> = text.split(":").map { it.trim() }
        if (parts.size !in 2..3) return 0L
        var total = 0.0
        parts.forEach { part ->
            val value: Double = part.toDoubleOrNull() ?: return 0L
            if (value < 0) return 0L
            total = total * 60.0 + value
        }
        return total.toLong().coerceAtLeast(0L)
    }

    /* ---- text ---- */

    private fun textOf(parent: Element, tag: String): String =
        childElements(parent, tag).firstOrNull()?.textContent?.trim().orEmpty()

    private fun childElements(parent: Element, tag: String): List<Element> {
        val result: MutableList<Element> = mutableListOf()
        val children: org.w3c.dom.NodeList = parent.childNodes
        for (index in 0 until children.length) {
            val node: Node = children.item(index)
            if (node.nodeType == Node.ELEMENT_NODE && (node as Element).tagName.equals(tag, ignoreCase = true)) {
                result.add(node)
            }
        }
        return result
    }

    private val markup = Regex("<[^>]*>")
    private val scriptOrStyle = Regex("(?is)<(script|style)[^>]*>.*?</\\1>")
    private val whitespace = Regex("\\s+")

    /** Feed descriptions are HTML; the app shows them as plain text. */
    fun clean(html: String): String {
        if (html.isEmpty()) return html
        var text: String = scriptOrStyle.replace(html, " ")
        text = text.replace(Regex("(?i)<br\\s*/?>"), "\n")
        text = text.replace(Regex("(?i)</p\\s*>"), "\n")
        text = markup.replace(text, " ")
        text = unescape(text)
        text = text.lines().map { it.replace(whitespace, " ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        return if (text.length > MAX_DESCRIPTION_LENGTH) text.take(MAX_DESCRIPTION_LENGTH).trim() + "…" else text
    }

    private fun unescape(text: String): String {
        var result: String = text
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
        // numeric entities - &#8217; and friends
        result = numericEntity.replace(result) { match ->
            val value: String = match.groupValues[1]
            val code: Int = if (value.startsWith("x", ignoreCase = true)) {
                value.substring(1).toIntOrNull(16) ?: 0
            } else {
                value.toIntOrNull() ?: 0
            }
            if (code in 1..0x10FFFF) String(Character.toChars(code)) else match.value
        }
        return result
    }

    private val numericEntity = Regex("&#(x?[0-9A-Fa-f]+);")

    /* ---- XML ---- */

    private fun builder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = false
        isExpandEntityReferences = false
        // No external anything: a feed is remote content, and an XXE in one would read local
        // files or open connections on the device. Not every parser knows every feature.
        setFeatureQuietly("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeatureQuietly("http://xml.org/sax/features/external-general-entities", false)
        setFeatureQuietly("http://xml.org/sax/features/external-parameter-entities", false)
        setFeatureQuietly("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
    }.newDocumentBuilder()

    private fun DocumentBuilderFactory.setFeatureQuietly(name: String, value: Boolean) {
        runCatching { setFeature(name, value) }
    }

    /* ---- character sets ---- */

    /**
     * Feed bytes to text. The XML declaration names the encoding, and Korean feeds still
     * come as EUC-KR / CP949; the HTTP header is trusted first when the caller has one.
     */
    fun decode(bytes: ByteArray, declaredCharset: String = String()): String {
        val candidates: MutableList<Charset> = mutableListOf()
        declaredCharset.trim().takeIf { it.isNotEmpty() }?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()?.let { candidates.add(it) }
        }
        prologCharset(bytes)?.let { name ->
            runCatching { Charset.forName(name) }.getOrNull()?.let { candidates.add(it) }
        }
        candidates.add(Charsets.UTF_8)
        candidates.add(Charsets.ISO_8859_1)
        candidates.forEach { charset ->
            decodeStrict(bytes, charset)?.let { return stripByteOrderMark(it) }
        }
        return stripByteOrderMark(String(bytes, Charsets.ISO_8859_1))
    }

    private fun prologCharset(bytes: ByteArray): String? {
        val head: String = String(bytes, 0, minOf(bytes.size, 200), Charsets.ISO_8859_1)
        return Regex("encoding\\s*=\\s*[\"']([^\"']+)[\"']").find(head)?.groupValues?.getOrNull(1)
    }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? = try {
        charset.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (e: Exception) {
        null
    }

    private fun stripByteOrderMark(text: String): String =
        if (text.startsWith('\uFEFF')) text.substring(1) else text
}
