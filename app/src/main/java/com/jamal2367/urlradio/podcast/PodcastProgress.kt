/*
 * PodcastProgress.kt
 * Where a podcast episode was left off, and what that means
 *
 * Kept apart from anything Android, so the rules that decide "finished" and "resume from
 * here" are the ones the JVM unit tests run - see PodcastProgressTest.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.google.gson.annotations.Expose

/** How far into an episode the listener got. */
data class EpisodeProgress(
    @Expose var episodeId: String = String(),
    @Expose var positionMs: Long = 0L,
    /** The length the player reported; 0 while the feed's own length is all there is. */
    @Expose var durationMs: Long = 0L,
    @Expose var completed: Boolean = false,
    /** When this was last written, in epoch milliseconds. */
    @Expose var updatedAt: Long = 0L,
) {

    fun fraction(): Float = PodcastProgressRules.fraction(this)

    fun remainingMs(): Long = PodcastProgressRules.remainingMs(this)
}

object PodcastProgressRules {

    /** Past this much of an episode counts as finished - feeds and encoders are rarely exact. */
    const val COMPLETE_FRACTION: Double = 0.95

    /** Within this of the end also counts as finished, however long the episode is. */
    const val COMPLETE_REMAINING_MS: Long = 30_000L

    /** Below this it is not worth resuming: the listener barely started. */
    const val MIN_RESUME_MS: Long = 5_000L

    /** A restart from this early replays an episode that had been marked finished. */
    private const val RESTART_FRACTION: Double = 0.05

    /**
     * Whether [positionMs] of an episode lasting [durationMs] means the listener reached the
     * end. Without a known length (a live-ish file, a feed that said nothing) it never does:
     * guessing here would bury an episode that is only half done.
     */
    fun isCompleted(positionMs: Long, durationMs: Long): Boolean {
        if (durationMs <= 0L) return false
        if (positionMs < MIN_RESUME_MS) return false
        if (positionMs.toDouble() >= durationMs * COMPLETE_FRACTION) return true
        return durationMs - positionMs <= COMPLETE_REMAINING_MS
    }

    /** Where playback of this episode starts: the saved spot, or the beginning. */
    fun resumePositionMs(progress: EpisodeProgress?): Long {
        if (progress == null) return 0L
        if (progress.completed) return 0L
        if (progress.positionMs < MIN_RESUME_MS) return 0L
        // never hand the player a position past the end, which some encoders choke on
        val end: Long = progress.durationMs.takeIf { it > 0L }?.let { (it - 1_000L).coerceAtLeast(0L) }
            ?: return progress.positionMs
        return progress.positionMs.coerceAtMost(end)
    }

    /** 0..1 for the progress bar, 0 when nothing is known. */
    fun fraction(progress: EpisodeProgress?): Float {
        if (progress == null || progress.durationMs <= 0L) return 0f
        return (progress.positionMs.toDouble() / progress.durationMs.toDouble())
            .coerceIn(0.0, 1.0).toFloat()
    }

    /** What is left, or 0 when the length is unknown or the episode is finished. */
    fun remainingMs(progress: EpisodeProgress?): Long {
        if (progress == null || progress.durationMs <= 0L || progress.completed) return 0L
        return (progress.durationMs - progress.positionMs).coerceAtLeast(0L)
    }

    /**
     * The record to store for a player that just reported [positionMs].
     *
     * A finished episode stays finished - pausing right at the end must not un-finish it -
     * unless playback has clearly started over from the top, which is how someone re-listens
     * to an episode they had already heard.
     */
    fun updatedProgress(
        episodeId: String,
        positionMs: Long,
        durationMs: Long,
        previous: EpisodeProgress?,
        now: Long,
    ): EpisodeProgress {
        val position: Long = positionMs.coerceAtLeast(0L)
        val duration: Long = when {
            durationMs > 0L -> durationMs
            previous != null && previous.durationMs > 0L -> previous.durationMs
            else -> 0L
        }
        val restarted: Boolean = previous != null && previous.completed &&
            position.toDouble() < duration.coerceAtLeast(1L) * RESTART_FRACTION
        val completed: Boolean = when {
            restarted -> false
            isCompleted(position, duration) -> true
            previous?.completed == true -> true
            else -> false
        }
        return EpisodeProgress(
            episodeId = episodeId,
            positionMs = if (completed && duration > 0L) duration else position,
            durationMs = duration,
            completed = completed,
            updatedAt = now,
        )
    }
}
