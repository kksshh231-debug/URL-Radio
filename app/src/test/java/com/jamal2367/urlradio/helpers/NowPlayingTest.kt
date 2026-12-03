/*
 * NowPlayingTest.kt
 * JVM tests for the title the media session reports for a station: what the status bar, the
 * notification and the lock screen read.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NowPlayingTest {

    private val stationName = "\uC778\uB77C\uC774\uBE0C"

    /* "븜. 초혼 - 뱃지" as the status bar showed it, and as it reads after the repair */
    private val BROKEN_TITLE = "\u00BA\u00EE. \u00C3\u00CA\u00C8\u00A5 - \u00B9\u00EE\u00C1\u00F6"
    private val GOOD_TITLE = "\uBE1C. \uCD08\uD63C - \uBC43\uC9C0"

    /* A station as CollectionHelper builds it: no title, the station name as the artist */
    private fun stationItem(): MediaItem = MediaItem.Builder()
        .setMediaId("0f5a1a6e-0000-4000-8000-000000000001")
        .setUri("http://example.org:14430/live")
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setArtist(stationName)
                .setIsBrowsable(false)
                .setIsPlayable(true)
                .build()
        )
        .build()

    @Test
    fun `the repaired title is what the session reports`() {
        val item: MediaItem? = NowPlaying.withTitle(stationItem(), "\uBC43\uC9C0 - \uCD08\uD63C")

        assertEquals("\uBC43\uC9C0 - \uCD08\uD63C", item?.mediaMetadata?.title?.toString())
        assertEquals("\uBC43\uC9C0 - \uCD08\uD63C", item?.mediaMetadata?.displayTitle?.toString())
    }

    @Test
    fun `the station stays the artist and the address does not change`() {
        val before: MediaItem = stationItem()
        val after: MediaItem = requireNotNull(NowPlaying.withTitle(before, "\uBC43\uC9C0 - \uCD08\uD63C"))

        assertEquals(stationName, after.mediaMetadata.artist?.toString())
        assertEquals(before.mediaId, after.mediaId)
        assertEquals(before.localConfiguration?.uri, after.localConfiguration?.uri)
    }

    @Test
    fun `an item that already says the same is not replaced again`() {
        val published: MediaItem = requireNotNull(NowPlaying.withTitle(stationItem(), "\uBC43\uC9C0 - \uCD08\uD63C"))

        assertNull(NowPlaying.withTitle(published, "\uBC43\uC9C0 - \uCD08\uD63C"))
        // the stream repeats its title with a trailing space now and then
        assertNull(NowPlaying.withTitle(published, " \uBC43\uC9C0 - \uCD08\uD63C "))
    }

    @Test
    fun `a blank title leaves the item alone so the last line keeps showing`() {
        assertNull(NowPlaying.withTitle(stationItem(), ""))
        assertNull(NowPlaying.withTitle(stationItem(), "   "))
    }

    @Test
    fun `the item's title wins over the one decoded from the stream`() {
        /*
         * The rule this rests on, as ExoPlayer applies it (ExoPlayerImpl.onMetadata and
         * buildUpdatedMediaMetadata): the stream's own metadata is read first, the item's
         * metadata is populated on top of it, so a title the item carries is the one the
         * media session - and with it the status bar - sees.
         */
        val fromStream: MediaMetadata = MediaMetadata.EMPTY.buildUpon()
            .populateFromMetadata(Metadata(IcyInfo(ByteArray(0), BROKEN_TITLE, null)))
            .build()
        assertEquals(BROKEN_TITLE, fromStream.title?.toString())

        val item: MediaItem = requireNotNull(NowPlaying.withTitle(stationItem(), GOOD_TITLE))
        val sessionMetadata: MediaMetadata = fromStream.buildUpon().populate(item.mediaMetadata).build()

        assertEquals(GOOD_TITLE, sessionMetadata.title?.toString())
        assertEquals(stationName, sessionMetadata.artist?.toString())
    }

    @Test
    fun `an item without any metadata still takes the title`() {
        val bare: MediaItem = MediaItem.Builder()
            .setMediaId("station")
            .setUri("http://example.org/live.mp3")
            .build()

        val item: MediaItem? = NowPlaying.withTitle(bare, "\uCD08\uD63C")

        assertEquals("\uCD08\uD63C", item?.mediaMetadata?.title?.toString())
    }
}
