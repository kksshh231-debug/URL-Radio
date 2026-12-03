/*
 * PodcastJson.kt
 * The JSON shape of the podcast files - the same Gson setup the radio collection uses
 *
 * Apart from anything Android, so the stored format itself can be checked: a library and the
 * listening positions are written and read back by the JVM tests, which is what catches an
 * @Expose that was forgotten before an update silently empties someone's subscriptions.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.annotations.Expose

object PodcastJson {

    /* Same rules as FileHelper.getCustomGson: exposed fields only, and the date format the
       collection file already uses. */
    val gson: Gson = GsonBuilder()
        .setDateFormat("M/d/yy hh:mm a")
        .excludeFieldsWithoutExposeAnnotation()
        .create()

    fun toJson(library: PodcastLibrary): String = gson.toJson(library)

    fun libraryFromJson(json: String): PodcastLibrary? =
        runCatching { gson.fromJson(json, PodcastLibrary::class.java) }.getOrNull()

    fun progressToJson(progress: Map<String, EpisodeProgress>): String =
        gson.toJson(ProgressFile(progress.toMutableMap()))

    fun progressFromJson(json: String): MutableMap<String, EpisodeProgress>? =
        runCatching { gson.fromJson(json, ProgressFile::class.java) }.getOrNull()?.episodes

    /** The progress map as JSON - a plain wrapper so the map has a name in the file. */
    data class ProgressFile(
        @Expose var episodes: MutableMap<String, EpisodeProgress> = mutableMapOf(),
    )
}
