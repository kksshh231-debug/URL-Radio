/*
 * StationImageFetcher.kt
 * Fetches one station logo as bytes, outside DownloadManager
 *
 * Same shape as PodcastFeedFetcher: a plain HttpURLConnection with timeouts, redirects
 * followed by hand (http and https between them included), and a null answer - with the
 * reason logged - when the address does not hand back an image.
 *
 * It exists because DownloadManager was what made logos go missing: the app enqueued a whole
 * playlist's worth of them at once, and a busy logo host dropped part of that burst. Fetching
 * here means the app itself decides how many addresses are in flight (see ImageDownloadPlan),
 * and a failure is one the caller can retry.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object StationImageFetcher {

    private val tag: String = StationImageFetcher::class.java.simpleName

    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 20_000
    private const val MAX_REDIRECTS = 5
    /** A logo bigger than this is not a logo. */
    private const val MAX_BYTES = 8 * 1024 * 1024

    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)

    /** The bytes of an image and the file extension that goes with them. */
    class Image(val bytes: ByteArray, val extension: String)

    /** Blocking - call from a background thread. Null when [address] is not an image. */
    fun fetch(address: String): Image? {
        val urlString: String = address.trim()
        if (!urlString.startsWith("http://", ignoreCase = true) &&
            !urlString.startsWith("https://", ignoreCase = true)
        ) {
            return null
        }
        return try {
            val connection: HttpURLConnection = openConnection(urlString)
            try {
                val contentType: String = connection.contentType.orEmpty().lowercase(Locale.ROOT)
                val bytes: ByteArray = connection.inputStream.use { readCapped(it) }
                if (bytes.isEmpty()) return null
                // Some logo farms answer 200 with an HTML error page; the station would then
                // show a broken image instead of keeping the one it has.
                val extension: String = if (contentType.startsWith("image/")) {
                    extensionOf(contentType, connection.url?.path.orEmpty())
                } else {
                    sniffExtension(bytes) ?: run {
                        Log.w(tag, "Not an image at $urlString: ${contentType.ifEmpty { "unknown content" }}")
                        return null
                    }
                }
                Image(bytes, extension)
            } finally {
                connection.disconnect()
            }
        } catch (e: IOException) {
            Log.w(tag, "Unable to fetch image $urlString: $e")
            null
        } catch (e: Exception) {
            Log.w(tag, "Unable to read image $urlString: $e")
            null
        }
    }

    private fun openConnection(urlString: String, redirectCount: Int = 0): HttpURLConnection {
        val connection: HttpURLConnection = URL(urlString).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        connection.instanceFollowRedirects = false
        connection.setRequestProperty(
            "User-Agent",
            "URL Radio (station logos; Android) ${System.getProperty("http.agent").orEmpty()}".trim()
        )
        connection.setRequestProperty("Accept", "image/*, */*")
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
            // relative locations, and http -> https, which URL(url, location) resolves
            val redirectUrl: String = URL(URL(urlString), location).toString()
            return openConnection(redirectUrl, redirectCount + 1)
        }
        throw IOException("HTTP $status $message".trim())
    }

    private fun readCapped(stream: InputStream): ByteArray {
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

    /** png / jpeg / webp / gif, taken from the header the address itself ends in. */
    private fun extensionOf(contentType: String, path: String): String {
        return when {
            contentType.contains("png") -> "png"
            contentType.contains("jpeg") || contentType.contains("jpg") -> "jpg"
            contentType.contains("webp") -> "webp"
            contentType.contains("gif") -> "gif"
            else -> extensionOfPath(path)
        }
    }

    private fun extensionOfPath(path: String): String {
        val name: String = path.substringAfterLast('/').lowercase(Locale.ROOT)
        return when {
            name.endsWith(".png") -> "png"
            name.endsWith(".jpg") || name.endsWith(".jpeg") -> "jpg"
            name.endsWith(".webp") -> "webp"
            name.endsWith(".gif") -> "gif"
            else -> "png"
        }
    }

    /** What the first bytes say the file is, whatever the headers claimed. */
    private fun sniffExtension(bytes: ByteArray): String? {
        fun startsWith(vararg prefix: Int): Boolean =
            bytes.size >= prefix.size && prefix.indices.all { (bytes[it].toInt() and 0xFF) == prefix[it] }

        return when {
            startsWith(0x89, 0x50, 0x4E, 0x47) -> "png"
            startsWith(0xFF, 0xD8, 0xFF) -> "jpg"
            startsWith(0x47, 0x49, 0x46, 0x38) -> "gif"
            bytes.size >= 12 && startsWith(0x52, 0x49, 0x46, 0x46) &&
                (bytes[8].toInt() and 0xFF) == 0x57 && (bytes[9].toInt() and 0xFF) == 0x45 -> "webp"
            else -> null
        }
    }
}
