/*
 * PodcastStore.kt
 * Reads and writes the podcast library and the listening positions
 *
 * Two JSON files sit next to collection.json in the app's own folder:
 *
 *   podcasts.json          the subscriptions, each with the episodes last read from its feed
 *   podcast-progress.json  where each episode was left off
 *
 * They are separate on purpose: positions change every few seconds while something plays,
 * while the subscription list changes once a refresh. The same Gson setup FileHelper uses
 * for the collection (exposed fields only, the same date format) keeps both files readable
 * by hand.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.podcast

import android.content.Context
import android.util.Log
import com.jamal2367.urlradio.Keys
import com.jamal2367.urlradio.core.Folder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.concurrent.Executors

object PodcastStore {

    private val tag: String = PodcastStore::class.java.simpleName

    private const val LIBRARY_FILE = "podcasts.json"
    private const val PROGRESS_FILE = "podcast-progress.json"

    private val fileLock = Any()

    private fun file(context: Context, name: String): File =
        File(context.getExternalFilesDir(Keys.FOLDER_COLLECTION), name)

    /* ---- library ---- */

    fun readLibrary(context: Context): PodcastLibrary {
        val source: File = file(context, LIBRARY_FILE)
        if (!source.exists() || !source.canRead()) return PodcastLibrary()
        val json: String = runCatching { source.readText() }.getOrElse {
            Log.e(tag, "Unable to read $LIBRARY_FILE: $it")
            return PodcastLibrary()
        }
        if (json.isBlank()) return PodcastLibrary()
        val library: PodcastLibrary = PodcastJson.libraryFromJson(json) ?: PodcastLibrary()
        return normalize(library)
    }

    fun saveLibrary(context: Context, library: PodcastLibrary) {
        write(context, LIBRARY_FILE, PodcastJson.toJson(library))
    }

    /**
     * Fills in what a file written by an older version (or a hand-edited one) does not carry.
     * Gson builds the objects without running their constructors, so a missing field stays
     * null even where Kotlin declares a default.
     */
    @Suppress("SENSELESS_COMPARISON")
    fun normalize(library: PodcastLibrary): PodcastLibrary {
        if (library.podcasts == null) library.podcasts = mutableListOf()
        // Folders arrived with podcast folders; a library written before them has none, and
        // every subscription in it starts out in no folder - which is "all" in the list.
        if (library.folders == null) library.folders = mutableListOf()
        // Rebuilt rather than patched: a Folder's uuid is a val, and a folder from a hand-edited
        // file can be missing any of its three fields.
        library.folders = library.folders
            .filterNotNull()
            .mapNotNull { folder ->
                val name: String = folder.name?.trim().orEmpty()
                if (name.isEmpty()) return@mapNotNull null
                Folder(
                    uuid = folder.uuid?.takeIf { it.isNotEmpty() } ?: java.util.UUID.randomUUID().toString(),
                    name = name,
                    modificationDate = folder.modificationDate ?: java.util.Date(0L),
                )
            }
            .toMutableList()
        val knownFolderIds: Set<String> = library.folders.map { it.uuid }.toSet()
        val seenFeeds: MutableSet<String> = mutableSetOf()
        library.podcasts.removeAll { podcast ->
            if (podcast == null) return@removeAll true
            if (podcast.uuid == null || podcast.uuid.isEmpty()) podcast.uuid = java.util.UUID.randomUUID().toString()
            if (podcast.feedUrl == null) podcast.feedUrl = String()
            if (podcast.title == null) podcast.title = String()
            if (podcast.author == null) podcast.author = String()
            if (podcast.description == null) podcast.description = String()
            if (podcast.imageUrl == null) podcast.imageUrl = String()
            if (podcast.homepage == null) podcast.homepage = String()
            if (podcast.lastUpdated == null) podcast.lastUpdated = java.util.Date(0L)
            if (podcast.episodes == null) podcast.episodes = mutableListOf()
            if (podcast.folderId == null) podcast.folderId = String()
            // a folder that is no longer in the library must not leave a subscription in it
            if (podcast.folderId.isNotEmpty() && podcast.folderId !in knownFolderIds) {
                podcast.folderId = String()
            }
            podcast.episodes.removeAll { it == null }
            podcast.episodes.forEach { episode ->
                if (episode.id == null) episode.id = String()
                if (episode.title == null) episode.title = String()
                if (episode.description == null) episode.description = String()
                if (episode.audioUrl == null) episode.audioUrl = String()
                // an address stored by an older version may still carry "&amp;" verbatim
                if (episode.audioUrl.isNotEmpty()) {
                    episode.audioUrl = PodcastAudioAddress.clean(episode.audioUrl)
                }
                if (episode.pageUrl == null) episode.pageUrl = String()
                if (episode.imageUrl == null) episode.imageUrl = String()
                if (episode.guid == null) episode.guid = String()
                if (episode.publishedDate == null) episode.publishedDate = java.util.Date(0L)
                // an episode stored before ids existed is filed by its address
                if (episode.id.isEmpty()) episode.id = episode.guid.ifEmpty { episode.audioUrl }
            }
            podcast.episodes.removeAll { it.id.isEmpty() }
            // ids are list keys and progress keys - a repeated one would collide in both
            val seenEpisodes: MutableSet<String> = mutableSetOf()
            podcast.episodes.retainAll { seenEpisodes.add(it.id) }
            // one subscription per feed
            podcast.feedUrl.isNotEmpty() && !seenFeeds.add(podcast.feedUrl)
        }
        return library
    }

    /* ---- listening positions ---- */

    fun readProgress(context: Context): MutableMap<String, EpisodeProgress> {
        val source: File = file(context, PROGRESS_FILE)
        if (!source.exists() || !source.canRead()) return mutableMapOf()
        val json: String = runCatching { source.readText() }.getOrElse { return mutableMapOf() }
        if (json.isBlank()) return mutableMapOf()
        val entries: MutableMap<String, EpisodeProgress> = PodcastJson.progressFromJson(json) ?: return mutableMapOf()
        entries.entries.removeAll { (key, value) -> key.isEmpty() || value == null }
        entries.forEach { (key, value) ->
            if (value.episodeId == null || value.episodeId.isEmpty()) value.episodeId = key
        }
        return entries
    }

    fun saveProgress(context: Context, progress: Map<String, EpisodeProgress>) {
        write(context, PROGRESS_FILE, PodcastJson.progressToJson(progress))
    }

    /* Written to a temporary file and moved into place, like the collection. */
    private fun write(context: Context, name: String, text: String) {
        if (text.isBlank()) return
        synchronized(fileLock) {
            val target = file(context, name)
            val temporary = File(target.parentFile, "$name.tmp")
            runCatching {
                temporary.writeText(text)
                if (!temporary.renameTo(target)) {
                    target.writeText(text)
                    temporary.delete()
                }
            }.onFailure { Log.e(tag, "Unable to write $name: $it") }
        }
    }
}

