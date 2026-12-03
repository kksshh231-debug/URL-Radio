/*
 * PodcastAudioAddressTest.kt
 * JVM tests for the address an episode is played from: what is cleaned out of it, which
 * hosts are upgraded to https, and in what order the forms are tried.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastAudioAddressTest {

    /* The address exactly as the SBS feed of 컬투쇼 레전드 사연 writes it */
    private val sbsAddress =
        "http://podcastdown.sbs.co.kr/powerfm/2026/12/261130-01-1796083815452.mp3" +
            "?vod_id=V0000364436&podcast_id=P0000001004"

    @Test
    fun cleanDecodesEscapedAmpersand() {
        val raw = "http://cdn.example.org/ep1.mp3?vod_id=1&amp;podcast_id=2"
        assertEquals("http://cdn.example.org/ep1.mp3?vod_id=1&podcast_id=2", PodcastAudioAddress.clean(raw))
    }

    @Test
    fun cleanDecodesEntitiesThatWereEscapedTwice() {
        val raw = "http://cdn.example.org/ep1.mp3?a=1&amp;amp;b=2"
        assertEquals("http://cdn.example.org/ep1.mp3?a=1&b=2", PodcastAudioAddress.clean(raw))
    }

    @Test
    fun cleanLeavesAnOrdinaryQueryStringAlone() {
        assertEquals(sbsAddress, PodcastAudioAddress.clean(sbsAddress))
    }

    @Test
    fun cleanStripsPaddingAndQuotes() {
        val raw = "  \"http://cdn.example.org/ep1.mp3\"  "
        assertEquals("http://cdn.example.org/ep1.mp3", PodcastAudioAddress.clean(raw))
        assertEquals("http://cdn.example.org/ep1.mp3", PodcastAudioAddress.clean("\uFEFFhttp://cdn.example.org/ep1.mp3\u200B"))
    }

    @Test
    fun cleanKeepsNonAsciiAndEncodedParts() {
        val raw = "http://cdn.example.org/%ED%95%9C%EA%B8%80.mp3?t=%EA%B0%80"
        assertEquals(raw, PodcastAudioAddress.clean(raw))
    }

    @Test
    fun httpsFirstUpgradesTheSbsAddress() {
        assertEquals(
            "https://podcastdown.sbs.co.kr/powerfm/2026/12/261130-01-1796083815452.mp3" +
                "?vod_id=V0000364436&podcast_id=P0000001004",
            PodcastAudioAddress.httpsFirst(sbsAddress)
        )
    }

    @Test
    fun httpsFirstDropsACleartextPort() {
        assertEquals(
            "https://cdn.example.org/ep1.mp3?a=1",
            PodcastAudioAddress.httpsFirst("http://cdn.example.org:80/ep1.mp3?a=1")
        )
        // another port belongs to the server and is kept
        assertEquals(
            "https://cdn.example.org:8443/ep1.mp3",
            PodcastAudioAddress.httpsFirst("http://cdn.example.org:8443/ep1.mp3")
        )
    }

    @Test
    fun httpsFirstKeepsAddressesThatCannotServeIt() {
        // a machine on the local network has no certificate the phone trusts
        assertEquals("http://192.168.0.10:8080/radio.mp3", PodcastAudioAddress.httpsFirst("http://192.168.0.10:8080/radio.mp3"))
        assertEquals("http://localhost:8080/ep.mp3", PodcastAudioAddress.httpsFirst("http://localhost:8080/ep.mp3"))
        assertEquals("http://nas/ep.mp3", PodcastAudioAddress.httpsFirst("http://nas/ep.mp3"))
        assertEquals("http://[::1]:8080/ep.mp3", PodcastAudioAddress.httpsFirst("http://[::1]:8080/ep.mp3"))
    }

    @Test
    fun httpsFirstLeavesHttpsAndOtherSchemesAlone() {
        val https = "https://cdn.example.org/ep1.mp3"
        assertEquals(https, PodcastAudioAddress.httpsFirst(https))
        assertEquals("content://media/ep1.mp3", PodcastAudioAddress.httpsFirst("content://media/ep1.mp3"))
        assertEquals("ftp://cdn.example.org/ep1.mp3", PodcastAudioAddress.httpsFirst("ftp://cdn.example.org/ep1.mp3"))
        assertEquals("ep1.mp3", PodcastAudioAddress.httpsFirst("ep1.mp3"))
    }

    @Test
    fun candidatesTryHttpsThenTheFeedAddress() {
        assertEquals(
            listOf(
                "https://podcastdown.sbs.co.kr/powerfm/2026/12/261130-01-1796083815452.mp3" +
                    "?vod_id=V0000364436&podcast_id=P0000001004",
                sbsAddress,
            ),
            PodcastAudioAddress.candidates(sbsAddress)
        )
    }

    @Test
    fun candidatesForAnHttpsAddressAreOne() {
        val https = "https://cdn.example.org/ep1.mp3"
        assertEquals(listOf(https), PodcastAudioAddress.candidates(https))
        // and a host that cannot serve https is not given a second, failing attempt
        val local = "http://192.168.0.10:8080/radio.mp3"
        assertEquals(listOf(local), PodcastAudioAddress.candidates(local))
    }

    @Test
    fun candidatesOfAnEmptyAddressAreEmpty() {
        assertTrue(PodcastAudioAddress.candidates("   ").isEmpty())
    }

    /* The address the feed hands over is cleaned before it is turned into a fallback list */
    @Test
    fun candidatesCleanBeforeUpgrading() {
        val escaped = "http://cdn.example.org/ep1.mp3?a=1&amp;b=2"
        assertEquals(
            listOf("https://cdn.example.org/ep1.mp3?a=1&b=2", "http://cdn.example.org/ep1.mp3?a=1&b=2"),
            PodcastAudioAddress.candidates(escaped)
        )
    }
}
