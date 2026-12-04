/*
 * PodcastSearchClient.kt
 * Finding a podcast by name - the iTunes search address, and what its answer means
 *
 * The "+" dialog used to ask for a feed address, which is only something to type when the
 * address is already known. Searching the iTunes catalogue by name is the way in for
 * everything else: type 컬투쇼 or 경제, and every show the catalogue knows comes back with the
 * feed address the app subscribes to.
 *
 * Apart from Android and from the network, so what iTunes answers is checked by JVM unit
 * tests: app/src/test/java/com/jamal2367/urlradio/podcast/PodcastSearchClientTest.kt.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URLEncoder
import java.util.Locale

/**
 * One show the catalogue knows: what to show in the list ([title], [artist], [genre],
 * [artworkUrl]) and what to subscribe to ([feedUrl]).
 */
data class PodcastSearchResult(
    val title: String = String(),
    /** Who makes it - the host or the broadcaster. */
    val artist: String = String(),
    /** The RSS feed; the reason a result is worth showing at all. */
    val feedUrl: String = String(),
    /** Cover art, small enough for a list row; empty when the catalogue has none. */
    val artworkUrl: String = String(),
    val genre: String = String(),
)

object PodcastSearchClient {

    /** Apple's public search endpoint. It answers JSON, needs no key, and is rate limited. */
    const val ENDPOINT = "https://itunes.apple.com/search"

    /** The store front searched: Korean shows, which is what the app is mostly used for. */
    const val COUNTRY = "kr"

    /** Results asked for; the catalogue has thousands, the list shows the first screenful. */
    const val LIMIT = 25

    /** The answer was not the JSON the endpoint is documented to give. */
    class SearchProblem(message: String) : Exception(message)

    /**
     * The search address for [term]. The term is URL encoded as UTF-8 - Korean has to come
     * through as %EA%B2%BD%EC%A0%9C and spaces as + - and the query is otherwise fixed, so
     * every search is one address that can be opened in a browser to see what the app saw.
     */
    fun searchUrl(term: String): String = buildString {
        append(ENDPOINT)
        append("?country=").append(COUNTRY)
        append("&media=podcast")
        append("&limit=").append(LIMIT)
        append("&term=").append(URLEncoder.encode(term.trim(), "UTF-8"))
    }

    /**
     * Reads the endpoint's answer into results.
     *
     * A result without a feed address is dropped: the catalogue lists shows it knows about
     * but cannot hand over a feed for, and there is nothing to subscribe to in those. A show
     * listed twice (the same feed under two collection names) is kept once, at its first
     * place. Order is the catalogue's own - it is a relevance ranking.
     *
     * Throws [SearchProblem] when the body is not a JSON object, so a captive portal's HTML
     * page is reported as a failed search rather than as an empty one.
     */
    fun parse(json: String): List<PodcastSearchResult> {
        val root = runCatching { JsonParser.parseString(json) }.getOrNull()
            ?: throw SearchProblem("not JSON")
        if (!root.isJsonObject) throw SearchProblem("not a JSON object")
        val results = root.asJsonObject.get("results") ?: return emptyList()
        if (!results.isJsonArray) throw SearchProblem("no results array")

        val seen: MutableSet<String> = mutableSetOf()
        val parsed: MutableList<PodcastSearchResult> = mutableListOf()
        results.asJsonArray.forEach { element ->
            val item: JsonObject = element.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
            val feedUrl: String = textOf(item, "feedUrl")
            if (!feedUrl.startsWith("http://", ignoreCase = true) &&
                !feedUrl.startsWith("https://", ignoreCase = true)
            ) {
                return@forEach
            }
            if (!seen.add(feedKey(feedUrl))) return@forEach
            parsed.add(
                PodcastSearchResult(
                    title = textOf(item, "collectionName")
                        .ifEmpty { textOf(item, "trackName") }
                        .ifEmpty { textOf(item, "artistName") }
                        .ifEmpty { feedUrl },
                    artist = textOf(item, "artistName"),
                    feedUrl = feedUrl,
                    // 100 is the list size; 60 is what older catalogue entries have instead
                    artworkUrl = textOf(item, "artworkUrl100")
                        .ifEmpty { textOf(item, "artworkUrl60") }
                        .ifEmpty { textOf(item, "artworkUrl600") },
                    genre = textOf(item, "primaryGenreName"),
                )
            )
        }
        return parsed
    }

    /**
     * How one subscription is told from another: the same feed written with a different
     * letter case or a trailing slash is still the same feed, and must not be offered a
     * second time as something new.
     */
    fun feedKey(address: String): String =
        address.trim().lowercase(Locale.ROOT).trimEnd('/')

    /* A catalogue field, as text; a missing, null or oddly typed one is empty. */
    private fun textOf(item: JsonObject, name: String): String {
        val element = item.get(name) ?: return String()
        if (element.isJsonNull || !element.isJsonPrimitive) return String()
        return runCatching { element.asString }.getOrDefault(String()).trim()
    }
}
