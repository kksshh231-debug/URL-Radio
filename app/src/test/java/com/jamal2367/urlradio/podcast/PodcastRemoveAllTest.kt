/*
 * PodcastRemoveAllTest.kt
 * JVM tests for wiping every subscription at once: what the library is left with, what the
 * caller can still read out of the library it handed in, and that the empty library is a file
 * PodcastStore will actually write.
 *
 * The settings' "remove all podcasts" is the podcast side of "remove all stations", so the
 * rules here are the ones the station collection already has: everything goes, the folders
 * stay.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.jamal2367.urlradio.core.Folder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

class PodcastRemoveAllTest {

    private fun library(): PodcastLibrary = PodcastLibrary(
        podcasts = mutableListOf(
            Podcast(
                feedUrl = "https://example.org/ctu.xml",
                title = "컬투쇼",
                episodes = mutableListOf(
                    PodcastEpisode(id = "ctu-1", title = "1회", audioUrl = "https://example.org/ctu-1.mp3"),
                    PodcastEpisode(id = "ctu-2", title = "2회", audioUrl = "https://example.org/ctu-2.mp3"),
                ),
            ),
            Podcast(feedUrl = "https://example.org/daily.xml", title = "The Daily"),
        ),
        folders = mutableListOf(
            Folder(uuid = "folder-1", name = "뉴스", modificationDate = Date(0L)),
        ),
    )

    @Test
    fun everySubscriptionGoesAndTheFoldersStay() {
        val wiped = library().withoutPodcasts()

        assertTrue(wiped.podcasts.isEmpty())
        // as the station collection keeps its folders when the last station goes
        assertEquals(listOf("folder-1"), wiped.folders.map { it.uuid })
        assertEquals(listOf("뉴스"), wiped.folders.map { it.name })
    }

    @Test
    fun theLibraryHandedInKeepsItsEpisodes() {
        // the caller reads the episode ids out of the old library to erase their listening
        // positions, so wiping must not be done in place
        val before = library()

        before.withoutPodcasts()

        assertEquals(listOf("컬투쇼", "The Daily"), before.podcasts.map { it.title })
        assertEquals(listOf("ctu-1", "ctu-2"), before.podcasts.first().episodes.map { it.id })
    }

    @Test
    fun anEmptyLibraryStaysEmpty() {
        val wiped = PodcastLibrary().withoutPodcasts()

        assertTrue(wiped.podcasts.isEmpty())
        assertTrue(wiped.folders.isEmpty())
    }

    @Test
    fun theWipedLibraryIsAFilePodcastStoreWillWrite() {
        // PodcastStore.write leaves a blank text alone, so the empty library has to reach the
        // file as something - otherwise clearing it would silently keep the old subscriptions
        // on the next start.
        val wiped = library().withoutPodcasts()
        val json = PodcastJson.toJson(wiped)

        assertTrue(json.isNotBlank())
        val readBack = PodcastJson.libraryFromJson(json)!!
        assertTrue(readBack.podcasts.isEmpty())
        assertEquals(listOf("folder-1"), readBack.folders.map { it.uuid })
    }
}
