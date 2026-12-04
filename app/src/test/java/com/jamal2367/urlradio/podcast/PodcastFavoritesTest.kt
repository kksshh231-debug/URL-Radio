/*
 * PodcastFavoritesTest.kt
 * JVM tests for the podcast favourites: starring a subscription and taking it off again, the
 * favourites the chip lists, and how they read under a search term.
 *
 * The station list keeps its favourites at the front of the collection and shows them under
 * the same chip; these are the same rules for a subscription list.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastFavoritesTest {

    private fun library(vararg titles: String): PodcastLibrary = PodcastLibrary(
        podcasts = titles.map { title ->
            Podcast(feedUrl = "https://example.org/${title.hashCode()}.xml", title = title)
        }.toMutableList(),
    )

    private fun titles(library: PodcastLibrary): List<String> = library.podcasts.map { it.title }

    @Test
    fun starsAndUnstarsASubscription() {
        val plain = library("컬투쇼", "The Daily")
        val uuid = plain.podcasts.first { it.title == "컬투쇼" }.uuid
        assertFalse(plain.podcasts.first { it.uuid == uuid }.starred)

        val starred = plain.toggleStarred(uuid)
        assertTrue(starred.podcast(uuid)!!.starred)

        val unstarred = starred.toggleStarred(uuid)
        assertFalse(unstarred.podcast(uuid)!!.starred)
    }

    @Test
    fun theFavouritesComeFirst() {
        val library = library("컬투쇼", "The Daily", "Radiolab")
        val daily = library.podcasts.first { it.title == "The Daily" }.uuid

        val starred = library.toggleStarred(daily)

        // the same three subscriptions, the starred one moved to the front
        assertEquals(listOf("The Daily", "컬투쇼", "Radiolab"), titles(starred))
        assertEquals(listOf("The Daily"), starred.favorites().map { it.title })
    }

    @Test
    fun aSecondFavouriteJoinsTheFrontWithoutLosingTheFirst() {
        val library = library("컬투쇼", "The Daily", "Radiolab")
        val ctu = library.podcasts.first { it.title == "컬투쇼" }.uuid
        val radiolab = library.podcasts.first { it.title == "Radiolab" }.uuid

        val starred = library.toggleStarred(ctu).toggleStarred(radiolab)

        // an earlier favourite keeps its place; the new one joins it at the front
        assertEquals(listOf("컬투쇼", "Radiolab", "The Daily"), titles(starred))
        assertEquals(listOf("컬투쇼", "Radiolab"), starred.favorites().map { it.title })
    }

    @Test
    fun anUnknownUuidChangesNothing() {
        val library = library("컬투쇼")
        val unchanged = library.toggleStarred("no-such-podcast")

        // the very same library comes back, so the caller can skip writing a file
        assertTrue(unchanged === library)
    }

    @Test
    fun theToggleDoesNotTouchTheOriginalLibrary() {
        val library = library("컬투쇼")
        val uuid = library.podcasts.single().uuid

        library.toggleStarred(uuid)

        assertFalse(library.podcasts.single().starred)
    }

    @Test
    fun theFavouritesListFollowsTheSearchTerm() {
        val plain = library("컬투쇼", "The Daily", "Radiolab")
        val ctu = plain.podcasts.first { it.title == "컬투쇼" }.uuid
        val radiolab = plain.podcasts.first { it.title == "Radiolab" }.uuid
        val starred = plain.toggleStarred(ctu).toggleStarred(radiolab)

        // the chip's list on its own
        assertEquals(listOf("컬투쇼", "Radiolab"), starred.favorites().map { it.title })
        // and with the search field over it: the term searches inside the favourites
        assertEquals(listOf("Radiolab"), PodcastListSearch.filter(starred.favorites(), "radio").map { it.title })
        assertEquals(emptyList<String>(), PodcastListSearch.filter(starred.favorites(), "daily").map { it.title })
    }
}
