/*
 * PodcastFeedFetcher.kt
 * Downloads a podcast feed as text
 *
 * Same shape as NetworkHelper's content type check: a plain HttpURLConnection with timeouts,
 * redirects followed by hand (http and https between them included), and an error message
 * worth showing when the address does not answer with 200 OK.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object PodcastFeedFetcher {

    private val tag: String = PodcastFeedFetcher::class.java.simpleName

    /** A feed larger than this is not a feed. */
    private const val MAX_BYTES = 12 * 1024 * 1024

    private const val CONNECTION_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    data class Result(
        val xml: String = String(),
        /** Empty on success; otherwise why there is no feed. */
        val error: String = String(),
    ) {
        val isSuccess: Boolean get() = error.isEmpty() && xml.isNotEmpty()
    }

    /** True for an address the app can try to fetch. */
    fun isSupportedAddress(address: String): Boolean {
        val text: String = address.trim()
        if (!text.startsWith("http://", ignoreCase = true) && !text.startsWith("https://", ignoreCase = true)) {
            return false
        }
        return runCatching { URL(text).host?.isNotEmpty() == true }.getOrDefault(false)
    }

    /** Blocking - call from a background thread. */
    fun fetch(address: String, timeoutMs: Int = CONNECTION_TIMEOUT_MS): Result {
        val urlString: String = address.trim()
        if (!isSupportedAddress(urlString)) return Result(error = "Not an http(s) address")
        return try {
            val connection: HttpURLConnection = openConnection(urlString, timeoutMs = timeoutMs)
            try {
                val charset: String = charsetOf(connection.contentType.orEmpty())
                val bytes: ByteArray = connection.inputStream.use { readCapped(it) }
                if (bytes.isEmpty()) return Result(error = "Empty answer")
                val text: String = PodcastFeedParser.decode(bytes, charset)
                val looksLikeMarkup: Boolean = text.trimStart().let {
                    it.startsWith("<?xml") || it.startsWith("<rss") || it.startsWith("<feed") || it.startsWith("<")
                }
                if (!looksLikeMarkup) {
                    return Result(
                        error = "No XML: ${connection.contentType.orEmpty().ifEmpty { "unknown content" }}"
                    )
                }
                Result(xml = text)
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            Log.w(tag, "Unable to fetch feed $urlString: $e")
            Result(error = e.localizedMessage ?: e.javaClass.simpleName)
        } catch (e: Exception) {
            Log.w(tag, "Unable to read feed $urlString: $e")
            Result(error = e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    private fun openConnection(
        urlString: String,
        redirectCount: Int = 0,
        timeoutMs: Int = CONNECTION_TIMEOUT_MS,
    ): HttpURLConnection {
        val connection: HttpURLConnection = URL(urlString).openConnection() as HttpURLConnection
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        // plenty of feed hosts hand a bare client something else entirely
        connection.setRequestProperty(
            "User-Agent",
            "URL Radio (podcast reader; Android) ${System.getProperty("http.agent").orEmpty()}".trim()
        )
        connection.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, */*")
        val status: Int = try {
            connection.responseCode
        } catch (e: Exception) {
            connection.disconnect()
            throw e
        }
        if (status == HttpURLConnection.HTTP_OK) return connection

        val location: String? = connection.getHeaderField("Location")
        val message: String = connection.responseMessage.orEmpty()
        connection.disconnect()
        if (status in REDIRECT_CODES && location != null) {
            if (redirectCount >= MAX_REDIRECTS) throw IOException("Too many redirects")
            val redirectUrl: String = URL(URL(urlString), location).toString()
            return openConnection(redirectUrl, redirectCount + 1, timeoutMs)
        }
        throw IOException("HTTP $status $message".trim())
    }

    private fun readCapped(stream: java.io.InputStream): ByteArray {
        val buffer = ByteArray(16 * 1024)
        val out = ByteArrayOutputStream()
        while (true) {
            val read: Int = stream.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
            if (out.size() >= MAX_BYTES) break
        }
        return out.toByteArray()
    }

    private fun charsetOf(contentType: String): String {
        if (contentType.isEmpty()) return String()
        contentType.split(";").forEach { part ->
            val trimmed: String = part.trim()
            if (trimmed.lowercase(Locale.ROOT).startsWith("charset=")) {
                return trimmed.substringAfter("=").trim().trim('"')
            }
        }
        return String()
    }
}
