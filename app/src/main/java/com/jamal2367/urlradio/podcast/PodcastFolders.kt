/*
 * PodcastFolders.kt
 * The rules behind podcast folders: the same ones the station folders follow
 *
 * A subscription belongs to at most one folder, the way a station does: the podcast carries
 * the folder's uuid in Podcast.folderId, and the library keeps the folders themselves. An
 * empty folderId means no folder, which is where every subscription of an older library
 * starts out.
 *
 * Deliberately free of Android classes, so the rules (names, duplicates, deleting a folder,
 * folders met in an OPML file) can be checked by JVM unit tests. See
 * app/src/test/java/com/jamal2367/urlradio/podcast/PodcastFoldersTest.kt.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.jamal2367.urlradio.core.Folder
import java.util.GregorianCalendar

object PodcastFolders {

    /* The folder with this uuid, or null for "no folder" and for one that is gone */
    fun folder(library: PodcastLibrary, folderUuid: String): Folder? =
        library.folders.firstOrNull { it.uuid == folderUuid }

    /* Name of a folder, empty when the podcast is in none */
    fun folderName(library: PodcastLibrary, folderUuid: String): String =
        folder(library, folderUuid)?.name.orEmpty()

    /* Subscriptions filed in a folder, in library order */
    fun podcastsIn(library: PodcastLibrary, folderUuid: String): List<Podcast> =
        library.podcasts.filter { it.folderId == folderUuid }

    /* Number of subscriptions in every folder, by folder uuid */
    fun counts(library: PodcastLibrary): Map<String, Int> =
        library.podcasts.groupingBy { it.folderId }.eachCount()

    /* True when a folder already carries this name - ignoring case, as the radio folders do */
    fun isNameTaken(library: PodcastLibrary, name: String, exceptUuid: String = String()): Boolean {
        val trimmed: String = name.trim()
        return library.folders.any {
            it.uuid != exceptUuid && it.name.equals(trimmed, ignoreCase = true)
        }
    }

    /* Adds an empty folder. Returns null when the name is blank or already taken. */
    fun addFolder(library: PodcastLibrary, name: String): PodcastLibrary? {
        val trimmedName: String = name.trim()
        if (trimmedName.isEmpty() || isNameTaken(library, trimmedName)) return null
        val updated: PodcastLibrary = library.deepCopy()
        updated.folders.add(Folder(name = trimmedName))
        return updated
    }

    /* Renames a folder. Returns null when the name is blank or already taken. */
    fun renameFolder(library: PodcastLibrary, folderUuid: String, name: String): PodcastLibrary? {
        val trimmedName: String = name.trim()
        if (trimmedName.isEmpty() || isNameTaken(library, trimmedName, exceptUuid = folderUuid)) return null
        val updated: PodcastLibrary = library.deepCopy()
        val folder: Folder = updated.folders.firstOrNull { it.uuid == folderUuid } ?: return null
        folder.name = trimmedName
        folder.modificationDate = GregorianCalendar.getInstance().time
        return updated
    }

    /*
     * Removes a folder. Its subscriptions stay in the library and simply go back to being in
     * no folder - deleting a folder must never cost anyone a subscription.
     */
    fun removeFolder(library: PodcastLibrary, folderUuid: String): PodcastLibrary {
        val updated: PodcastLibrary = library.deepCopy()
        updated.folders.removeAll { it.uuid == folderUuid }
        updated.podcasts.forEach { podcast ->
            if (podcast.folderId == folderUuid) podcast.folderId = String()
        }
        return updated
    }

    /* Files a podcast in a folder, or takes it out of one for an empty folder uuid. */
    fun setFolder(library: PodcastLibrary, podcastUuid: String, folderUuid: String): PodcastLibrary {
        if (folderUuid.isNotEmpty() && library.folders.none { it.uuid == folderUuid }) return library
        val updated: PodcastLibrary = library.deepCopy()
        val podcast: Podcast = updated.podcasts.firstOrNull { it.uuid == podcastUuid } ?: return library
        podcast.folderId = folderUuid
        return updated
    }

    /*
     * The folder of this name in [folders], or a new one added to it - what an OPML import
     * needs for the category it meets around a feed. The list is changed in place so one
     * import can file a whole file's worth of feeds through it.
     */
    fun folderIdForName(folders: MutableList<Folder>, name: String): String {
        val trimmedName: String = name.trim()
        if (trimmedName.isEmpty()) return String()
        folders.firstOrNull { it.name.equals(trimmedName, ignoreCase = true) }?.let { return it.uuid }
        val folder: Folder = Folder(name = trimmedName)
        folders.add(folder)
        return folder.uuid
    }
}
