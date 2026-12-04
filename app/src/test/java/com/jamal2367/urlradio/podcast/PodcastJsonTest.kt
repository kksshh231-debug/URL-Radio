/*
 * PodcastJsonTest.kt
 * JVM tests for the stored format: a subscription list and the listening positions survive a
 * write and a read, and a file written by an older build still loads.
 *
 * This is the check that a forgotten @Expose would have failed - Gson writes only what is
 * exposed, and a field that is not would come back as null and take the subscriptions with it.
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
import java.util.Date

class PodcastJsonTest {

    @Test
    fun libraryRoundTrip() {
        val published = Date(1_796_173_200_000L)
        val library = PodcastLibrary(
            mutableListOf(
                Podcast(
                    feedUrl = "https://example.org/feed.xml",
                    title = "테스트 팟캐스트",
                    author = "김작가",
                    description = "설명",
                    imageUrl = "https://example.org/cover.jpg",
                    homepage = "https://example.org",
                    lastUpdated = published,
                    episodes = mutableListOf(
                        PodcastEpisode(
                            id = "ep-001",
                            title = "첫 번째",
                            description = "요약",
                            audioUrl = "https://cdn.example.org/ep1.mp3",
                            pageUrl = "https://example.org/ep1",
                            imageUrl = "https://example.org/ep1.jpg",
                            publishedDate = published,
                            durationSeconds = 3723L,
                            guid = "ep-001",
                        )
                    ),
                )
            )
        )

        val restored = PodcastJson.libraryFromJson(PodcastJson.toJson(library))

        assertEquals(1, restored?.podcasts?.size)
        val podcast = restored!!.podcasts.single()
        assertEquals("테스트 팟캐스트", podcast.title)
        assertEquals("김작가", podcast.author)
        assertEquals("https://example.org/cover.jpg", podcast.imageUrl)
        assertEquals(published.time, podcast.lastUpdated.time)
        assertEquals(1, podcast.episodes.size)
        val episode = podcast.episodes.single()
        assertEquals("ep-001", episode.id)
        assertEquals("첫 번째", episode.title)
        assertEquals("https://cdn.example.org/ep1.mp3", episode.audioUrl)
        assertEquals(published.time, episode.publishedDate.time)
        assertEquals(3723L, episode.durationSeconds)
    }

    @Test
    fun foldersAndTheirSubscriptionsRoundTrip() {
        val folder = com.jamal2367.urlradio.core.Folder(name = "뉴스")
        val library = PodcastLibrary(
            podcasts = mutableListOf(
                Podcast(feedUrl = "https://example.org/a.xml", title = "시선집중", folderId = folder.uuid),
                Podcast(feedUrl = "https://example.org/b.xml", title = "컬투쇼"),
            ),
            folders = mutableListOf(folder),
        )

        val restored = PodcastJson.libraryFromJson(PodcastJson.toJson(library))!!

        assertEquals(1, restored.folders.size)
        assertEquals(folder.uuid, restored.folders.single().uuid)
        assertEquals("뉴스", restored.folders.single().name)
        assertEquals(folder.uuid, restored.podcast(library.podcasts.first().uuid)?.folderId)
        assertEquals("", restored.podcasts.first { it.title == "컬투쇼" }.folderId)
    }

    @Test
    fun aFolderNoLongerInTheLibraryUnfilesItsSubscriptions() {
        // What a hand-edited or half-restored file can look like: a subscription pointing at a
        // folder that is not in the list any more.
        val json = """
            {"podcasts":[{"uuid":"p1","feedUrl":"https://example.org/a.xml","title":"시선집중","folderId":"gone"}],
             "folders":[]}
        """.trimIndent()

        val library = PodcastStore.normalize(PodcastJson.libraryFromJson(json)!!)

        assertEquals("", library.podcasts.single().folderId)
    }

    @Test
    fun aStarredSubscriptionRoundTrips() {
        val library = PodcastLibrary(
            podcasts = mutableListOf(
                Podcast(feedUrl = "https://example.org/a.xml", title = "컬투쇼", starred = true),
                Podcast(feedUrl = "https://example.org/b.xml", title = "The Daily"),
            ),
        )

        val restored = PodcastJson.libraryFromJson(PodcastJson.toJson(library))!!

        assertTrue(restored.podcasts.first { it.title == "컬투쇼" }.starred)
        assertFalse(restored.podcasts.first { it.title == "The Daily" }.starred)
        // what the favourites chip lists after a restart
        assertEquals(listOf("컬투쇼"), restored.favorites().map { it.title })
    }

    @Test
    fun aFileWithoutTheStarFieldLoadsWithNothingStarred() {
        // What an older build (or a hand-edited file) hands over: no starred field at all.
        val json = """
            {"podcasts":[{"feedUrl":"https://example.org/feed.xml","title":"옛날 피드"}]}
        """.trimIndent()

        val library = PodcastStore.normalize(PodcastJson.libraryFromJson(json)!!)

        assertFalse(library.podcasts.single().starred)
        assertEquals(emptyList<Podcast>(), library.favorites())
    }

    @Test
    fun progressRoundTrip() {
        val progress = mapOf(
            "ep-001" to EpisodeProgress(
                episodeId = "ep-001",
                positionMs = 600_000L,
                durationMs = 3_723_000L,
                completed = false,
                updatedAt = 1_796_173_200_000L,
            ),
            "ep-002" to EpisodeProgress(
                episodeId = "ep-002",
                positionMs = 3_723_000L,
                durationMs = 3_723_000L,
                completed = true,
                updatedAt = 1_796_173_300_000L,
            ),
        )

        val restored = PodcastJson.progressFromJson(PodcastJson.progressToJson(progress))

        assertEquals(2, restored?.size)
        assertEquals(600_000L, restored!!["ep-001"]?.positionMs)
        assertEquals(3_723_000L, restored["ep-001"]?.durationMs)
        assertFalse(restored["ep-001"]?.completed ?: true)
        assertTrue(restored["ep-002"]?.completed ?: false)
    }

    @Test
    fun aFileWithoutTheNewFieldsStillLoads() {
        // What an older build (or a hand-edited file) can hand over: no folders equivalent
        // here - no episodes, no image, no dates at all.
        val json = """
            {"podcasts":[{"feedUrl":"https://example.org/feed.xml","title":"옛날 피드"}]}
        """.trimIndent()

        val library = PodcastStore.normalize(PodcastJson.libraryFromJson(json)!!)

        assertEquals(1, library.podcasts.size)
        val podcast = library.podcasts.single()
        assertEquals("옛날 피드", podcast.title)
        assertEquals(0, podcast.episodes.size)
        assertEquals(0L, podcast.lastUpdated.time)
        assertTrue(podcast.uuid.isNotEmpty())
        assertEquals("", podcast.imageUrl)
    }
}
