/*
 * ImageDownloadPlan.kt
 * How many station images are asked for at once, and what happens when one does not come
 *
 * A playlist of 150 stations used to hand every one of its logos to DownloadManager in the
 * same loop - and the logos of one host (cdn.inlive.co.kr) came back with more than half of
 * them missing. The plan below is the rule that replaced it: a few at a time, one more try
 * for whatever failed, and a count at the end worth telling the listener about.
 *
 * Plain Kotlin, no Android: the limits and the retry are unit-tested on the JVM
 * (app/src/test/.../ImageDownloadPlanTest.kt).
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

object ImageDownloadPlan {

    /** How many images the app asks a host for at the same time. */
    const val Concurrency: Int = 4

    /** A failed image is asked for once more before it is written off. */
    const val Attempts: Int = 2

    /** How long to wait before that second try - a host that just refused is not ready yet. */
    const val RetryDelayMs: Long = 1_500L

    /** What one run came to; [failed] holds the addresses that are still missing afterwards. */
    data class Outcome(
        val requested: Int,
        val succeeded: Int,
        val failed: List<String>,
    ) {
        val isComplete: Boolean get() = failed.isEmpty()
    }

    /**
     * The addresses worth asking for: trimmed, http(s) only, empty ones dropped, each address
     * once and in the order it was given. Stations sharing a logo share the one download, and
     * CollectionHelper sets the image on all of them.
     */
    fun addresses(raw: List<String>): List<String> {
        val seen = LinkedHashSet<String>()
        raw.forEach { address ->
            val trimmed: String = address.trim()
            val supported: Boolean = trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            if (supported) seen.add(trimmed)
        }
        return seen.toList()
    }

    /**
     * Runs [fetch] over [addresses] with at most [gate]'s permits in flight, giving an address
     * that failed one more try after [retryDelayMs].
     *
     * The gate is passed in rather than made here so that several runs share one limit: an
     * import fetches its logos one call at a time while the settings screen refreshes all of
     * them, and the two together must still not flood the host.
     */
    suspend fun run(
        addresses: List<String>,
        gate: Semaphore,
        attempts: Int = Attempts,
        retryDelayMs: Long = RetryDelayMs,
        fetch: suspend (String) -> Boolean,
    ): Outcome = coroutineScope {
        val unique: List<String> = addresses(addresses)
        if (unique.isEmpty()) return@coroutineScope Outcome(0, 0, emptyList())
        val results: List<Pair<String, Boolean>> = unique.map { address ->
            async {
                gate.withPermit {
                    var delivered = false
                    var attempt = 0
                    while (!delivered && attempt < attempts) {
                        if (attempt > 0 && retryDelayMs > 0L) delay(retryDelayMs)
                        // one address that throws costs that address, not the run
                        delivered = runCatching { fetch(address) }.getOrDefault(false)
                        attempt++
                    }
                    address to delivered
                }
            }
        }.awaitAll()
        val failed: List<String> = results.filterNot { it.second }.map { it.first }
        Outcome(unique.size, unique.size - failed.size, failed)
    }
}
