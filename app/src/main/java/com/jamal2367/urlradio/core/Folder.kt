/*
 * Folder.kt
 * Implements the Folder class
 * A Folder groups stations in the station list - "News", "Music", "Inlive", ...
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.core

import android.os.Parcelable
import androidx.annotation.Keep
import com.google.gson.annotations.Expose
import kotlinx.parcelize.Parcelize
import java.util.Date
import java.util.UUID


/*
 * Folder class
 *
 * A station belongs to at most one folder: it carries the folder's uuid in
 * Station.folderId. An empty folderId means the station is in no folder, which is where
 * every station of an older collection starts out.
 */
@Keep
@Parcelize
data class Folder(
    @Expose val uuid: String = UUID.randomUUID().toString(),
    @Expose var name: String = String(),
    @Expose var modificationDate: Date = Date()
) : Parcelable {

    /* overrides toString method */
    override fun toString(): String {
        return "Folder: $name ($uuid)"
    }

    /* Creates a deep copy of a Folder */
    fun deepCopy(): Folder {
        return Folder(
            uuid = uuid,
            name = name,
            modificationDate = modificationDate
        )
    }
}
