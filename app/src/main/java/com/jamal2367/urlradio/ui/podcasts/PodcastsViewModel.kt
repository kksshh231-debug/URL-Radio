/*
 * PodcastsViewModel.kt
 * Single source of truth for the podcast subscriptions and their refresh state
 *
 * Mirrors StationsViewModel: the file is the storage, this holds what is on screen, and every
 * write goes through here so nothing else has to know about the JSON.
 *
 * An OPML file can name a few hundred feeds at once, so the import below reads them a handful
 * at a time and keeps the list on screen growing with them - a phone that opens 284
 * connections at once stalls, and its radio would stop playing while it did.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.podcast.EpisodeProgress
import com.jamal2367.urlradio.podcast.OpmlHelper
import com.jamal2367.urlradio.podcast.Podcast
import com.jamal2367.urlradio.podcast.PodcastFeedFetcher
import com.jamal2367.urlradio.podcast.PodcastFeedParser
import com.jamal2367.urlradio.podcast.PodcastFolders
import com.jamal2367.urlradio.podcast.PodcastLibrary
import com.jamal2367.urlradio.podcast.PodcastProgressRepository
import com.jamal2367.urlradio.podcast.PodcastSearchClient
import com.jamal2367.urlradio.podcast.PodcastSearchResult
import com.jamal2367.urlradio.podcast.PodcastStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.util.concurrent.TimeUnit

/** Why a feed could not be subscribed. */
enum class FeedProblem {
    INVALID_ADDRESS,
    UNREACHABLE,
    NOT_A_FEED,
    ALREADY_SUBSCRIBED,
}

data class FeedError(val problem: FeedProblem, val detail: String = String())

/** What a podcast name search came back with: shows to subscribe to, or why there are none. */
data class PodcastSearchOutcome(
    val results: List<PodcastSearchResult> = emptyList(),
    /** Empty on success; otherwise why the catalogue was not read. */
    val error: String = String(),
) {
    val isSuccess: Boolean get() = error.isEmpty()
}

/** How far an OPML import has come, for the line above the subscription list. */
data class OpmlImportProgress(
    val done: Int,
    val total: Int,
    val added: Int,
    val skipped: Int,
    val failed: Int,
)

/** Something the screen should say once - the snackbar. */
sealed interface PodcastNotice {
    data class Added(val title: String) : PodcastNotice
    data class Removed(val title: String) : PodcastNotice
    data class RefreshFailed(val title: String, val detail: String) : PodcastNotice
    /** "12 added, 3 already subscribed, 2 failed" - the end of an OPML import. */
    data class Imported(val added: Int, val skipped: Int, val failed: Int) : PodcastNotice
    /** The picked file was not readable as an OPML subscription list. */
    data class ImportFailed(val problem: OpmlHelper.Problem) : PodcastNotice
    /** Refreshing them all: one snackbar rather than one per feed that did not answer. */
    data class RefreshManyFailed(val failed: Int) : PodcastNotice
    /** Every subscription wiped at once from the settings - the podcast side of remove-all. */
    data object AllRemoved : PodcastNotice
}

class PodcastsViewModel(application: Application) : AndroidViewModel(application) {

    private val tag: String = PodcastsViewModel::class.java.simpleName

    private val _library = MutableStateFlow(PodcastLibrary())
    val library: StateFlow<PodcastLibrary> = _library.asStateFlow()

    /**
     * Whether podcasts.json has been read once.
     *
     * False until that first read is over, so the library screen can hold its empty state
     * back while the subscriptions are still on their way - a fresh start must not flash
     * "no podcasts subscribed" for a moment before the list appears.
     */
    private val _libraryLoaded = MutableStateFlow(false)
    val libraryLoaded: StateFlow<Boolean> = _libraryLoaded.asStateFlow()

    /** Where each episode was left off. Shared with PlayerService, which does the writing. */
    val progress: StateFlow<Map<String, EpisodeProgress>> = PodcastProgressRepository.progress

