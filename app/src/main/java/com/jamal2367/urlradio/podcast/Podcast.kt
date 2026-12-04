/*
 * Podcast.kt
 * The podcast subscription model: a feed, and the episodes it holds
 *
 * Plain data, stored as JSON next to the radio collection (see PodcastStore). The field names
 * are what the file carries, so they stay stable - a stored file from an earlier version is
 * read as it is, and PodcastStore.normalize fills in what an older file does not have (Gson
 * builds the objects without running these constructors).
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import com.google.gson.annotations.Expose
import com.jamal2367.urlradio.core.Folder
import java.util.Date
import java.util.UUID

/**
 * One episode of a feed.
 *
 * [id] is what playback progress is filed under: the feed's own guid, or the audio address
 * when a feed sends no usable guid. It stays the same across refreshes, which is what lets a
 * half-listened episode keep its position.
 */
data class PodcastEpisode(
    @Expose var id: String = String(),
    @Expose var title: String = String(),
    @Expose var description: String = String(),
    @Expose var audioUrl: String = String(),
    /** The episode's own web page, where the feed names one. */
    @Expose var pageUrl: String = String(),
    /** Cover of this episode; empty means the podcast's own cover. */
    @Expose var imageUrl: String = String(),
    @Expose var publishedDate: Date = Date(0L),
    /** Length in seconds; 0 when the feed does not say. */
    @Expose var durationSeconds: Long = 0L,
    @Expose var guid: String = String(),
) {

    /* How the list and the player show it: the title, or the date as a fallback */
    fun displayTitle(): String = title.trim().ifEmpty { pageUrl.trim().ifEmpty { audioUrl } }

    /* The cover to draw for this episode - its own if it has one */
    fun displayImage(podcastImage: String): String = imageUrl.ifEmpty { podcastImage }
}

/** A subscribed feed and everything read out of it so far. */
data class Podcast(
    @Expose var uuid: String = UUID.randomUUID().toString(),
    @Expose var feedUrl: String = String(),
    @Expose var title: String = String(),
    @Expose var author: String = String(),
    @Expose var description: String = String(),
    @Expose var imageUrl: String = String(),
    @Expose var homepage: String = String(),
    /** When the feed was last read successfully. */
    @Expose var lastUpdated: Date = Date(0L),
    /** Newest first, as the feed lists them. */
    @Expose var episodes: MutableList<PodcastEpisode> = mutableListOf(),
    /**
     * The folder this subscription is filed in, as the folder's uuid; empty means no folder.
     * A library from an older version carries none, which is what lands every subscription
     * in "all" exactly as before.
     */
    @Expose var folderId: String = String(),
    /**
     * Marked as a favourite, exactly as a station is: the chip row's 즐겨찾기 shows these,
     * and a library from an older version has none starred.
     */
    @Expose var starred: Boolean = false,
) {

    fun episodeCount(): Int = episodes.size

    /* The episode with this id, or null once it has left the feed */
    fun episode(episodeId: String): PodcastEpisode? = episodes.firstOrNull { it.id == episodeId }

    /* The newest episode, or null for a feed without any */
    fun newestEpisode(): PodcastEpisode? = episodes.firstOrNull()

    /* Everything the library file holds */
    fun deepCopy(): Podcast = Podcast(
        uuid = uuid,
        feedUrl = feedUrl,
        title = title,
        author = author,
        description = description,
        imageUrl = imageUrl,
        homepage = homepage,
        lastUpdated = lastUpdated,
        episodes = episodes.map { it.copy() }.toMutableList(),
        folderId = folderId,
        starred = starred,
    )
}

/** The whole library of subscriptions, as it is written to storage. */
data class PodcastLibrary(
    @Expose var podcasts: MutableList<Podcast> = mutableListOf(),
    /** The folders the subscriptions can be filed in - the same Folder the stations use. */
    @Expose var folders: MutableList<Folder> = mutableListOf(),
) {

    fun podcast(uuid: String): Podcast? = podcasts.firstOrNull { it.uuid == uuid }

    /* Everything the library file holds, folder objects included */
    fun deepCopy(): PodcastLibrary = PodcastLibrary(
        podcasts = podcasts.map { it.deepCopy() }.toMutableList(),
        folders = folders.map { it.deepCopy() }.toMutableList(),
    )

    /* The podcast holding this episode, for a player that only knows the episode id */
    fun findEpisode(episodeId: String): Pair<Podcast, PodcastEpisode>? {
        podcasts.forEach { podcast ->
            podcast.episodes.firstOrNull { it.id == episodeId }?.let { return podcast to it }
        }
        return null
    }

    /* The folder with this uuid, or null for "no folder" and for one that is gone */
    fun folder(uuid: String): Folder? = folders.firstOrNull { it.uuid == uuid }

    /* The subscriptions starred as favourites, in library order. */
    fun favorites(): List<Podcast> = podcasts.filter { it.starred }

    /**
     * Turns the favourite mark of one subscription on or off and returns the library that
     * follows, the way the station collection does it: the favourites move to the front, so
     * the 즐겨찾기 list is a plain prefix and a starred show also comes first in the full
     * list. The same library comes back when nothing carries this uuid.
     */
    fun toggleStarred(uuid: String): PodcastLibrary {
        val updated: PodcastLibrary = deepCopy()
        val podcast: Podcast = updated.podcast(uuid) ?: return this
        podcast.starred = !podcast.starred
        updated.podcasts = (
            updated.podcasts.filter { it.starred } + updated.podcasts.filter { !it.starred }
        ).toMutableList()
        return updated
    }

    /**
     * The library with every subscription gone, which is what the settings' "remove all
     * podcasts" writes: the folders stay, exactly as the station collection keeps its own
     * folders when every station is removed, and the library handed in is left untouched so
     * the caller can still read the episodes out of it before it goes.
     */
    fun withoutPodcasts(): PodcastLibrary = PodcastLibrary(
        podcasts = mutableListOf(),
        folders = folders.toMutableList(),
    )
}
