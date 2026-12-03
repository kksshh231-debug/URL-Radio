/*
 * AudioHelperTest.kt
 * JVM tests for the now playing line of a station: the ICY title in the character set the
 * stream really uses, and what is left of a title that already arrived broken.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.charset.Charset

class AudioHelperTest {

    /* EUC-KR as Android knows it, the set the Korean Shoutcast servers send their titles in */
    private val korean: Charset = runCatching { Charset.forName("x-windows-949") }
        .recoverCatching { Charset.forName("EUC-KR") }
        .getOrThrow()

    /*
     * "븜. 초혼 - 뱃지" as it reached the status bar of the phone: what media3 makes of the
     * EUC-KR bytes when it decodes them as ISO-8859-1. Every character is below U+0100 and
     * the Hangul shows up as accented pairs. Written as escapes so the file itself cannot be
     * saved in a way that changes it.
     */
    private val statusBarMojibake = "\u00BA\u00EE. \u00C3\u00CA\u00C8\u00A5 - \u00B9\u00EE\u00C1\u00F6"

    private fun metadataOf(info: IcyInfo): Metadata = Metadata(info)

    @Test
    fun `an EUC-KR ICY block is read as Korean`() {
        val block: ByteArray = "StreamTitle='\uBC43\uC9C0 - \uCD08\uD63C';".toByteArray(korean)
        // what media3 decoded the same block as: the bytes seen through ISO-8859-1
        val decodedByMedia3: String = String(block, Charsets.ISO_8859_1)

        val line: String = AudioHelper.getMetadataString(
            metadataOf(IcyInfo(block, decodedByMedia3, null))
        )

        assertEquals("\uBC43\uC9C0 - \uCD08\uD63C", line)
    }

    @Test
    fun `the broken title of the status bar comes back as Hangul`() {
        // no raw block to go by - only the title media3 already decoded, as a phone that
        // played the stream before this fix has it
        val line: String = AudioHelper.getMetadataString(
            metadataOf(IcyInfo(ByteArray(0), statusBarMojibake, null))
        )

        assertEquals("\uBE1C. \uCD08\uD63C - \uBC43\uC9C0", line)
    }

    @Test
    fun `a Latin-1 title of a European station is left alone`() {
        val line: String = AudioHelper.getMetadataString(
            metadataOf(IcyInfo(ByteArray(0), "Bj\u00F6rk - J\u00F3ga", null))
        )

        assertEquals("Bj\u00F6rk - J\u00F3ga", line)
    }

    @Test
    fun `an ICY block without a title is an empty line, not the word null`() {
        val block: ByteArray = "StreamURL='https://example.org';".toByteArray(Charsets.US_ASCII)
        val line: String = AudioHelper.getMetadataString(
            metadataOf(IcyInfo(block, null, "https://example.org"))
        )

        assertEquals("", line)
    }

    @Test
    fun `an artist and a title from separate frames read as one line`() {
        // HLS streams send their ID3 frames one field at a time, not as an ICY block
        val metadata: Metadata = Metadata(
            TextInformationFrame("TIT2", null, "\uCD08\uD63C"),
            TextInformationFrame("TPE1", null, "\uBC43\uC9C0"),
        )

        assertEquals("\uBC43\uC9C0 - \uCD08\uD63C", AudioHelper.getMetadataString(metadata))
    }
}
