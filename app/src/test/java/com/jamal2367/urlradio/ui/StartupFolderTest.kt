/*
 * StartupFolderTest.kt
 * JVM tests for the view a tab opens with: the folder fixed in the settings, and what is left
 * of that choice once the folder is gone.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StartupFolderTest {

    private val folderUuids = listOf("news", "music", "talk")

    /* Nothing fixed: the list opens with everything, as it did before the setting existed. */
    @Test
    fun nothingStoredOpensWithEverything() {
        assertEquals(FOLDER_FILTER_ALL, StartupFolder.resolve("", folderUuids))
        assertEquals(FOLDER_FILTER_ALL, StartupFolder.resolve("", emptyList()))
    }

    /* The favourites need no folder to exist - the chip is always there. */
    @Test
    fun favouritesOpenOnTheStarredEntries() {
        assertEquals(StartupFolder.FAVORITES, StartupFolder.resolve(StartupFolder.FAVORITES, folderUuids))
        assertEquals(StartupFolder.FAVORITES, StartupFolder.resolve(StartupFolder.FAVORITES, emptyList()))
    }

    /* A folder that is still in the list is the one the list opens with. */
    @Test
    fun aFolderThatIsStillThereIsKept() {
        assertEquals("music", StartupFolder.resolve("music", folderUuids))
    }

    /* The folder was deleted since: everything, rather than a folder that cannot be shown. */
    @Test
    fun aDeletedFolderFallsBackToEverything() {
        assertEquals(FOLDER_FILTER_ALL, StartupFolder.resolve("gone", folderUuids))
        assertEquals(FOLDER_FILTER_ALL, StartupFolder.resolve("gone", emptyList()))
    }

    /* The two ways of asking for no folder in particular mean the same thing; a bare uuid is
       never mistaken for one of them. */
    @Test
    fun theSpecialValuesAreNotFolderUuids() {
        assertEquals(FOLDER_FILTER_ALL, StartupFolder.resolve("", emptyList()))
        assertEquals(StartupFolder.FAVORITES, StartupFolder.resolve("@favorites", listOf("@favorites")))
    }
}