/**
 * The listening positions, shared by the screen and the player service.
 *
 * Both run in the same process, and the service is what writes a position when playback
 * pauses or the app goes away - so this holds the current map as a StateFlow, which is what
 * lets the episode list show a new position without being told. File writes are handed to one
 * background thread, in order, always of the newest state.
 */
object PodcastProgressRepository {

    private val tag: String = PodcastProgressRepository::class.java.simpleName

    private val _progress = MutableStateFlow<Map<String, EpisodeProgress>>(emptyMap())
    val progress: StateFlow<Map<String, EpisodeProgress>> = _progress.asStateFlow()

    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "podcast-progress").apply { isDaemon = true }
    }

    @Volatile
    private var loaded = false

    /** Reads the file once; safe to call from the screen and from the service. */
    fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val appContext: Context = context.applicationContext
        writer.execute {
            val stored: Map<String, EpisodeProgress> = PodcastStore.readProgress(appContext)
            if (stored.isNotEmpty()) {
                _progress.value = _progress.value + stored
            }
        }
    }

    fun get(episodeId: String): EpisodeProgress? = _progress.value[episodeId]

    /**
     * Records where playback of an episode is. [completed] forces the finished flag (the
     * player reached the end); otherwise the rules decide.
     */
    fun record(
        context: Context,
        episodeId: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean = false,
    ) {
        if (episodeId.isEmpty()) return
        ensureLoaded(context)
        val appContext: Context = context.applicationContext
        val previous: EpisodeProgress? = _progress.value[episodeId]
        var updated: EpisodeProgress = PodcastProgressRules.updatedProgress(
            episodeId = episodeId,
            positionMs = positionMs,
            durationMs = durationMs,
            previous = previous,
            now = System.currentTimeMillis(),
        )
        if (completed) {
            updated = updated.copy(
                completed = true,
                positionMs = updated.durationMs.takeIf { it > 0L } ?: updated.positionMs,
            )
        }
        // Nothing actually moved: don't rewrite the file every poll tick.
        if (previous != null &&
            previous.positionMs == updated.positionMs &&
            previous.completed == updated.completed &&
            previous.durationMs == updated.durationMs
        ) {
            return
        }
        _progress.value = _progress.value + (episodeId to updated)
        writer.execute {
            runCatching { PodcastStore.saveProgress(appContext, _progress.value) }
                .onFailure { Log.e(tag, "Unable to save podcast progress: $it") }
        }
    }

    /** Forgets an episode - used when its podcast is unsubscribed. */
    fun forget(context: Context, episodeIds: Collection<String>) {
        if (episodeIds.isEmpty()) return
        ensureLoaded(context)
        val appContext: Context = context.applicationContext
        _progress.value = _progress.value - episodeIds.toSet()
        writer.execute {
            runCatching { PodcastStore.saveProgress(appContext, _progress.value) }
        }
    }
}
