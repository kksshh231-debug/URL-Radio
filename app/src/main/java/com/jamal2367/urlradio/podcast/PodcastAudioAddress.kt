/*
 * PodcastAudioAddress.kt
 * The address an episode is played from, and the forms of it worth trying
 *
 * Feeds still hand out http:// addresses for episodes whose server answers only with a
 * redirect to https:// (SBS's podcast CDN is one). On top of that, some feeds escape the
 * address a second time, so "&amp;" ends up inside the URL. Both are fixed up here, and
 * the addresses are handed out https first: a server that speaks https is then reached in
 * one request, and the feed's own address is kept as the fallback for one that does not.
 *
 * Deliberately free of Android classes, so the rules can be checked by JVM unit tests.
 * See app/src/test/java/com/jamal2367/urlradio/podcast/PodcastAudioAddressTest.kt.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

object PodcastAudioAddress {

    /** http:// authority and the rest of the address - the only shape that gets upgraded. */
    private val httpPrefix = Regex("^http://([^/?#]*)(.*)$", RegexOption.IGNORE_CASE)

    private val ipv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    /* Zero width space, joiners and a byte order mark - invisible, and not part of an address. */
    private val invisible = Regex("[\\u200B-\\u200F\\uFEFF]")

    /**
     * The address as it should be played: whitespace and invisible characters gone, the
     * quotes some feeds wrap an attribute in off, and HTML entities a second escaping left
     * behind ("&amp;" -> "&") decoded. Anything else is left exactly as it is.
     */
    fun clean(raw: String): String {
        var text: String = invisible.replace(raw.trim(), String())
        if (text.contains('&')) {
            // "&amp;amp;" is what a feed that escaped its own escaped address produces;
            // replacing the shortest form first peels that off in one pass, leftovers stay.
            var previous: String
            do {
                previous = text
                text = text
                    .replace("&amp;", "&")
                    .replace("&#38;", "&")
                    .replace("&#x26;", "&", ignoreCase = true)
                    .replace("&quot;", "\"")
                    .replace("&#34;", "\"")
            } while (text != previous && text.contains('&'))
        }
        return text.trim().trim('"', '\'').trim()
    }

    /**
     * The same address over https, when the host can plausibly serve it; otherwise the
     * address unchanged. A port 80 written out is dropped - TLS does not listen there.
     */
    fun httpsFirst(address: String): String {
        val text: String = clean(address)
        val match: MatchResult = httpPrefix.find(text) ?: return text
        val authority: String = match.groupValues[1]
        val rest: String = match.groupValues[2]
        if (!canServeHttps(authority)) return text
        val host: String = if (authority.endsWith(":80")) authority.dropLast(3) else authority
        return "https://$host$rest"
    }

    /**
     * The addresses to try, in order. An http address gives two: its https form first, the
     * feed's own address after it. Everything else - an https address, a local file - is one.
     */
    fun candidates(address: String): List<String> {
        val cleaned: String = clean(address)
        if (cleaned.isEmpty()) return emptyList()
        val upgraded: String = httpsFirst(cleaned)
        return if (upgraded == cleaned) listOf(cleaned) else listOf(upgraded, cleaned)
    }

    /**
     * A host that can be expected to answer over https with a certificate the phone trusts.
     * An IP literal, "localhost" and a bare name on the local network cannot, so those
     * addresses are not rewritten - the request would only fail once more, later.
     */
    private fun canServeHttps(authority: String): Boolean {
        val hostPort: String = authority.substringAfterLast('@')
        val host: String = when {
            hostPort.startsWith("[") -> hostPort.substringBefore(']') + "]"
            else -> hostPort.substringBefore(':')
        }
        if (host.isEmpty() || host.equals("localhost", ignoreCase = true)) return false
        if (host.startsWith("[")) return false // an IPv6 literal
        if (ipv4.matches(host)) return false
        // a single label is a machine on the local network ("nas", "myserver")
        return host.contains('.')
    }
}