    /** UUIDs of the feeds being read right now, for their own progress indicator. */
    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())
    val refreshing: StateFlow<Set<String>> = _refreshing.asStateFlow()

    /** Null unless an OPML file is being imported. */
    private val _importProgress = MutableStateFlow<OpmlImportProgress?>(null)
    val importProgress: StateFlow<OpmlImportProgress?> = _importProgress.asStateFlow()

    private val _notice = MutableStateFlow<PodcastNotice?>(null)
    val notice: StateFlow<PodcastNotice?> = _notice.asStateFlow()

    /* One search at a time is plenty; a slow catalogue must not leave connections piling up. */
    private val searchHttp: OkHttpClient = OkHttpClient.Builder()
        .callTimeout(SEARCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .build()

    init {
        PodcastProgressRepository.ensureLoaded(getApplication())
        viewModelScope.launch {
            try {
                val loaded: PodcastLibrary = withContext(Dispatchers.IO) {
                    PodcastStore.readLibrary(getApplication())
                }
                _library.value = loaded
            } finally {
                // A read that failed is over too: the screen shows what there is rather than
                // waiting on a file that will not answer.
                _libraryLoaded.value = true
            }
        }
    }

    fun consumeNotice() {
        _notice.value = null
    }

    override fun onCleared() {
        // The search client owns its own connection pool and worker threads.
        searchHttp.connectionPool.evictAll()
        searchHttp.dispatcher.executorService.shutdown()
        super.onCleared()
    }

    /* ---- podcast search ---- */

    /**
     * Looks [term] up in Apple's podcast catalogue and returns the shows it knows.
     *
     * The dialog keeps the results and what was done with them; this only answers, so a
     * search that is abandoned when the dialog closes costs nothing to keep holding.
     * Blocking on a worker thread - the caller gets the answer when it arrives.
     */
    suspend fun searchPodcasts(term: String): PodcastSearchOutcome {
        val query: String = term.trim()
        if (query.isEmpty()) return PodcastSearchOutcome()
        return withContext(Dispatchers.IO) {
            val request: Request = try {
                Request.Builder()
                    .url(PodcastSearchClient.searchUrl(query))
                    .header("User-Agent", "URL-Radio/${com.jamal2367.urlradio.BuildConfig.VERSION_NAME}")
                    .header("Accept", "application/json")
                    .build()
            } catch (e: Exception) {
                return@withContext PodcastSearchOutcome(error = e.localizedMessage.orEmpty())
            }
            try {
                searchHttp.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        return@withContext PodcastSearchOutcome(
                            error = "HTTP ${response.code} ${response.message}".trim()
                        )
                    }
                    val body: String = response.body.string()
                    PodcastSearchOutcome(results = PodcastSearchClient.parse(body))
                }
            } catch (e: PodcastSearchClient.SearchProblem) {
                PodcastSearchOutcome(error = e.localizedMessage ?: e.javaClass.simpleName)
            } catch (e: Exception) {
                Log.w(tag, "Podcast search for \"$query\" failed: $e")
                PodcastSearchOutcome(error = e.localizedMessage ?: e.javaClass.simpleName)
            }
        }
    }

    /* ---- subscriptions ---- */

    /**
     * Reads the feed at [address] and adds it. Returns null once it is in the list, otherwise
     * why it is not - the add dialog shows that next to the field.
     */
    suspend fun addFeed(address: String): FeedError? {
        val url: String = address.trim()
        if (!PodcastFeedFetcher.isSupportedAddress(url)) {
            return FeedError(FeedProblem.INVALID_ADDRESS)
        }
        if (_library.value.podcasts.any { it.feedUrl.equals(url, ignoreCase = true) }) {
            return FeedError(FeedProblem.ALREADY_SUBSCRIBED)
        }
        val fetched: PodcastFeedFetcher.Result = withContext(Dispatchers.IO) {
            PodcastFeedFetcher.fetch(url)
        }
        if (!fetched.isSuccess) {
            return FeedError(FeedProblem.UNREACHABLE, fetched.error)
        }
        val podcast: Podcast = try {
            PodcastFeedParser.parse(fetched.xml, url)
        } catch (e: PodcastFeedParser.FeedProblem) {
            return FeedError(FeedProblem.NOT_A_FEED, e.detail)
        } catch (e: Exception) {
            return FeedError(FeedProblem.NOT_A_FEED, e.localizedMessage ?: e.javaClass.simpleName)
        }
        val updated: PodcastLibrary = PodcastLibrary(
            (_library.value.podcasts + podcast).toMutableList(),
            _library.value.folders.toMutableList(),
        )
        save(updated)
        _notice.value = PodcastNotice.Added(podcast.title)
        return null
    }

    fun refresh(podcastUuid: String) {
        val existing: Podcast = _library.value.podcast(podcastUuid) ?: return
        if (podcastUuid in _refreshing.value) return
        setRefreshing(podcastUuid, true)
        viewModelScope.launch {
            try {
                when (val outcome = fetchUpdated(existing)) {
                    is FetchOutcome.Failed ->
                        _notice.value = PodcastNotice.RefreshFailed(existing.title, outcome.detail)

                    is FetchOutcome.Ok -> save(
                        PodcastLibrary(
                            _library.value.podcasts
                                .map { if (it.uuid == podcastUuid) outcome.podcast else it }
                                .toMutableList(),
                            _library.value.folders.toMutableList(),
                        )
                    )
                }
            } finally {
                setRefreshing(podcastUuid, false)
            }
        }
    }

    /**
     * Reads every subscription again, a few at a time.
     *
     * With a few hundred feeds from an OPML file, one coroutine and one connection per feed
     * would leave the phone with hundreds of sockets open and its list jumping on every save.
     * So they go in batches: each batch refreshes together, the batch is written once, and a
     * single snackbar says how many did not answer instead of one per feed.
     */
    fun refreshAll() {
        val targets: List<String> = _library.value.podcasts.map { it.uuid }
        if (targets.isEmpty()) return
        // One heavy network job at a time; the import shows its own progress line.
        if (_importProgress.value != null) return
        if (_refreshing.value.isNotEmpty()) return
        viewModelScope.launch {
            var failed = 0
            try {
                targets.chunked(BATCH_SIZE).forEach { batch ->
                    _refreshing.value = _refreshing.value + batch.toSet()
                    val updated: List<Podcast?> = coroutineScope {
                        batch.map { uuid ->
                            async(Dispatchers.IO) {
                                val podcast = _library.value.podcast(uuid)
                                if (podcast == null) null else fetchUpdated(podcast).podcastOrNull()
                            }
                        }.awaitAll()
                    }
                    val fresh: Map<String, Podcast> = updated
                        .filterNotNull()
                        .associateBy { it.uuid }
                    if (fresh.isNotEmpty()) {
                        save(
                            PodcastLibrary(
                                _library.value.podcasts
                                    .map { podcast -> fresh[podcast.uuid] ?: podcast }
                                    .toMutableList(),
                                _library.value.folders.toMutableList(),
                            )
                        )
                    }
                    failed += batch.count { uuid -> uuid !in fresh }
                    _refreshing.value = _refreshing.value - batch.toSet()
                }
            } finally {
                _refreshing.value = emptySet()
            }
            if (failed > 0) _notice.value = PodcastNotice.RefreshManyFailed(failed)
        }
    }

    fun remove(podcastUuid: String) {
        val current: PodcastLibrary = _library.value
        val podcast: Podcast = current.podcast(podcastUuid) ?: return
        val podcasts: MutableList<Podcast> = current.podcasts
            .filterNot { it.uuid == podcastUuid }
            .toMutableList()
        save(PodcastLibrary(podcasts, current.folders.toMutableList()))
        PodcastProgressRepository.forget(getApplication(), podcast.episodes.map { it.id })
        _notice.value = PodcastNotice.Removed(podcast.title)
    }

    /**
     * Unsubscribes from every feed at once - the podcast side of the settings' "remove all
     * stations".
     *
     * The subscriptions go and so do the listening positions their episodes were filed under,
     * the same cleanup the single unsubscribe does for one feed. The folders stay: emptying the
     * station collection leaves its folders in place, and a folder the user made is theirs to
     * keep. The empty library goes through save(), so the screen shows the empty list at once
     * and podcasts.json holds the empty library afterwards.
     */
    fun removeAll() {
        val current: PodcastLibrary = _library.value
        if (current.podcasts.isEmpty()) return
        val episodeIds: List<String> = current.podcasts
            .flatMap { podcast -> podcast.episodes.map { it.id } }
        save(current.withoutPodcasts())
        PodcastProgressRepository.forget(getApplication(), episodeIds)
        _notice.value = PodcastNotice.AllRemoved
    }

    /* ---- folders ---- */

    /**
     * Folders hold subscriptions the same way station folders hold stations: one folder per
     * subscription, and a folder that is removed leaves its subscriptions in the list.
     * Refused names (blank, or one already there) come back as null from PodcastFolders and
     * simply change nothing.
     */
    fun createFolder(name: String) {
        val updated: PodcastLibrary = PodcastFolders.addFolder(_library.value, name) ?: return
        save(updated)
    }

    fun renameFolder(folderUuid: String, name: String) {
        val updated: PodcastLibrary = PodcastFolders.renameFolder(_library.value, folderUuid, name) ?: return
        save(updated)
    }

    fun removeFolder(folderUuid: String) {
        save(PodcastFolders.removeFolder(_library.value, folderUuid))
    }

    fun setPodcastFolder(podcastUuid: String, folderUuid: String) {
        save(PodcastFolders.setFolder(_library.value, podcastUuid, folderUuid))
    }

    /**
     * Stars or unstars a subscription, saved at once - the same immediate write the station
     * list does for its own favourites, so closing the app right after keeps the mark.
     */
    fun toggleStarred(podcastUuid: String) {
        val updated: PodcastLibrary = _library.value.toggleStarred(podcastUuid)
        if (updated === _library.value) return
        save(updated)
    }

    /**
     * Reads the library from storage again. A backup restore writes the file underneath the
     * app, so the screen has to be told to read it back - the subscriptions and their folders
     * then show up without a restart.
     */
    fun reload() {
        viewModelScope.launch {
            val loaded: PodcastLibrary = withContext(Dispatchers.IO) {
                PodcastStore.readLibrary(getApplication())
            }
            _library.value = loaded
        }
    }

    /* ---- OPML import ---- */

    /**
     * Subscribes to every feed in the OPML file at [uri].
     *
     * Runs to the end in the view model's scope, so turning the phone or leaving the screen
     * does not cut it off. Feeds that are already subscribed are skipped, and one that cannot
     * be read is counted and left out rather than stopping the rest of the file.
     */
    fun importOpml(uri: Uri) {
        if (_importProgress.value != null) return
        // Set before the file is read, so a second pick while the first one is still being
        // read does not start a second import on top of it.
        _importProgress.value = OpmlImportProgress(done = 0, total = 0, added = 0, skipped = 0, failed = 0)
        viewModelScope.launch {
            val parsed: OpmlHelper.Parsed = try {
                withContext(Dispatchers.IO) { readOpml(uri) }
            } catch (e: OpmlHelper.OpmlProblem) {
                Log.w(tag, "Unable to read the picked OPML file: ${e.problem} ${e.detail}")
                _importProgress.value = null
                _notice.value = PodcastNotice.ImportFailed(e.problem)
                return@launch
            } catch (e: Exception) {
                Log.w(tag, "Unable to open the picked OPML file.", e)
                _importProgress.value = null
                _notice.value = PodcastNotice.ImportFailed(OpmlHelper.Problem.NOT_XML)
                return@launch
            }
            importFeeds(parsed)
        }
    }

    private suspend fun importFeeds(parsed: OpmlHelper.Parsed) {
        val total: Int = parsed.feeds.size
        var added = 0
        var skipped = parsed.duplicates
        var failed = 0
        // Every address the library already holds, kept up to date as the file is worked through
        // - a file that names the same feed twice under different names must not add it twice.
        val subscribed: MutableSet<String> = _library.value.podcasts
            .map { feedKey(it.feedUrl) }
            .toMutableSet()
        // The folders a category in the file creates, carried from one batch to the next the
        // same way the subscriptions are - a folder named by the file once is made once.
        val folders: MutableList<Folder> = _library.value.folders.toMutableList()

        _importProgress.value = OpmlImportProgress(0, total, 0, skipped, 0)
        var unsaved = 0
        var done = 0
        try {
            parsed.feeds.chunked(BATCH_SIZE).forEach { chunk ->
                val results: List<Podcast?> = coroutineScope {
                    chunk.map { feed ->
                        async(Dispatchers.IO) { fetchForImport(feed) }
                    }.awaitAll()
                }
                val fresh: MutableList<Podcast> = mutableListOf()
                chunk.forEachIndexed { index, feed ->
                    val key: String = feedKey(feed.xmlUrl)
                    val podcast: Podcast? = results[index]
                    done++
                    when {
                        key in subscribed -> skipped++
                        podcast != null -> {
                            subscribed.add(key)
                            // The file's own grouping (an <outline> around the feed, which
                            // OpmlHelper hands over as its category) becomes a folder, the
                            // way #EXTGRP does for an imported station list. A flat file has
                            // no category, and its feeds land in no folder.
                            if (feed.category.isNotEmpty()) {
                                podcast.folderId = PodcastFolders.folderIdForName(folders, feed.category)
                            }
                            fresh.add(podcast)
                            added++
                            unsaved++
                        }

                        else -> failed++
                    }
                }
                if (fresh.isNotEmpty()) {
                    // Added to what is in the library now, not to a copy taken before the
                    // import: a subscription removed in between stays removed.
                    _library.value = PodcastLibrary(
                        (_library.value.podcasts + fresh).toMutableList(),
                        folders.toMutableList(),
                    )
                }
                _importProgress.value = OpmlImportProgress(
                    done = done,
                    total = total,
                    added = added,
                    skipped = skipped,
                    failed = failed,
                )
                // Writing the whole library once per feed would make a large import crawl;
                // once per few batches keeps a crash from losing more than those.
                if (unsaved >= SAVE_EVERY) {
                    withContext(Dispatchers.IO) {
                        PodcastStore.saveLibrary(getApplication(), _library.value)
                    }
                    unsaved = 0
                }
            }
        } finally {
            // Whatever arrived before an interruption is kept: the import can be run again and
            // skips what is already subscribed.
            withContext(NonCancellable) {
                withContext(Dispatchers.IO) {
                    PodcastStore.saveLibrary(getApplication(), _library.value)
                }
                _importProgress.value = null
            }
        }
        _notice.value = PodcastNotice.Imported(added = added, skipped = skipped, failed = failed)
    }

    /** Reads the picked file as a subscription list; throws [OpmlHelper.OpmlProblem]. */
    private fun readOpml(uri: Uri): OpmlHelper.Parsed {
        val stream = getApplication<Application>().contentResolver.openInputStream(uri)
            ?: throw OpmlHelper.OpmlProblem(OpmlHelper.Problem.NOT_XML, "unreadable file")
        val bytes: ByteArray = stream.use { input ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read: Int = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                if (out.size() >= MAX_FILE_BYTES) break
            }
            out.toByteArray()
        }
        return OpmlHelper.parseBytes(bytes)
    }

    /* One feed out of an OPML file: null when it cannot be read as a feed. */
    private fun fetchForImport(feed: OpmlHelper.Feed): Podcast? {
        if (!PodcastFeedFetcher.isSupportedAddress(feed.xmlUrl)) return null
        val fetched: PodcastFeedFetcher.Result =
            PodcastFeedFetcher.fetch(feed.xmlUrl, timeoutMs = IMPORT_TIMEOUT_MS)
        if (!fetched.isSuccess) {
            Log.d(tag, "OPML import: ${feed.xmlUrl} not readable - ${fetched.error}")
            return null
        }
        return runCatching { PodcastFeedParser.parse(fetched.xml, feed.xmlUrl) }.getOrElse { error ->
            Log.d(tag, "OPML import: ${feed.xmlUrl} is not a feed - ${error.message}")
            null
        }
    }

    /* ---- refresh ---- */

    private sealed interface FetchOutcome {
        data class Ok(val podcast: Podcast) : FetchOutcome
        data class Failed(val detail: String) : FetchOutcome
    }

    private fun FetchOutcome.podcastOrNull(): Podcast? = (this as? FetchOutcome.Ok)?.podcast

    private suspend fun fetchUpdated(existing: Podcast): FetchOutcome {
        val fetched: PodcastFeedFetcher.Result = withContext(Dispatchers.IO) {
            PodcastFeedFetcher.fetch(existing.feedUrl)
        }
        if (!fetched.isSuccess) return FetchOutcome.Failed(fetched.error)
        return try {
            FetchOutcome.Ok(
                PodcastFeedParser.parse(fetched.xml, existing.feedUrl, existing)
            )
        } catch (e: Exception) {
            FetchOutcome.Failed(e.localizedMessage ?: e.javaClass.simpleName)
        }
    }

    /* ---- storage ---- */

    private fun setRefreshing(podcastUuid: String, value: Boolean) {
        _refreshing.value = if (value) _refreshing.value + podcastUuid
        else _refreshing.value - podcastUuid
    }

    private fun save(library: PodcastLibrary) {
        _library.value = library
        viewModelScope.launch(Dispatchers.IO) {
            PodcastStore.saveLibrary(getApplication(), library)
        }
    }

    /* The same subscription written two ways in two files is still one subscription. */
    private fun feedKey(address: String): String = PodcastSearchClient.feedKey(address)

    private companion object {
        /** Feeds read at once: enough to keep the network busy, few enough to stay polite. */
        const val BATCH_SIZE = 5

        /** Written to the library file after this many new subscriptions. */
        const val SAVE_EVERY = 20

        /** A feed that has not answered in this long is left for the next import. */
        const val IMPORT_TIMEOUT_MS = 10_000

        /** An OPML list is a few kilobytes; anything past this is not one. */
        const val MAX_FILE_BYTES = 8 * 1024 * 1024

        /** A search that has not answered in this long has failed as far as the dialog goes. */
        const val SEARCH_TIMEOUT_SECONDS = 15L
    }
}
