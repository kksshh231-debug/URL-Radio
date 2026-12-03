/*
 * PodcastProgressTest.kt
 * JVM tests for what counts as finished, where an episode resumes, and what gets stored.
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

class PodcastProgressTest {

    private val hour = 3_600_000L

    @Test
    fun finishedNearTheEnd() {
        assertTrue(PodcastProgressRules.isCompleted(positionMs = hour * 96 / 100, durationMs = hour))
        assertTrue(PodcastProgressRules.isCompleted(positionMs = hour - 20_000L, durationMs = hour))
        assertFalse(PodcastProgressRules.isCompleted(positionMs = hour / 2, durationMs = hour))
        // barely started is never finished, however short the file
        assertFalse(PodcastProgressRules.isCompleted(positionMs = 2_000L, durationMs = 4_000L))
    }

    @Test
    fun unknownLengthIsNeverFinished() {
        assertFalse(PodcastProgressRules.isCompleted(positionMs = 10_000_000L, durationMs = 0L))
        assertFalse(PodcastProgressRules.isCompleted(positionMs = 0L, durationMs = 0L))
    }

    @Test
    fun resumeSkipsTheBeginning() {
        assertEquals(0L, PodcastProgressRules.resumePositionMs(null))
        // a few seconds in is not worth resuming
        assertEquals(0L, PodcastProgressRules.resumePositionMs(progress(3_000L, hour)))
        assertEquals(600_000L, PodcastProgressRules.resumePositionMs(progress(600_000L, hour)))
    }

    @Test
    fun finishedEpisodeStartsOver() {
        val played = EpisodeProgress(episodeId = "a", positionMs = hour, durationMs = hour, completed = true)
        assertEquals(0L, PodcastProgressRules.resumePositionMs(played))
    }

    @Test
    fun resumeNeverGoesPastTheEnd() {
        val nearlyDone = EpisodeProgress(episodeId = "a", positionMs = hour + 5_000L, durationMs = hour)
        assertTrue(PodcastProgressRules.resumePositionMs(nearlyDone) < hour)
    }

    @Test
    fun pausingAtTheEndStaysFinished() {
        val finished = progress(hour, hour, completed = true)
        val stored = PodcastProgressRules.updatedProgress(
            episodeId = "a",
            positionMs = hour - 2_000L,
            durationMs = hour,
            previous = finished,
            now = 1L,
        )
        assertTrue(stored.completed)
        assertEquals(hour, stored.positionMs)
    }

    @Test
    fun startingOverClearsFinished() {
        val finished = progress(hour, hour, completed = true)
        val stored = PodcastProgressRules.updatedProgress(
            episodeId = "a",
            positionMs = 4_000L,
            durationMs = hour,
            previous = finished,
            now = 2L,
        )
        assertFalse(stored.completed)
        assertEquals(4_000L, stored.positionMs)
    }

    @Test
    fun reachingTheEndMarksFinished() {
        val stored = PodcastProgressRules.updatedProgress(
            episodeId = "a",
            positionMs = hour,
            durationMs = hour,
            previous = progress(hour / 3, hour),
            now = 3L,
        )
        assertTrue(stored.completed)
        assertEquals(hour, stored.durationMs)
        assertEquals(hour, stored.positionMs)
    }

    @Test
    fun keepsTheKnownLengthWhenThePlayerReportsNone() {
        val previous = progress(600_000L, hour)
        val stored = PodcastProgressRules.updatedProgress(
            episodeId = "a",
            positionMs = 700_000L,
            durationMs = 0L,
            previous = previous,
            now = 4L,
        )
        assertEquals(hour, stored.durationMs)
        assertEquals(700_000L, stored.positionMs)
        assertEquals(4L, stored.updatedAt)
    }

    @Test
    fun fractionAndRemaining() {
        assertEquals(0f, PodcastProgressRules.fraction(null), 0.0001f)
        assertEquals(0.5f, PodcastProgressRules.fraction(progress(hour / 2, hour)), 0.0001f)
        assertEquals(hour / 2, PodcastProgressRules.remainingMs(progress(hour / 2, hour)))
        // nothing left to show for a finished episode
        assertEquals(0L, PodcastProgressRules.remainingMs(progress(hour, hour, completed = true)))
        // a position past the length does not overflow the bar
        assertEquals(1f, PodcastProgressRules.fraction(progress(hour * 2, hour)), 0.0001f)
    }

    private fun progress(
        positionMs: Long,
        durationMs: Long,
        completed: Boolean = false,
    ): EpisodeProgress = EpisodeProgress(
        episodeId = "a",
        positionMs = positionMs,
        durationMs = durationMs,
        completed = completed,
        updatedAt = 0L,
    )
}
