package com.jamal2367.urlradio.helpers

import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicIntegerArray

/**
 * The rule that keeps a playlist's 150 logos from being asked for at the same moment, and the
 * one retry a missing logo gets - both are plain Kotlin, so they are checked here rather than
 * by installing the app and counting pictures.
 */
class ImageDownloadPlanTest {

    @Test
    fun addressesKeepsOnlyHttpOnes() {
        val given = listOf(
            " https://cdn.inlive.co.kr/a.png ",
            "",
            "ftp://example.org/b.png",
            "https://cdn.inlive.co.kr/a.png",
            "http://example.org/c.png",
        )
        assertEquals(
            listOf("https://cdn.inlive.co.kr/a.png", "http://example.org/c.png"),
            ImageDownloadPlan.addresses(given),
        )
    }

    @Test
    fun runNeverHasMoreThanTheGateAllowsInFlight() = runBlocking {
        val inFlight = AtomicInteger(0)
        val highest = AtomicInteger(0)
        val addresses = (1..12).map { "https://example.org/$it.png" }
        val outcome = ImageDownloadPlan.run(addresses, Semaphore(3)) { _ ->
            val now = inFlight.incrementAndGet()
            highest.updateAndGet { highestValue -> maxOf(highestValue, now) }
            delay(10)
            inFlight.decrementAndGet()
            true
        }
        assertEquals(12, outcome.requested)
        assertEquals(12, outcome.succeeded)
        assertTrue("expected at most 3 at once, saw ${highest.get()}", highest.get() <= 3)
    }

    @Test
    fun runTriesAFailureOnceMore() = runBlocking {
        val attempts = AtomicIntegerArray(1)
        val outcome = ImageDownloadPlan.run(listOf("https://example.org/flaky.png"), Semaphore(1)) { _ ->
            attempts.incrementAndGet(0) > 1
        }
        assertEquals(1, outcome.succeeded)
        assertEquals(2, attempts.get(0))
    }

    @Test
    fun runReportsWhatIsStillMissingAfterTheRetry() = runBlocking {
        val attempts = AtomicInteger(0)
        val outcome = ImageDownloadPlan.run(
            listOf("https://example.org/gone.png"),
            Semaphore(1),
            retryDelayMs = 1L,
        ) { _ ->
            attempts.incrementAndGet()
            false
        }
        assertEquals(0, outcome.succeeded)
        assertEquals(listOf("https://example.org/gone.png"), outcome.failed)
        assertEquals(2, attempts.get())
        assertFalse(outcome.isComplete)
    }

    @Test
    fun oneThrowingAddressCostsOnlyThatAddress() = runBlocking {
        val outcome = ImageDownloadPlan.run(
            listOf("https://example.org/boom.png", "https://example.org/ok.png"),
            Semaphore(2),
            retryDelayMs = 1L,
        ) { address ->
            if (address.endsWith("boom.png")) throw IllegalStateException("no answer") else true
        }
        assertEquals(1, outcome.succeeded)
        assertEquals(listOf("https://example.org/boom.png"), outcome.failed)
    }
}
