/*
 * AudioHelper.kt
 * Implements the AudioHelper object
 * A AudioHelper provides helper methods for handling audio files
 *
 * This file is part of
 * TRANSISTOR - Radio App for Android
 *
 * Copyright (c) 2015-22 - Y20K.org
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio.helpers

import android.util.Log
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.icy.IcyHeaders
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.jamal2367.urlradio.Keys
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale
import kotlin.math.min


/*
 * AudioHelper object
 *
 * Reads ICY metadata, which media3 still marks as unstable. The opt-in is declared here
 * rather than suppressed at each call site.
 */
@UnstableApi
object AudioHelper {


    /* Define log tag */
    private val tag: String = AudioHelper::class.java.simpleName


    /* Extract audio stream metadata */
    fun getMetadataString(metadata: Metadata): String {
        var metadataString = String()
        // HLS (ID3) and Ogg (Vorbis comments) deliver title and artist separately
        var title = String()
        var artist = String()
        for (i in 0 until metadata.length()) {
            when (val entry = metadata.get(i)) {
                // Icecast / Shoutcast: "Artist - Title" in one string. A missing title used
                // to end up as the text "null".
                is IcyInfo -> {
                    metadataString = getIcyTitle(entry)
                }

                is IcyHeaders -> {
                    Log.i(tag, "icyHeaders:" + entry.name + " - " + entry.genre)
                }

                // HLS: ID3 frames in the segments - TIT2 is the title, TPE1 the artist.
                // Some servers put "Artist - Title" into a TXXX frame named StreamTitle.
                is TextInformationFrame -> {
                    val value: String = entry.values.firstOrNull().orEmpty().trim()
                    when {
                        entry.id == "TIT2" -> title = value
                        entry.id == "TPE1" -> artist = value
                        entry.id == "TXXX" && entry.description.equals("StreamTitle", ignoreCase = true) -> metadataString = value
                    }
                }

                // Ogg streams (Vorbis, Opus, FLAC): comments such as TITLE=... and ARTIST=...
                is VorbisComment -> {
                    when (entry.key.uppercase(Locale.ROOT)) {
                        "TITLE" -> title = entry.value.trim()
                        "ARTIST" -> artist = entry.value.trim()
                    }
                }

                else -> {
                    Log.w(
                        tag,
                        "Unsupported metadata received (type = ${entry.javaClass.simpleName})"
                    )
                }
            }
        }
        // the same "Artist - Title" form Icecast stations use
        if (metadataString.isEmpty()) {
            metadataString = listOf(artist, title).filter { it.isNotEmpty() }.joinToString(" - ")
        }
        // last safety net: text that arrived in a legacy Korean encoding, however it got here
        metadataString = repairLegacyEncoding(metadataString)
        // ensure a max length of the metadata string
        if (metadataString.isNotEmpty()) {
            metadataString = metadataString.substring(0, min(metadataString.length, Keys.DEFAULT_MAX_LENGTH_OF_METADATA_ENTRY))
        }
        return metadataString
    }


    /*
     * The title of an ICY metadata block, in the right character set.
     *
     * ICY has no field for a character set, and Korean Shoutcast servers (inlive among them)
     * send their title as EUC-KR / CP949. media3 decodes such a block as UTF-8 and, when that
     * fails, as ISO-8859-1, which leaves every Hangul syllable as two Latin-1 letters - the
     * mojibake the player used to show. The raw bytes are kept by media3, so the block is
     * read here again with the character set tried in the order that fits Korean streams;
     * the already-decoded title is only repaired when there are no raw bytes to go by.
     */
    private fun getIcyTitle(info: IcyInfo): String {
        val fromRaw: String = titleFromRawMetadata(info.rawMetadata)
        if (fromRaw.isNotEmpty()) return fromRaw
        return repairLegacyEncoding(info.title.orEmpty())
    }


