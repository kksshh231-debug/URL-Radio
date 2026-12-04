/*
 * PodcastFoldersTest.kt
 * JVM tests for the podcast folder rules: making, renaming and deleting a folder, filing a
 * subscription in one, and the folders an OPML file names.
 *
 * These are the same rules the station folders follow, so what a station list does with a
 * folder is what a subscription list does here.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastFoldersTest {

    private fun library(vararg titles: String): PodcastLibrary = PodcastLibrary(
        podcasts = titles.map { title ->
            Podcast(feedUrl = "https://example.org/${title.hashCode()}.xml", title = title)
        }.toMutableList(),
    )

    @Test
    fun addsAFolder() {
        val created = PodcastFolders.addFolder(library("컬투쇼"), "  뉴스  ")

        assertNotNull(created)
        assertEquals(listOf("뉴스"), created!!.folders.map { it.name })
        assertTrue(created.folders.single().uuid.isNotEmpty())
        // the subscriptions are untouched
        assertEquals(1, created.podcasts.size)
    }

    @Test
    fun refusesABlankOrRepeatedName() {
        val withFolder = PodcastFolders.addFolder(library(), "뉴스")!!

        assertNull(PodcastFolders.addFolder(withFolder, "   "))
        // case does not make a second folder of the same name
        assertNull(PodcastFolders.addFolder(withFolder, "뉴스"))
        assertEquals(1, withFolder.folders.size)
    }

    @Test
    fun filesASubscriptionAndTakesItOutAgain() {
        val folder = PodcastFolders.addFolder(library("컬투쇼"), "코미디")!!
        val podcastUuid = folder.podcasts.single().uuid

        val filed = PodcastFolders.setFolder(folder, podcastUuid, folder.folders.single().uuid)
        assertEquals(folder.folders.single().uuid, filed.podcasts.single().folderId)
        assertEquals(1, PodcastFolders.counts(filed)[folder.folders.single().uuid])

        val unfiled = PodcastFolders.setFolder(filed, podcastUuid, "")
        assertEquals("", unfiled.podcasts.single().folderId)
    }

    @Test
    fun aFolderThatIsGoneFailsTheAssignment() {
        val plain = library("컬투쇼")
        val unchanged = PodcastFolders.setFolder(plain, plain.podcasts.single().uuid, "no-such-folder")

        assertEquals("", unchanged.podcasts.single().folderId)
    }

    @Test
    fun renamesAFolder() {
        val withFolder = PodcastFolders.addFolder(library(), "뉴스")!!
        val uuid = withFolder.folders.single().uuid

        val renamed = PodcastFolders.renameFolder(withFolder, uuid, "시사")
        assertEquals(listOf("시사"), renamed!!.folders.map { it.name })

        assertNull(PodcastFolders.renameFolder(renamed, uuid, "  "))
    }

    @Test
    fun deletingAFolderKeepsItsSubscriptions() {
        val folder = PodcastFolders.addFolder(library("컬투쇼", "여둘톡"), "코미디")!!
        val folderUuid = folder.folders.single().uuid
        val filed = folder.podcasts.fold(
            folder
        ) { current, podcast -> PodcastFolders.setFolder(current, podcast.uuid, folderUuid) }

        val removed = PodcastFolders.removeFolder(filed, folderUuid)

        assertTrue(removed.folders.isEmpty())
        assertEquals(2, removed.podcasts.size)
        assertTrue(removed.podcasts.all { it.folderId.isEmpty() })
    }

    @Test
    fun filtersTheSubscriptionsOfOneFolder() {
        val withFolder = PodcastFolders.addFolder(library("컬투쇼", "여둘톡"), "코미디")!!
        val folderUuid = withFolder.folders.single().uuid
        val filed = PodcastFolders.setFolder(
            withFolder,
            withFolder.podcasts.first { it.title == "컬투쇼" }.uuid,
            folderUuid,
        )

        assertEquals(listOf("컬투쇼"), PodcastFolders.podcastsIn(filed, folderUuid).map { it.title })
        assertEquals(2, filed.podcasts.size)
    }

    /* ---- the folders an OPML file names ---- */

    @Test
    fun aCategoryMeetTwiceMakesOneFolder() {
        val folders = mutableListOf<com.jamal2367.urlradio.core.Folder>()

        val first = PodcastFolders.folderIdForName(folders, "뉴스")
        val again = PodcastFolders.folderIdForName(folders, " 뉴스 ")
        val other = PodcastFolders.folderIdForName(folders, "코미디")

        assertEquals(first, again)
        assertTrue(other != first)
        assertEquals(2, folders.size)
    }

    @Test
    fun aFlatFileMakesNoFolder() {
        val folders = mutableListOf<com.jamal2367.urlradio.core.Folder>()

        assertEquals("", PodcastFolders.folderIdForName(folders, "   "))
        assertTrue(folders.isEmpty())
    }

    @Test
    fun aNestedCategoryKeepsItsWholePath() {
        val folders = mutableListOf<com.jamal2367.urlradio.core.Folder>()

        PodcastFolders.folderIdForName(folders, "뉴스 / 데일리")

        assertEquals(listOf("뉴스 / 데일리"), folders.map { it.name })
    }
}
