/*
 * CollectionJson.kt
 * The JSON form of the collection of radio stations
 *
 * Kept apart from FileHelper - which needs a Context to know where the app's folder is - so a
 * collection file can be read, written and checked without a device (see CollectionJsonTest).
 * The Gson configuration lives here and nowhere else, so a file written by one half of the app
 * is a file the other half reads.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.helpers

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.jamal2367.urlradio.core.Collection


object CollectionJson {

    /*
     * Same configuration FileHelper has always used: the dates as "M/d/yy hh:mm a", and only
     * the fields marked @Expose in the file - which is what keeps the search-only fields
     * (clickCount) and the import-only one (importGroup) out of it.
     */
    private val gson: Gson = GsonBuilder()
        .setDateFormat("M/d/yy hh:mm a")
        .excludeFieldsWithoutExposeAnnotation()
        .create()


    fun toJson(collection: Collection): String = gson.toJson(collection)


    /*
     * The collection a JSON text holds, or null when it holds none - a broken file, or the
     * text "/**/" Gson would read as null. What comes back is normalized, since a file
     * written by an older version carries no folders and no folder membership.
     */
    fun fromJson(json: String): Collection? {
        if (json.isBlank()) return null
        val collection: Collection = try {
            gson.fromJson(json, Collection::class.java)
        } catch (e: Exception) {
            return null
        } ?: return null
        return CollectionHelper.normalize(collection)
    }
}
