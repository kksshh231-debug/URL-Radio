/*
 * OpmlHelperTest.kt
 * JVM tests for reading an OPML subscription list: folders, entities, duplicates, and the
 * files that are not OPML at all.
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

class OpmlHelperTest {

    private val flat = """
        <?xml version="1.0" encoding="UTF-8"?>
        <opml version="2.0">
          <head><title>구독 목록</title></head>
          <body>
            <outline type="rss" text="손에 잡히는 경제" title="손에 잡히는 경제"
                     xmlUrl="https://minicast.imbc.com/PodCast/pod.aspx?code=1000671100000100000"
                     htmlUrl="https://podcasts.apple.com/kr/podcast/id437788220"/>
            <outline type="rss" text="여둘톡" title="여둘톡"
                     xmlUrl="https://anchor.fm/s/91abdd94/podcast/rss"/>
          </body>
        </opml>
    """.trimIndent()

    private val nested = """
        <?xml version="1.0" encoding="UTF-8"?>
        <opml version="1.0">
          <head><title>구독 목록</title></head>
          <body>
            <outline text="뉴스">
              <outline text="데일리">
                <outline type="rss" text="김종배의 시선집중"
                         xmlUrl="https://minicast.imbc.com/PodCast/pod.aspx?code=1000674100000100000"/>
              </outline>
              <outline type="rss" text="JTBC 뉴스룸"
                       xmlUrl="https://news-ex.jtbc.co.kr/v1/audio/podcast/NG10000002"/>
            </outline>
            <outline text="코미디">
              <outline type="rss" text="웃음 &amp; 수다"
                       xmlUrl="https://example.org/feed.xml?a=1&amp;b=2"/>
            </outline>
            <outline type="rss" text="맨 위 피드" xmlUrl="https://example.org/top.xml"/>
          </body>
        </opml>
    """.trimIndent()

    @Test
    fun readsFeedsFromBody() {
        val parsed = OpmlHelper.parse(flat)

        assertEquals(2, parsed.feeds.size)
        assertEquals(0, parsed.duplicates)
        val first = parsed.feeds[0]
        assertEquals("손에 잡히는 경제", first.title)
        assertEquals(
            "https://minicast.imbc.com/PodCast/pod.aspx?code=1000671100000100000",
            first.xmlUrl,
        )
        assertEquals("https://podcasts.apple.com/kr/podcast/id437788220", first.htmlUrl)
        // filed directly in the body, so no folder
        assertEquals("", first.category)
    }

    @Test
    fun walksNestedFoldersAndKeepsThePath() {
        val parsed = OpmlHelper.parse(nested)

        assertEquals(4, parsed.feeds.size)
        assertEquals(
            "뉴스 / 데일리",
            parsed.feeds.first { it.title == "김종배의 시선집중" }.category,
        )
        assertEquals("뉴스", parsed.feeds.first { it.title == "JTBC 뉴스룸" }.category)
        assertEquals("코미디", parsed.feeds.first { it.title == "웃음 & 수다" }.category)
        assertEquals("", parsed.feeds.first { it.title == "맨 위 피드" }.category)
    }

    @Test
    fun resolvesEntitiesInTitlesAndAddresses() {
        val feed = OpmlHelper.parse(nested).feeds.first { it.title.startsWith("웃음") }

        assertEquals("웃음 & 수다", feed.title)
        assertEquals("https://example.org/feed.xml?a=1&b=2", feed.xmlUrl)
    }

    @Test
    fun keepsOneEntryPerAddressAndCountsTheRest() {
        val repeated = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <body>
                <outline text="A" xmlUrl="https://example.org/feed.xml"/>
                <outline text="A again" xmlUrl="https://example.org/feed.xml"/>
                <outline text="A slash" xmlUrl="https://Example.org/feed.xml/"/>
                <outline text="B" xmlUrl="https://example.org/other.xml"/>
              </body>
            </opml>
        """.trimIndent()

        val parsed = OpmlHelper.parse(repeated)

        assertEquals(2, parsed.feeds.size)
        assertEquals(2, parsed.duplicates)
        assertEquals("A", parsed.feeds.single { it.xmlUrl.contains("feed.xml") }.title)
    }

    @Test
    fun fallsBackToTextAndThenAddressForTheName() {
        val file = """
            <opml version="2.0"><body>
              <outline text="이름은 text 에만" xmlUrl="https://example.org/a.xml"/>
              <outline xmlUrl="https://example.org/b.xml"/>
            </body></opml>
        """.trimIndent()

        val feeds = OpmlHelper.parse(file).feeds
        assertEquals("이름은 text 에만", feeds[0].title)
        // nothing to call it: the address stands in rather than an empty row
        assertEquals("https://example.org/b.xml", feeds[1].title)
    }

    @Test
    fun ignoresOutlinesWithoutAFeedAddress() {
        val stations = """
            <opml version="2.0"><body>
              <outline type="link" text="어떤 라디오" url="https://example.org/stream.mp3"/>
              <outline type="rss" text="빈 주소" xmlUrl=""/>
            </body></opml>
        """.trimIndent()

        val problem = assertThrows(OpmlHelper.OpmlProblem::class.java) {
            OpmlHelper.parse(stations)
        }
        assertEquals(OpmlHelper.Problem.NO_FEEDS, problem.problem)
    }

    @Test
    fun brokenXmlIsReported() {
        val problem = assertThrows(OpmlHelper.OpmlProblem::class.java) {
            OpmlHelper.parse("<html><body>not a subscription list")
        }
        assertEquals(OpmlHelper.Problem.NOT_XML, problem.problem)
    }

    @Test
    fun xmlThatIsNotOpmlIsReported() {
        val problem = assertThrows(OpmlHelper.OpmlProblem::class.java) {
            OpmlHelper.parse("<rss version=\"2.0\"><channel><title>x</title></channel></rss>")
        }
        assertEquals(OpmlHelper.Problem.NOT_OPML, problem.problem)
    }

    @Test
    fun emptyFileIsReported() {
        val problem = assertThrows(OpmlHelper.OpmlProblem::class.java) {
            OpmlHelper.parse("   \n  ")
        }
        assertEquals(OpmlHelper.Problem.NOT_XML, problem.problem)
    }

    @Test
    fun readsUtf8BytesWithByteOrderMark() {
        val bytes = "\uFEFF$flat".toByteArray(Charsets.UTF_8)

        val parsed = OpmlHelper.parseBytes(bytes)

        assertEquals(2, parsed.feeds.size)
        assertEquals("손에 잡히는 경제", parsed.feeds[0].title)
    }

    @Test
    fun readsTheKoreanChartList() {
        val stream = javaClass.classLoader!!.getResourceAsStream("korean_popular_podcasts_284.opml")
        val bytes = stream.use { it!!.readBytes() }

        val parsed = OpmlHelper.parseBytes(bytes)

        assertEquals(284, parsed.feeds.size)
        assertEquals(0, parsed.duplicates)
        assertEquals(284, parsed.feeds.map { it.xmlUrl.lowercase() }.toSet().size)
        assertTrue(parsed.feeds.all { it.xmlUrl.startsWith("http") })
        assertTrue(parsed.feeds.all { it.title.isNotBlank() })
        // every entry sits in one of the genre folders
        assertTrue(parsed.feeds.all { it.category.isNotEmpty() })
        assertEquals("뉴스", parsed.feeds.first().category)
        assertEquals(
            "비즈니스",
            parsed.feeds.first { it.title == "손에 잡히는 경제" }.category,
        )
    }
}
