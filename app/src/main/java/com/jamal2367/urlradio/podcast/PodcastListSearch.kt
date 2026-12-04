/*
 * PodcastListSearch.kt
 * The rule the podcast list's search field filters by: what is typed, against a show's name
 * and its author
 *
 * The station list searched by name and tag; a subscription has a title and the author (or
 * maker) the feed names, so those two are what a search looks at here. It is the same rule as
 * the station list's: every word of the term has to occur somewhere in those two, ignoring
 * case and accents, so "컬투 쇼" finds "컬투쇼" and "cafe" finds "Café".
 *
 * Kept apart from the screen so the rule can be tested without a UI.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import java.text.Normalizer

object PodcastListSearch {

    /**
     * The subscriptions of [podcasts] that the [term] matches, in the order they were given.
     * A blank term matches everything, which is what the list shows with nothing typed.
     */
    fun filter(podcasts: List<Podcast>, term: String): List<Podcast> {
        val words: List<String> = normalize(term).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return podcasts
        return podcasts.filter { podcast -> matches(podcast, words) }
    }

    /* True when a show's name or author holds every word of the term. */
    private fun matches(podcast: Podcast, words: List<String>): Boolean {
        val searchable: String = normalize("${podcast.title} ${podcast.author}")
        return words.all { word -> searchable.contains(word) }
    }

    /* Lowercase and without accents, so "Ö1" is found by "o1" and "Café" by "cafe". */
    private fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
}
