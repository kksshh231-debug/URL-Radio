/*
 * PodcastListSearchTest.kt
 * JVM tests for the podcast list's search rule: a show by its name, a show by whoever makes
 * it, and the terms that match neither.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Test

class PodcastListSearchTest {

    private fun show(title: String, author: String = ""): Podcast =
        Podcast(feedUrl = "https://example.org/${title.hashCode()}.xml", title = title, author = author)

    private val library: List<Podcast> = listOf(
        show("컬투쇼", "SBS"),
        show("Café del Mar", "José Padilla"),
        show("The Daily", "The New York Times"),
        show("Radiolab", ""),
    )

    private fun titlesFor(term: String): List<String> =
        PodcastListSearch.filter(library, term).map { it.title }

    @Test
    fun aBlankTermKeepsEverything() {
        assertEquals(library.map { it.title }, titlesFor("   "))
    }

    @Test
    fun findsAShowByNameIgnoringCase() {
        assertEquals(listOf("The Daily"), titlesFor("daily"))
        assertEquals(listOf("Radiolab"), titlesFor("RADIO"))
    }

    @Test
    fun findsAShowByItsAuthor() {
        assertEquals(listOf("The Daily"), titlesFor("new york"))
        assertEquals(listOf("컬투쇼"), titlesFor("sbs"))
    }

    @Test
    fun ignoresAccentsInTheNameAndTheTerm() {
        assertEquals(listOf("Café del Mar"), titlesFor("cafe"))
        assertEquals(listOf("Café del Mar"), titlesFor("josé"))
        assertEquals(listOf("Café del Mar"), titlesFor("jose"))
    }

    @Test
    fun everyWordHasToMatchAcrossNameAndAuthor() {
        // "컬투" from the name, "sbs" from the author: both in the same show
        assertEquals(listOf("컬투쇼"), titlesFor("컬투 sbs"))
        // one word from one show and the other from another matches nothing
        assertEquals(emptyList<String>(), titlesFor("컬투 radiolab"))
    }

    @Test
    fun aTermThatMatchesNothingLeavesAnEmptyList() {
        assertEquals(emptyList<String>(), titlesFor("경제"))
    }

    @Test
    fun keepsTheOrderOfTheLibrary() {
        assertEquals(listOf("Café del Mar", "The Daily"), titlesFor("e"))
    }
}
