/*
 * PodcastsViewModel.kt
 * Single source of truth for the podcast subscriptions and their refresh state
 *
 * Mirrors StationsViewModel: the file is the storage, this holds what is on screen, and every
 * write goes through here so nothing else has to know about the JSON.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jamal2367.urlradio.podcast.EpisodeProgress
import com.jamal2367.urlradio.podcast.Podcast
import com.jamal2367.urlradio.podcast.PodcastFeedFetcher
import com.jamal2367.urlradio.podcast.PodcastFeedParser
import com.jamal2367.urlradio.podcast.PodcastLibrary
import com.jamal2367.urlradio.podcast.PodcastProgressRepository
import com.jamal2367.urlradio.podcast.PodcastStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Why a feed could not be subscribed. */
enum class FeedProblem {
    INVALID_ADDRESS,
    UNREACHABLE,
    NOT_A_FEED,
    ALREADY_SUBSCRIBED,
}

data class FeedError(val problem: FeedProblem, val detail: String = String())

/** Something the screen should say once - the snackbar. */
sealed interface PodcastNotice {
    data class Added(val title: String) : PodcastNotice
    data class Removed(val title: String) : PodcastNotice
    data class RefreshFailed(val title: String, val detail: String) : PodcastNotice
}

class PodcastsViewModel(application: Application) : AndroidViewModel(application) {

    private val _library = MutableStateFlow(PodcastLibrary())
    val library: StateFlow<PodcastLibrary> = _library.asStateFlow()

    /** Where each episode was left off. Shared with PlayerService, which does the writing. */
    val progress: StateFlow<Map<String, EpisodeProgress>> = PodcastProgressRepository.progress

    /** UUIDs of the feeds being read right now, for their own progress indicator. */
    private val _refreshing = MutableStateFlow<Set<String>>(emptySet())
    val refreshing: StateFlow<Set<String>> = _refreshing.asStateFlow()

    private val _notice = MutableStateFlow<PodcastNotice?>(null)
    val notice: StateFlow<PodcastNotice?> = _notice.asStateFlow()

    init {
        PodcastProgressRepository.ensureLoaded(getApplication())
        viewModelScope.launch {
            val loaded: PodcastLibrary = withContext(Dispatchers.IO) {
                PodcastStore.readLibrary(getApplication())
            }
            _library.value = loaded
        }
    }

    fun consumeNotice() {
        _notice.value = null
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
            (_library.value.podcasts + podcast).toMutableList()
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
                val fetched: PodcastFeedFetcher.Result = withContext(Dispatchers.IO) {
                    PodcastFeedFetcher.fetch(existing.feedUrl)
                }
                if (!fetched.isSuccess) {
                    _notice.value = PodcastNotice.RefreshFailed(existing.title, fetched.error)
                    return@launch
                }
                val refreshed: Podcast = try {
                    PodcastFeedParser.parse(fetched.xml, existing.feedUrl, existing)
                } catch (e: Exception) {
                    _notice.value = PodcastNotice.RefreshFailed(
                        existing.title,
                        e.localizedMessage ?: e.javaClass.simpleName,
                    )
                    return@launch
                }
                val current: PodcastLibrary = _library.value
                val podcasts: MutableList<Podcast> = current.podcasts
                    .map { if (it.uuid == podcastUuid) refreshed else it }
                    .toMutableList()
                save(PodcastLibrary(podcasts))
            } finally {
                setRefreshing(podcastUuid, false)
            }
        }
    }

    fun refreshAll() {
        _library.value.podcasts.forEach { refresh(it.uuid) }
    }

    fun remove(podcastUuid: String) {
        val current: PodcastLibrary = _library.value
        val podcast: Podcast = current.podcast(podcastUuid) ?: return
        val podcasts: MutableList<Podcast> = current.podcasts
            .filterNot { it.uuid == podcastUuid }
            .toMutableList()
        save(PodcastLibrary(podcasts))
        PodcastProgressRepository.forget(getApplication(), podcast.episodes.map { it.id })
        _notice.value = PodcastNotice.Removed(podcast.title)
    }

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
}
