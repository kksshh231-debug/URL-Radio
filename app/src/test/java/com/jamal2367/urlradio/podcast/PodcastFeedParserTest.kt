/*
 * PodcastFeedParserTest.kt
 * JVM tests for reading a podcast feed: the RSS shapes that matter, dates, lengths, and what
 * a refresh does to episodes that are already stored.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastFeedParserTest {

    private val feedUrl = "https://example.org/feed.xml"

    private val sampleFeed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
             xmlns:content="http://purl.org/rss/1.0/modules/content/">
          <channel>
            <title>테스트 팟캐스트</title>
            <link>https://example.org</link>
            <description>&lt;p&gt;A podcast about &amp;amp; things.&lt;/p&gt;</description>
            <itunes:author>김작가</itunes:author>
            <itunes:image href="https://example.org/cover.jpg"/>
            <item>
              <title>첫 번째 에피소드</title>
              <description><![CDATA[<p>요약 <b>본문</b></p>]]></description>
              <pubDate>Tue, 02 Dec 2026 10:00:00 +0900</pubDate>
              <guid isPermaLink="false">ep-001</guid>
              <itunes:duration>1:02:03</itunes:duration>
              <itunes:image href="https://example.org/ep1.jpg"/>
              <enclosure url="https://cdn.example.org/ep1.mp3" length="12345" type="audio/mpeg"/>
            </item>
            <item>
              <title>두 번째 에피소드</title>
              <description>Second one</description>
              <pubDate>Tue, 09 Dec 2026 10:00:00 +0900</pubDate>
              <guid>ep-002</guid>
              <itunes:duration>754</itunes:duration>
              <enclosure url="https://cdn.example.org/ep2.mp3" type="audio/mpeg"/>
            </item>
            <item>
              <title>No enclosure at all</title>
              <guid>ep-broken</guid>
              <description>Nothing to play here</description>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun readsChannelAndEpisodes() {
        val podcast = PodcastFeedParser.parse(sampleFeed, feedUrl)

        assertEquals("테스트 팟캐스트", podcast.title)
        assertEquals("김작가", podcast.author)
        assertEquals("https://example.org/cover.jpg", podcast.imageUrl)
        assertEquals(feedUrl, podcast.feedUrl)
        // HTML out of the description, entities resolved
        assertEquals("A podcast about & things.", podcast.description)
        // newest first
        assertEquals(2, podcast.episodes.size)
        assertEquals("두 번째 에피소드", podcast.episodes[0].title)
        assertEquals("첫 번째 에피소드", podcast.episodes[1].title)
        assertEquals("ep-001", podcast.episodes[1].id)
        assertEquals("https://cdn.example.org/ep1.mp3", podcast.episodes[1].audioUrl)
        assertEquals(3723L, podcast.episodes[1].durationSeconds)
        assertEquals("요약 본문", podcast.episodes[1].description)
        assertEquals("https://example.org/ep1.jpg", podcast.episodes[1].imageUrl)
        // a later item gets the channel cover
        assertEquals("https://example.org/cover.jpg", podcast.episodes[0].imageUrl)
        assertTrue(podcast.episodes[0].publishedDate.time > podcast.episodes[1].publishedDate.time)
    }

    @Test
    fun episodeWithoutAudioAddressIsDropped() {
        val podcast = PodcastFeedParser.parse(sampleFeed, feedUrl)
        assertTrue(podcast.episodes.none { it.id == "ep-broken" })
    }

    @Test
    fun followsRedirectedGuidToAudioAddress() {
        val feed = """
            <rss version="2.0"><channel><title>T</title>
              <item><title>No guid</title>
                <enclosure url="https://cdn.example.org/x.mp3" type="audio/mpeg"/></item>
            </channel></rss>
        """.trimIndent()
        val podcast = PodcastFeedParser.parse(feed, feedUrl)
        assertEquals("https://cdn.example.org/x.mp3", podcast.episodes.single().id)
    }

    @Test
    fun durationFormats() {
        assertEquals(3723L, PodcastFeedParser.parseDurationSeconds("1:02:03"))
        assertEquals(123L, PodcastFeedParser.parseDurationSeconds("02:03"))
        assertEquals(3600L, PodcastFeedParser.parseDurationSeconds("3600"))
        assertEquals(3723L, PodcastFeedParser.parseDurationSeconds("3723.5"))
        assertEquals(0L, PodcastFeedParser.parseDurationSeconds(""))
        assertEquals(0L, PodcastFeedParser.parseDurationSeconds("about an hour"))
    }

    @Test
    fun dateFormats() {
        val offset = PodcastFeedParser.parseRfc822Date("Tue, 02 Dec 2026 10:00:00 +0900")
        val utc = PodcastFeedParser.parseRfc822Date("Tue, 02 Dec 2026 01:00:00 +0000")
        val named = PodcastFeedParser.parseRfc822Date("Tue, 02 Dec 2026 01:00:00 GMT")
        val iso = PodcastFeedParser.parseRfc822Date("2026-12-02T01:00:00Z")
        val isoOffset = PodcastFeedParser.parseRfc822Date("2026-12-02T10:00:00+09:00")

        assertTrue(offset.time > 0L)
        assertEquals(utc.time, offset.time)
        assertEquals(utc.time, named.time)
        assertEquals(utc.time, iso.time)
        assertEquals(utc.time, isoOffset.time)
        // an unreadable date is not guessed at
        assertEquals(0L, PodcastFeedParser.parseRfc822Date("sometime last week").time)
        assertEquals(0L, PodcastFeedParser.parseRfc822Date("").time)
    }

    @Test
    fun refreshKeepsUuidAndArchivedEpisodes() {
        val first = PodcastFeedParser.parse(sampleFeed, feedUrl)

        val shorterFeed = """
            <rss version="2.0"><channel>
              <title>테스트 팟캐스트</title>
              <item>
                <title>세 번째 에피소드</title>
                <pubDate>Tue, 16 Dec 2026 10:00:00 +0900</pubDate>
                <guid>ep-003</guid>
                <enclosure url="https://cdn.example.org/ep3.mp3" type="audio/mpeg"/>
              </item>
            </channel></rss>
        """.trimIndent()
        val refreshed = PodcastFeedParser.parse(shorterFeed, feedUrl, first)

        assertEquals(first.uuid, refreshed.uuid)
        assertEquals(3, refreshed.episodes.size)
        assertEquals("ep-003", refreshed.episodes[0].id)
        // the two episodes the feed no longer lists are still there, oldest last
        assertTrue(refreshed.episodes.any { it.id == "ep-001" })
        assertTrue(refreshed.episodes.any { it.id == "ep-002" })
        // and the length the new, shorter feed omitted is kept from before
        assertEquals(
            3723L,
            refreshed.episodes.first { it.id == "ep-001" }.durationSeconds,
        )
    }

    @Test
    fun refreshKeepsTheFavouriteMark() {
        val first = PodcastFeedParser.parse(sampleFeed, feedUrl)
        first.starred = true

        val refreshed = PodcastFeedParser.parse(sampleFeed, feedUrl, first)

        assertTrue(refreshed.starred)
    }

    @Test
    fun mediaContentAndAudioLinkAreFallbacks() {
        val feed = """
            <rss version="2.0" xmlns:media="http://search.yahoo.com/mrss/"><channel>
              <title>T</title>
              <item><title>media content</title>
                <media:content url="https://cdn.example.org/a.m4a" type="audio/x-m4a"/></item>
              <item><title>link</title><link>https://cdn.example.org/b.mp3</link></item>
            </channel></rss>
        """.trimIndent()
        val episodes = PodcastFeedParser.parse(feed, feedUrl).episodes
        assertTrue(episodes.any { it.audioUrl == "https://cdn.example.org/a.m4a" })
        assertTrue(episodes.any { it.audioUrl == "https://cdn.example.org/b.mp3" })
    }

    @Test
    fun enclosureAddressIsCleanedOfEscapedAmpersandAndPadding() {
        // SBS's podcast feed writes http:// addresses that answer with a redirect to https
        val feed = """
            <rss version="2.0"><channel><title>T</title>
              <item><title>sbs</title>
                <enclosure url=" http://podcastdown.sbs.co.kr/powerfm/2026/12/a.mp3?vod_id=1&amp;podcast_id=2 " type="audio/mpeg"/></item>
            </channel></rss>
        """.trimIndent()
        val episode = PodcastFeedParser.parse(feed, feedUrl).episodes.first()
        assertEquals(
            "http://podcastdown.sbs.co.kr/powerfm/2026/12/a.mp3?vod_id=1&podcast_id=2",
            episode.audioUrl
        )
    }

    @Test
    fun aFeedThatListsItsOldestEpisodeFirstKeepsTheNewestOnes() {
        // XSFM's 그것은 알기 싫다 (1,912 items) runs 2014 at the top to 2026 at the bottom.
        // Cutting the first 500 before sorting kept 2014-2018 and lost every recent episode.
        val items = StringBuilder()
        val dateFormat = java.text.SimpleDateFormat(
            "EEE, dd MMM yyyy HH:mm:ss Z",
            java.util.Locale.ENGLISH,
        )
        val calendar = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply {
            set(2014, java.util.Calendar.JANUARY, 1, 10, 0, 0)
        }
        for (index in 1..600) {
            items.append(
                """
                <item>
                  <title>회차 $index</title>
                  <pubDate>${dateFormat.format(calendar.time)}</pubDate>
                  <guid>ep-$index</guid>
                  <enclosure url="https://cdn.example.org/ep$index.mp3" type="audio/mpeg"/>
                </item>
                """.trimIndent()
            )
            calendar.add(java.util.Calendar.DAY_OF_MONTH, 7)
        }
        val feed = "<rss version=\"2.0\"><channel><title>긴 아카이브</title>$items</channel></rss>"

        val podcast = PodcastFeedParser.parse(feed, feedUrl)

        assertEquals(500, podcast.episodes.size)
        // the newest item the feed lists comes first, and nothing recent was cut off
        assertEquals("ep-600", podcast.episodes.first().id)
        assertEquals("ep-101", podcast.episodes.last().id)
        assertTrue(podcast.episodes.any { it.id == "ep-500" })
        // oldest first in the feed, newest first in the list
        assertTrue(podcast.episodes[0].publishedDate.time > podcast.episodes[1].publishedDate.time)
    }

    @Test
    fun brokenXmlIsReported() {
        val problem = assertThrows(PodcastFeedParser.FeedProblem::class.java) {
            PodcastFeedParser.parse("<html><body>not a feed", "https://example.org")
        }
        assertEquals(PodcastFeedParser.Problem.NOT_XML, problem.problem)
    }

    @Test
    fun xmlThatIsNotAFeedIsReported() {
        val problem = assertThrows(PodcastFeedParser.FeedProblem::class.java) {
            PodcastFeedParser.parse("<root><thing>1</thing></root>", "https://example.org")
        }
        assertEquals(PodcastFeedParser.Problem.NOT_A_FEED, problem.problem)
    }

    @Test
    fun readsKoreanFeedBytesInCp949() {
        val charset = runCatching { java.nio.charset.Charset.forName("x-windows-949") }
            .recoverCatching { java.nio.charset.Charset.forName("EUC-KR") }
            .getOrThrow()
        val xml = """
            <?xml version="1.0" encoding="euc-kr"?>
            <rss version="2.0"><channel><title>한글 피드</title>
              <item><title>첫 회</title><guid>a</guid>
                <enclosure url="https://cdn.example.org/a.mp3" type="audio/mpeg"/></item>
            </channel></rss>
        """.trimIndent()
        val decoded = PodcastFeedParser.decode(xml.toByteArray(charset), "")
        val podcast = PodcastFeedParser.parse(decoded, feedUrl)

        assertEquals("한글 피드", podcast.title)
        assertEquals("첫 회", podcast.episodes.single().title)
        assertNotNull(podcast.episodes.single().id)
    }

    @Test
    fun decodesUtf8AndDropsByteOrderMark() {
        val xml = "\uFEFF<?xml version=\"1.0\" encoding=\"utf-8\"?><rss><channel><title>가나다</title></channel></rss>"
        val decoded = PodcastFeedParser.decode(xml.toByteArray(Charsets.UTF_8), "utf-8")
        assertFalse(decoded.startsWith("\uFEFF"))
        assertEquals("가나다", PodcastFeedParser.parse(decoded, feedUrl).title)
    }

    @Test
    fun plainTextIsCleaned() {
        assertEquals("line one\nline two", PodcastFeedParser.clean("<p>line one</p><p>line <b>two</b></p>"))
        assertEquals("a & b", PodcastFeedParser.clean("a &amp; b"))
        assertEquals("‘quoted’", PodcastFeedParser.clean("&#8216;quoted&#8217;"))
        assertEquals("", PodcastFeedParser.clean(""))
    }
}
