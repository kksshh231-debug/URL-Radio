/*
 * PodcastLibraryStageTest.kt
 * JVM tests for what the library screen shows while podcasts.json is being read
 *
 * The bug these hold down: on a fresh start the screen drew its empty state ("no podcasts
 * subscribed") for a moment before the subscriptions arrived. The empty state may only be
 * the answer once the first read is over; until then the screen waits with its spinner.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class PodcastLibraryStageTest {

    @Test
    fun beforeTheFirstReadAnEmptyLibraryWaitsWithTheSpinner() {
        assertEquals(
            PodcastLibraryStage.Loading,
            podcastLibraryStage(podcastCount = 0, libraryLoaded = false),
        )
    }

    @Test
    fun theEmptyStateIsOnlyShownOnceTheReadIsOver() {
        assertEquals(
            PodcastLibraryStage.Empty,
            podcastLibraryStage(podcastCount = 0, libraryLoaded = true),
        )
    }

    @Test
    fun subscriptionsShowAsSoonAsTheyAreKnown() {
        assertEquals(
            PodcastLibraryStage.Content,
            podcastLibraryStage(podcastCount = 3, libraryLoaded = true),
        )
        // the flag is about the first read, not a gate on the list itself
        assertEquals(
            PodcastLibraryStage.Content,
            podcastLibraryStage(podcastCount = 3, libraryLoaded = false),
        )
    }

    @Test
    fun nothingEverFlashesTheEmptyStateBeforeTheReadEnds() {
        for (count in 0..3) {
            assertNotEquals(
                PodcastLibraryStage.Empty,
                podcastLibraryStage(podcastCount = count, libraryLoaded = false),
            )
        }
    }
}
