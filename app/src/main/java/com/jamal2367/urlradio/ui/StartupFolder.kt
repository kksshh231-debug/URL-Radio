/*
 * StartupFolder.kt
 * The list view a tab opens with: everything, the favourites, or the one folder that was
 * fixed in the settings
 *
 * The settings store the choice as the very value a chip row hands to onSelectFilter - empty
 * for everything, "@favorites", or a folder uuid - so nothing has to be translated between the
 * preference and the list. What is left is deciding what to do when the stored folder is not
 * there any more, which is what resolve does.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

/*
 * Both lists file their entries in folders and both open on one of them, so the radio side and
 * the podcast side answer these questions the same way and share the one answer here.
 */
object StartupFolder {

    /** Only the starred entries - the value both chip rows use for their favourites chip. */
    const val FAVORITES: String = "@favorites"

    /**
     * The filter to open the list with.
     *
     * A folder that is not in the list any more - deleted since the setting was made, or named
     * by a preference carried over from another install - falls back to everything rather than
     * leaving the list pointing at a folder that cannot be shown. A fixed folder that has not
     * been read yet is simply not there yet, so the caller can tell the two apart by comparing
     * the result with what was stored.
     */
    fun resolve(stored: String, folderUuids: Collection<String>): String = when {
        stored == FAVORITES -> FAVORITES
        stored.isNotEmpty() && stored in folderUuids -> stored
        else -> FOLDER_FILTER_ALL
    }
}