    /* Parses StreamTitle='...'; out of the raw ICY block, decoded with the right character set */
    private fun titleFromRawMetadata(rawMetadata: ByteArray?): String {
        if (rawMetadata == null || rawMetadata.isEmpty()) return String()
        val block: String = decodeIcyText(rawMetadata)
        if (block.isEmpty()) return String()
        val match: MatchResult = icyTitlePattern.find(block) ?: return String()
        return match.groupValues[1].trim()
    }

    /* StreamTitle='Artist - Title'; The value may itself hold any character, quotes included */
    private val icyTitlePattern = Regex("streamtitle='(.*?)';", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))


    /*
     * Decodes an ICY block. UTF-8 first, because that is what most stations send and what
     * the ICY documents recommend; then CP949 (EUC-KR, the Korean legacy set), taken only
     * for a block that reads as Korean; Latin-1 last, which cannot fail and gives back the
     * mojibake media3 would have shown.
     */
    private fun decodeIcyText(bytes: ByteArray): String {
        decodeStrict(bytes, Charsets.UTF_8)?.let { return it }
        val korean: String? = koreanCharset()?.let { charset -> decodeStrict(bytes, charset) }
        if (korean != null && looksLikeKoreanBytes(bytes) && korean.any { isHangul(it) }) return korean
        return String(bytes, Charsets.ISO_8859_1)
    }


    /* CP949 covers EUC-KR; Android knows it under its Windows code page name */
    private fun koreanCharset(): Charset? =
        runCatching { Charset.forName("x-windows-949") }
            .recoverCatching { Charset.forName("EUC-KR") }
            .getOrNull()


    /* Decodes strictly: returns null rather than replacing what it cannot read */
    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? =
        try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (e: Exception) {
            null
        }


    /*
     * Turns a title that was decoded as Latin-1 back into Korean, and leaves everything else
     * alone. Only text shaped like Korean in a Latin-1 view is a candidate, and the result is
     * only taken when it contains Hangul - so "Café" or a European station that genuinely
     * sends Latin-1 keeps its title.
     */
    private fun repairLegacyEncoding(text: String): String {
        if (text.isEmpty()) return text
        if (text.any { isHangul(it) }) return text
        // anything beyond Latin-1 is not a mis-decoded ICY block at all
        if (text.any { it.code > 0xFF }) return text
        if (!hasEvenAccentedRun(text.map { it.code })) return text
        val charset: Charset = koreanCharset() ?: return text
        val bytes: ByteArray = text.toByteArray(Charsets.ISO_8859_1)
        val decoded: String = decodeStrict(bytes, charset)?.trim() ?: return text
        return if (decoded.any { isHangul(it) }) decoded else text
    }


    /*
     * Whether bytes look like EUC-KR text seen through Latin-1.
     *
     * EUC-KR writes every Hangul as two bytes, so Korean forms runs of an even number of
     * accented characters and never a single one standing alone among ASCII. A Latin-1
     * title such as "Björk - Jóga" has exactly that: isolated accents. CP949 is happy to
     * decode either, which is why the shape decides before the decoding is trusted.
     */
    private fun looksLikeKoreanBytes(bytes: ByteArray): Boolean =
        hasEvenAccentedRun(bytes.map { it.toInt() and 0xFF })


    /* The same shape check, on code points that are already a Latin-1 view of the bytes */
    private fun hasEvenAccentedRun(codes: List<Int>): Boolean {
        var run = 0
        for (code in codes) {
            if (code >= 0x80) {
                run++
            } else {
                if (run >= 2 && run % 2 == 0) return true
                run = 0
            }
        }
        return run >= 2 && run % 2 == 0
    }


    /* Hangul syllables, and the jamo a decomposed title can arrive in */
    private fun isHangul(character: Char): Boolean =
        character in '\uAC00'..'\uD7A3' || character in '\u1100'..'\u11FF' || character in '\u3130'..'\u318F'


}
