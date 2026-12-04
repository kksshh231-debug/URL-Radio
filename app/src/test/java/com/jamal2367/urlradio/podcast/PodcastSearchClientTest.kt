/*
 * PodcastSearchClientTest.kt
 * JVM tests for the podcast name search: the address it asks, and the catalogue answer it reads
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastSearchClientTest {

    /* The shape iTunes documents: resultCount, then results of collections with a feedUrl. */
    private val sampleAnswer = """
        {
          "resultCount": 3,
          "results": [
            {
              "wrapperType": "track",
              "kind": "podcast",
              "collectionName": "김어준의 겸손은힘들다 뉴스공장",
              "artistName": "김어준",
              "feedUrl": "https://rss.donga.com/newsroom.xml",
              "artworkUrl100": "https://is1.mzstatic.com/image/thumb/100x100bb.jpg",
              "artworkUrl60": "https://is1.mzstatic.com/image/thumb/60x60bb.jpg",
              "primaryGenreName": "뉴스",
              "trackCount": 812
            },
            {
              "collectionName": "컬투쇼",
              "artistName": "SBS",
              "feedUrl": "https://podcast.sbs.co.kr/cultwo.xml",
              "artworkUrl100": "https://is2.mzstatic.com/image/thumb/cultwo100bb.jpg",
              "primaryGenreName": "코미디"
            },
            {
              "collectionName": "컬투쇼 다시듣기",
              "artistName": "SBS",
              "feedUrl": "https://podcast.sbs.co.kr/cultwo.xml",
              "artworkUrl100": "https://is2.mzstatic.com/image/thumb/cultwo100bb.jpg",
              "primaryGenreName": "코미디"
            }
          ]
        }
    """.trimIndent()

    @Test
    fun searchUrlCarriesTheCatalogueQueryAndAnEncodedTerm() {
        assertEquals(
            "https://itunes.apple.com/search?country=kr&media=podcast&limit=25&term=%EA%B2%BD%EC%A0%9C",
            PodcastSearchClient.searchUrl("경제"),
        )
        // the same address a browser would open: spaces as +, padding trimmed
        assertEquals(
            "https://itunes.apple.com/search?country=kr&media=podcast&limit=25&term=%EC%BB%AC%ED%88%AC+%EC%87%BC",
            PodcastSearchClient.searchUrl("  컬투 쇼 "),
        )
    }

    @Test
    fun readsTheFieldsTheListShows() {
        val results = PodcastSearchClient.parse(sampleAnswer)

        assertEquals(2, results.size)
        val first = results.first()
        assertEquals("김어준의 겸손은힘들다 뉴스공장", first.title)
        assertEquals("김어준", first.artist)
        assertEquals("https://rss.donga.com/newsroom.xml", first.feedUrl)
        assertEquals("https://is1.mzstatic.com/image/thumb/100x100bb.jpg", first.artworkUrl)
        assertEquals("뉴스", first.genre)
    }

    @Test
    fun aShowListedTwiceIsKeptOnce() {
        val results = PodcastSearchClient.parse(sampleAnswer)
        // both entries point at the same feed - one subscription, one row
        assertEquals(1, results.count { it.feedUrl == "https://podcast.sbs.co.kr/cultwo.xml" })
        assertEquals("컬투쇼", results.first { it.feedUrl.endsWith("cultwo.xml") }.title)
    }

    @Test
    fun resultsWithoutAFeedUrlAreDropped() {
        val answer = """
            {
              "resultCount": 4,
              "results": [
                {"collectionName": "주소 없음", "artistName": "A"},
                {"collectionName": "빈 주소", "artistName": "B", "feedUrl": "   "},
                {"collectionName": "널 주소", "artistName": "C", "feedUrl": null},
                {"collectionName": "ftp 주소", "artistName": "D", "feedUrl": "ftp://example.org/feed.xml"},
                {"collectionName": "멀쩡한 방송", "artistName": "E", "feedUrl": "https://example.org/ok.xml"}
              ]
            }
        """.trimIndent()

        val results = PodcastSearchClient.parse(answer)

        assertEquals(1, results.size)
        assertEquals("멀쩡한 방송", results.single().title)
    }

    @Test
    fun fallsBackToSmallerArtworkAndOtherNames() {
        val answer = """
            {
              "resultCount": 1,
              "results": [
                {
                  "artistName": "KBS",
                  "trackName": "KBS 라디오 다시듣기",
                  "feedUrl": "https://example.org/kbs.xml",
                  "artworkUrl60": "https://example.org/60x60bb.jpg"
                }
              ]
            }
        """.trimIndent()

        val result = PodcastSearchClient.parse(answer).single()

        assertEquals("KBS 라디오 다시듣기", result.title)
        assertEquals("https://example.org/60x60bb.jpg", result.artworkUrl)
        // the catalogue has no genre for this one; the row simply leaves the line out
        assertEquals("", result.genre)
    }

    @Test
    fun aResultWithNoNameAtAllFallsBackToItsAddress() {
        val answer = """
            {"results": [{"feedUrl": "https://example.org/noname.xml"}]}
        """.trimIndent()

        val result = PodcastSearchClient.parse(answer).single()

        assertEquals("https://example.org/noname.xml", result.title)
    }

    @Test
    fun aSearchThatFoundNothingIsAnEmptyList() {
        assertTrue(PodcastSearchClient.parse("{\"resultCount\": 0, \"results\": []}").isEmpty())
        // an answer that leaves the array out entirely is still an answer
        assertTrue(PodcastSearchClient.parse("{\"resultCount\": 0}").isEmpty())
    }

    @Test
    fun anAnswerThatIsNotJsonIsReported() {
        // a captive portal's web page, or an HTML error page, looks nothing like this
        assertThrows(PodcastSearchClient.SearchProblem::class.java) {
            PodcastSearchClient.parse("<html><body>로그인이 필요합니다</body></html>")
        }
        assertThrows(PodcastSearchClient.SearchProblem::class.java) {
            PodcastSearchClient.parse("[1, 2, 3]")
        }
    }

    @Test
    fun oneFeedWrittenTwoWaysHasOneKey() {
        assertEquals(
            PodcastSearchClient.feedKey("https://Podcast.SBS.co.kr/cultwo.xml/"),
            PodcastSearchClient.feedKey(" https://podcast.sbs.co.kr/cultwo.xml "),
        )
    }
}
