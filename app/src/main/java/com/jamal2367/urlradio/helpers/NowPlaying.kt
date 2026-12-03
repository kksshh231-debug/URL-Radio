/*
 * NowPlaying.kt
 * Implements the NowPlaying object
 * A NowPlaying carries the line a station is playing, as the system reads it
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */


package com.jamal2367.urlradio.helpers


import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata


/*
 * NowPlaying object
 *
 * The status bar, the media notification, the lock screen, Android Auto, a watch and the
 * car's Bluetooth display all read what the media session reports, and the session reports
 * the title of the playing media item.
 *
 * A radio station's MediaItem has no title of its own - the title comes with the stream. media3
 * takes it from the ICY block and decodes that block as UTF-8 and then as ISO-8859-1
 * (IcyDecoder, IcyInfo.populateMediaMetadata), so a Korean station that sends EUC-KR puts its
 * mojibake into the session, and from there into every system surface. The app's own screen,
 * the widget and the tile read the repaired line instead (AudioHelper), which is why only the
 * system showed the broken text.
 *
 * Writing the repaired line into the item's metadata is what makes them agree: a title the
 * item carries takes precedence over the one decoded from the stream.
 */
object NowPlaying {


    /*
     * The item with [title] as the title the media session reports for it, or null when the
     * item already says exactly that - replacing it again would only rebuild the notification.
     *
     * Only the title changes. The artist keeps the station name, and the artwork, album and
     * the rest of the item stay as they were - a listener seeing the session from Android Auto
     * or a car stereo still reads the station under the title. A blank [title] is not a title
     * at all, so that item is left alone and the last line keeps showing.
     */
    fun withTitle(item: MediaItem, title: String): MediaItem? {
        val text: String = title.trim()
        if (text.isEmpty()) return null
        val metadata: MediaMetadata = item.mediaMetadata
        if (metadata.title?.toString() == text && metadata.displayTitle?.toString() == text) {
            return null
        }
        // displayTitle is what some surfaces show instead of title - both say the same here
        val updated: MediaMetadata = metadata.buildUpon()
            .setTitle(text)
            .setDisplayTitle(text)
            .build()
        return item.buildUpon().setMediaMetadata(updated).build()
    }


}
