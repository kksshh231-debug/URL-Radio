/*
 * UrlRadioApp.kt
 * The whole app UI: adaptive list/player layout, settings, dialogs
 *
 * On a phone the player sits at the bottom and expands in place. From medium width upwards
 * the same player becomes a permanent second column next to the station list.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.Normalizer
import kotlinx.coroutines.delay
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.core.Station
import com.jamal2367.urlradio.podcast.EpisodeProgress
import com.jamal2367.urlradio.podcast.Podcast
import com.jamal2367.urlradio.podcast.PodcastEpisode
import com.jamal2367.urlradio.podcast.PodcastLibrary
import com.jamal2367.urlradio.podcast.PodcastSearchClient
import com.jamal2367.urlradio.playback.PlaybackUiState
import com.jamal2367.urlradio.recording.RecordingFormat
import com.jamal2367.urlradio.ui.dialogs.FolderDeleteDialog
import com.jamal2367.urlradio.ui.dialogs.FolderManagerDialog
import com.jamal2367.urlradio.ui.player.PlayerPane
import com.jamal2367.urlradio.ui.podcasts.AddFeedDialog
import com.jamal2367.urlradio.ui.podcasts.FeedError
import com.jamal2367.urlradio.ui.podcasts.OpmlImportProgress
import com.jamal2367.urlradio.ui.podcasts.PodcastDetailScreen
import com.jamal2367.urlradio.ui.podcasts.PodcastLibraryScreen
import com.jamal2367.urlradio.ui.podcasts.PodcastNowPlaying
import com.jamal2367.urlradio.ui.podcasts.PodcastSearchOutcome
import com.jamal2367.urlradio.ui.settings.SettingsCallbacks
import com.jamal2367.urlradio.ui.settings.SettingsScreen
import com.jamal2367.urlradio.ui.stations.StationListScreen
import kotlin.time.Duration.Companion.milliseconds

/** Which top-level surface is showing. */
enum class AppScreen { Stations, Podcasts, Settings }

/** The station list shows every station, only the favourites, or one folder. */
private const val LIST_FILTER_FAVORITES: String = StartupFolder.FAVORITES

/**
 * Rotation recreates the activity (see the note on the manifest's activity entry), so the
 * screen has to go through the saved instance state to survive it. Stored by name rather
 * than by ordinal so reordering the entries cannot silently restore the wrong screen.
 */
private val AppScreenSaver = Saver<AppScreen, String>(
    save = { it.name },
    restore = { AppScreen.valueOf(it) },
)

/** Everything the app scaffold needs from the hosting activity. */
data class AppState(
    val stations: List<Station>,
    val folders: List<Folder>,
    val currentStation: Station,
    val playback: PlaybackUiState,
    val expandedStationUuid: String,
    val editStationsEnabled: Boolean,
    val editStreamUrisEnabled: Boolean,
    val showOnboarding: Boolean,
    val hasActiveDownloads: Boolean,
    val versionSummary: String,
    val themeSelection: String,
    val themeLabel: String,
    val largeBuffer: Boolean,
    val recordingFormat: RecordingFormat,
    val recordingBitrate: Int,
    val stationSearchEnabled: Boolean,
    /** The setting that puts a search field above the podcast list, as the station one does. */
    val podcastSearchEnabled: Boolean,
    /** The folder the radio list opens with: empty for everything, "@favorites", or a uuid. */
    val radioStartupFolder: String,
    /** The same for the podcast list. */
    val podcastStartupFolder: String,
    val podcastLibrary: PodcastLibrary,
    /** Whether podcasts.json has been read once - until then the library's empty state waits. */
    val podcastLibraryLoaded: Boolean,
    val podcastProgress: Map<String, EpisodeProgress>,
    val refreshingPodcasts: Set<String>,
    /** Non-null while an OPML file is being read into the library. */
    val podcastImportProgress: OpmlImportProgress?,
    /** The podcast and episode the player holds, for the player UI; null while a station plays. */
    val currentPodcast: Podcast?,
    val currentEpisode: PodcastEpisode?,
    /** The home screen widget's settings, as the widget itself reads them. */
    val widgetOpacity: Int,
    val widgetTheme: String,
    val widgetShowPreviousNext: Boolean,
    val widgetShowFavorite: Boolean,
    val widgetShowSubtitle: Boolean,
)

data class AppActions(
    val onTogglePlayback: (Station) -> Unit,
    val onToggleEditor: (Station) -> Unit,
    val onSaveStation: (Station, String, String) -> Unit,
    val onCancelEdit: () -> Unit,
    val onChangeImage: (Station) -> Unit,
    val onEnterLogoUrl: (Station) -> Unit,
    val onPlaceOnHomeScreen: (Station) -> Unit,
    val onDeleteStation: (Station) -> Unit,
    val onToggleStarred: (Station) -> Unit,
    val onMove: (Int, Int) -> Boolean,
    val onMoveFinished: () -> Unit,
    val onCreateFolder: (String) -> Unit,
    val onRenameFolder: (String, String) -> Unit,
    val onDeleteFolder: (String) -> Unit,
    /** Files a station in a folder; an empty folder uuid takes it out of every folder. */
    val onAssignFolder: (String, String) -> Unit,
    val onAddStation: () -> Unit,
    val onCopy: (CharSequence) -> Unit,
    val onCopyFullHistory: () -> Unit,
    val onShare: (Station) -> Unit,
    val onStartSleepTimer: (Long) -> Unit,
    val onCancelSleepTimer: () -> Unit,
    /** Starts recording; with a duration greater than zero it stops on its own after that long. */
    val onStartRecording: (Long) -> Unit,
    val onStopRecording: () -> Unit,
    val settings: SettingsCallbacks,
    val podcasts: PodcastActions,
)

/** Everything the podcast screens and the player need from the hosting activity. */
data class PodcastActions(
    /** Answers null once the feed is subscribed, otherwise why it is not. */
    val onAddFeed: suspend (String) -> FeedError?,
    /** Looks a name up in the podcast catalogue: the shows it knows, or why none came back. */
    val onSearchPodcasts: suspend (String) -> PodcastSearchOutcome,
    val onRefresh: (String) -> Unit,
    val onRemove: (String) -> Unit,
    /** Stars a subscription, or takes the star off again. */
    val onToggleStarred: (String) -> Unit,
    val onToggleEpisode: (Podcast, PodcastEpisode) -> Unit,
    /** Opens the file picker for an OPML subscription list. */
    val onImportOpml: () -> Unit,
    /* Podcast folders, the same four operations the station folders have. */
    val onCreateFolder: (String) -> Unit,
    val onRenameFolder: (String, String) -> Unit,
    val onDeleteFolder: (String) -> Unit,
    /** Files a subscription in a folder; an empty folder uuid takes it out of every folder. */
    val onAssignFolder: (String, String) -> Unit,
    /** Pauses or resumes what the player holds - the episode the player UI is showing. */
    val onTogglePlayback: () -> Unit,
    val onSeekTo: (Long) -> Unit,
    val onSkipSeconds: (Int) -> Unit,
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun UrlRadioApp(
    state: AppState,
    actions: AppActions,
    isWideLayout: Boolean,
    snackbarHostState: SnackbarHostState,
    dialogs: @Composable () -> Unit,
) {
    var screen by rememberSaveable(stateSaver = AppScreenSaver) {
        mutableStateOf(AppScreen.Stations)
    }
    // Held here rather than inside StationsPane: the compact and the wide layout call that
    // composable from two different places, so a savable inside it would be filed under two
    // different keys and the filter would be dropped on the way from one layout to the other.
    // Everything, the favourites, or one folder (by uuid).
    var listFilter by rememberSaveable { mutableStateOf(FOLDER_FILTER_ALL) }
    // The same for the podcast list: everything, or one folder (by uuid).
    var podcastFolder by rememberSaveable { mutableStateOf(FOLDER_FILTER_ALL) }
    // Both lists are read off the UI thread, so their folders are not there on the first
    // frame. Each tab's fixed startup folder is therefore applied once, as soon as the list it
    // belongs to has been read, and only then - after that the chips are the user's own.
    var radioStartupApplied by rememberSaveable { mutableStateOf(false) }
    var podcastStartupApplied by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.folders, state.radioStartupFolder) {
        if (radioStartupApplied) return@LaunchedEffect
        val resolved = StartupFolder.resolve(
            state.radioStartupFolder,
            state.folders.map { it.uuid },
        )
        // A folder still on its way from storage leaves this waiting. One that was deleted
        // never turns up: the list has already fallen back to everything, which is the
        // answer wanted there too.
        if (resolved != state.radioStartupFolder) return@LaunchedEffect
        listFilter = resolved
        radioStartupApplied = true
    }

    LaunchedEffect(state.podcastLibrary.folders, state.podcastStartupFolder, state.podcastLibraryLoaded) {
        if (podcastStartupApplied) return@LaunchedEffect
        val resolved = StartupFolder.resolve(
            state.podcastStartupFolder,
            state.podcastLibrary.folders.map { it.uuid },
        )
        if (resolved != state.podcastStartupFolder) return@LaunchedEffect
        podcastFolder = resolved
        podcastStartupApplied = true
    }

    // A tap on a chip is the user's own choice of view, so the startup folder stops applying
    // from then on - it belongs to the start of the app, not to a list being read afterwards.
    fun selectRadioFilter(value: String) {
        listFilter = value
        radioStartupApplied = true
    }

    fun selectPodcastFolder(value: String) {
        podcastFolder = value
        podcastStartupApplied = true
    }
    // The add dialog belongs to the podcast screen's + button and to the settings entry that
    // opens it alike, so it is held here rather than inside either one of them.
    var showAddPodcast by rememberSaveable { mutableStateOf(false) }
    // The search in the station list - held here for the same reason as selectedTab.
    var stationQuery by rememberSaveable { mutableStateOf("") }
    // The same for the podcast list's search field.
    var podcastQuery by rememberSaveable { mutableStateOf("") }
    // Which podcast is open, by uuid; empty means the list of subscriptions.
    var podcastUuid by rememberSaveable { mutableStateOf("") }
    var playerExpanded by remember { mutableStateOf(false) }
    // Bumped by every interaction with the expanded player so the idle timer below restarts
    // rather than closing the panel while the user is still working in it.
    var playerActivity by remember { mutableIntStateOf(0) }
    var metadataIndex by remember { mutableIntStateOf(-1) }
    var showSleepTimerPicker by remember { mutableStateOf(false) }
    var showRecordingTimerPicker by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Station?>(null) }

    // Metadata carousel index follows the newest entry unless the user paged away.
    val historySize = state.playback.metadataHistory.size
    val effectiveMetadataIndex = if (metadataIndex in 0 until historySize) metadataIndex
    else historySize - 1

    // Back first collapses the expanded player, then leaves a podcast, then settings, matching
    // the old onBackPressed behavior of minimizing the sheet before the activity handled back.
    BackHandler(enabled = playerExpanded || screen != AppScreen.Stations || podcastUuid.isNotEmpty()) {
        when {
            playerExpanded -> playerExpanded = false
            screen == AppScreen.Podcasts && podcastUuid.isNotEmpty() -> podcastUuid = ""
            else -> screen = AppScreen.Stations
        }
    }

    LaunchedEffect(playerExpanded, playerActivity) {
        if (!playerExpanded) return@LaunchedEffect
        delay(5_000.milliseconds)
        playerExpanded = false
    }

    // What the player shows while a podcast episode plays. Null while a station is loaded, and
    // null as well once the episode has left the library (unsubscribed) - the player then falls
    // back to its station view rather than showing a title nothing can open any more.
    val podcastNowPlaying: PodcastNowPlaying? = remember(state.currentPodcast, state.currentEpisode) {
        val podcast = state.currentPodcast
        val episode = state.currentEpisode
        if (podcast != null && episode != null) {
            PodcastNowPlaying(
                episodeId = episode.id,
                title = episode.displayTitle(),
                podcastTitle = podcast.title,
                imageUrl = episode.displayImage(podcast.imageUrl),
            )
        } else {
            null
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (screen == AppScreen.Settings) {
                MediumFlexibleTopAppBar(
                    title = { Text(stringResource(R.string.fragment_settings_title)) },
                    navigationIcon = {
                        IconButton(onClick = { screen = AppScreen.Stations }) {
                            Icon(
                                painter = painterResource(R.drawable.ic_chevron_left_24dp),
                                contentDescription = null,
                            )
                        }
                    },
                    scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(
                        rememberTopAppBarState()
                    ),
                )
            }
        },
    ) { padding ->
        if (screen == AppScreen.Settings) {
            // Settings take the whole window in both layouts. Squeezing them into the wide
            // layout's side column left the station list visible next to a top app bar that
            // spans the full width, which read as a broken screen rather than a second pane.
            //
            // Not wrapped in a verticalScroll Column: SettingsScreen is a LazyColumn and
            // scrolls itself. Nesting the two measured it with an unbounded height, which
            // crashed the moment settings were opened in landscape.
            SettingsScreen(
                versionSummary = state.versionSummary,
                themeSelection = state.themeSelection,
                themeLabel = state.themeLabel,
                largeBuffer = state.largeBuffer,
                recordingFormat = state.recordingFormat,
                recordingBitrate = state.recordingBitrate,
                stationSearchEnabled = state.stationSearchEnabled,
                podcastSearchEnabled = state.podcastSearchEnabled,
                radioStartupFolder = state.radioStartupFolder,
                radioFolders = state.folders,
                podcastStartupFolder = state.podcastStartupFolder,
                podcastFolders = state.podcastLibrary.folders,
                editStations = state.editStationsEnabled,
                editStreamUris = state.editStreamUrisEnabled,
                widgetOpacity = state.widgetOpacity,
                widgetTheme = state.widgetTheme,
                widgetShowPreviousNext = state.widgetShowPreviousNext,
                widgetShowFavorite = state.widgetShowFavorite,
                widgetShowSubtitle = state.widgetShowSubtitle,
                callbacks = actions.settings,
                onOpenPodcastSearch = { showAddPodcast = true },
                contentPadding = padding,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (isWideLayout) {
            // The second column only earns its 400dp when there is something to put in it.
            // With an empty collection there is no station to play, so the column is dropped
            // and the station pane - onboarding, at that point - gets the whole window.
            // Also shown while a podcast plays: someone can have no station at all and still be
            // in the middle of an episode, and the panel is the only way to pause it.
            val showSidePane = !state.showOnboarding || podcastNowPlaying != null

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = padding.calculateBottomPadding())
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    ContentPane(
                        state = state,
                        actions = actions,
                        screen = screen,
                        filter = listFilter,
                        onFilterChange = { selectRadioFilter(it) },
                        query = stationQuery,
                        onQueryChange = { stationQuery = it },
                        podcastUuid = podcastUuid,
                        onOpenPodcast = { podcastUuid = it },
                        onClosePodcast = { podcastUuid = "" },
                        podcastFolder = podcastFolder,
                        onPodcastFolderChange = { selectPodcastFolder(it) },
                        podcastQuery = podcastQuery,
                        onPodcastQueryChange = { podcastQuery = it },
                        onAddPodcast = { showAddPodcast = true },
                        onOpenSettings = { screen = AppScreen.Settings },
                        onOpenPodcasts = { screen = AppScreen.Podcasts },
                        onOpenRadio = { screen = AppScreen.Stations },
                        onDeleteRequest = { pendingDelete = it },
                    )
                }
                if (showSidePane) {
                    Surface(
                        tonalElevation = 3.dp,
                        modifier = Modifier
                            .width(400.dp)
                            .fillMaxHeight(),
                    ) {
                        Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                            PlayerPane(
                                station = state.currentStation,
                                podcast = podcastNowPlaying,
                                playback = state.playback,
                                expanded = true,
                                metadataIndex = effectiveMetadataIndex,
                                onToggleExpanded = {},
                                onSetExpanded = {},
                                onTogglePlayback = { actions.podcasts.onTogglePlayback() },
                                onPreviousMetadata = {
                                    metadataIndex = previousIndex(effectiveMetadataIndex, historySize)
                                },
                                onNextMetadata = {
                                    metadataIndex = nextIndex(effectiveMetadataIndex, historySize)
                                },
                                onCopy = actions.onCopy,
                                onCopyFullHistory = actions.onCopyFullHistory,
                                onShare = { actions.onShare(state.currentStation) },
                                onStartSleepTimer = { showSleepTimerPicker = true },
                                onCancelSleepTimer = actions.onCancelSleepTimer,
                                onStartRecording = { actions.onStartRecording(0L) },
                                onStartRecordingWithTimer = { showRecordingTimerPicker = true },
                                onStopRecording = actions.onStopRecording,
                                onSeekTo = actions.podcasts.onSeekTo,
                                onSkipSeconds = actions.podcasts.onSkipSeconds,
                                modifier = Modifier.padding(top = padding.calculateTopPadding()),
                            )
                        }
                    }
                }
            }
        } else {
            // The scaffold reports the system bar insets but does not apply them, so the
            // bottom inset is consumed here - otherwise the player and the floating
            // toolbar end up underneath the gesture bar.
            //
            // The player floats above the list and nothing ever passes behind or below it.
            // The list is given the player's whole footprint, margins included, as bottom
            // padding on its container rather than as content padding: content padding only
            // decides where the list comes to rest at its end, so a card being scrolled past
            // would still be drawn underneath the player on its way out.
            val density = LocalDensity.current
            var playerHeight by remember { mutableStateOf(0.dp) }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = padding.calculateBottomPadding())
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 58.dp)
                ) {
                    ContentPane(
                        state = state,
                        actions = actions,
                        screen = screen,
                        filter = listFilter,
                        onFilterChange = { selectRadioFilter(it) },
                        query = stationQuery,
                        onQueryChange = { stationQuery = it },
                        podcastUuid = podcastUuid,
                        onOpenPodcast = { podcastUuid = it },
                        onClosePodcast = { podcastUuid = "" },
                        podcastFolder = podcastFolder,
                        onPodcastFolderChange = { selectPodcastFolder(it) },
                        podcastQuery = podcastQuery,
                        onPodcastQueryChange = { podcastQuery = it },
                        onAddPodcast = { showAddPodcast = true },
                        onOpenSettings = { screen = AppScreen.Settings },
                        onOpenPodcasts = { screen = AppScreen.Podcasts },
                        onOpenRadio = { screen = AppScreen.Stations },
                        onDeleteRequest = { pendingDelete = it },
                    )
                }
                // The player is hidden entirely while onboarding is showing, which is
                // what the old bottom sheet did through STATE_HIDDEN.
                AnimatedVisibility(
                    visible = !state.showOnboarding || podcastNowPlaying != null,
                    // Grows out of the bottom edge. The default for a Box-hosted
                    // AnimatedVisibility expands from the top-start corner instead.
                    enter = fadeIn() + expandVertically(expandFrom = Alignment.Bottom),
                    exit = fadeOut() + shrinkVertically(shrinkTowards = Alignment.Bottom),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        tonalElevation = 4.dp,
                        shadowElevation = 6.dp,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .onSizeChanged {
                                playerHeight = with(density) { it.height.toDp() }
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        PlayerPane(
                            station = state.currentStation,
                            podcast = podcastNowPlaying,
                            playback = state.playback,
                            expanded = playerExpanded,
                            metadataIndex = effectiveMetadataIndex,
                            onToggleExpanded = {
                                playerExpanded = !playerExpanded
                                playerActivity++
                            },
                            onSetExpanded = {
                                playerExpanded = it
                                playerActivity++
                            },
                            onTogglePlayback = {
                                if (podcastNowPlaying != null) actions.podcasts.onTogglePlayback()
                                else actions.onTogglePlayback(state.currentStation)
                                playerActivity++
                            },
                            onPreviousMetadata = {
                                metadataIndex = previousIndex(effectiveMetadataIndex, historySize)
                                playerActivity++
                            },
                            onNextMetadata = {
                                metadataIndex = nextIndex(effectiveMetadataIndex, historySize)
                                playerActivity++
                            },
                            onCopy = {
                                actions.onCopy(it)
                                playerActivity++
                            },
                            onCopyFullHistory = {
                                actions.onCopyFullHistory()
                                playerActivity++
                            },
                            onShare = { actions.onShare(state.currentStation) },
                            onStartSleepTimer = { showSleepTimerPicker = true },
                            onCancelSleepTimer = actions.onCancelSleepTimer,
                            onStartRecording = { actions.onStartRecording(0L) },
                            onStartRecordingWithTimer = { showRecordingTimerPicker = true },
                            onStopRecording = actions.onStopRecording,
                            onSeekTo = actions.podcasts.onSeekTo,
                            onSkipSeconds = actions.podcasts.onSkipSeconds,
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { station ->
        com.jamal2367.urlradio.ui.dialogs.ConfirmDialog(
            message = "${stringResource(R.string.dialog_yes_no_message_remove_station)}\n\n- ${station.name}",
            confirmLabel = stringResource(R.string.dialog_yes_no_positive_button_remove_station),
            onConfirm = { actions.onDeleteStation(station) },
            onDismiss = { pendingDelete = null },
        )
    }

    if (showSleepTimerPicker) {
        SleepTimerPicker(
            onConfirm = { millis ->
                actions.onStartSleepTimer(millis)
                showSleepTimerPicker = false
            },
            onDismiss = { showSleepTimerPicker = false },
        )
    }

    if (showRecordingTimerPicker) {
        TimerPicker(
            title = stringResource(R.string.descr_expanded_player_recording_timer_button),
            initialMinute = 30,
            onConfirm = { millis ->
                // 00:00 means no timer: the picker adds a second to every value, see TimerPicker
                actions.onStartRecording(if (millis > 1000L) millis else 0L)
                showRecordingTimerPicker = false
            },
            onDismiss = { showRecordingTimerPicker = false },
        )
    }

    // Adding a podcast: the podcast screen's "+" and the settings entry both open this one
    // dialog, which is where a name search, a feed address and a whole OPML list live - the
    // counterpart of the radio's find dialog with its M3U import.
    if (showAddPodcast) {
        AddFeedDialog(
            subscribedFeedUrls = remember(state.podcastLibrary) {
                state.podcastLibrary.podcasts
                    .map { PodcastSearchClient.feedKey(it.feedUrl) }
                    .toSet()
            },
            onSubmit = actions.podcasts.onAddFeed,
            onSearch = actions.podcasts.onSearchPodcasts,
            onImportOpml = {
                showAddPodcast = false
                actions.podcasts.onImportOpml()
            },
            onDismiss = { showAddPodcast = false },
        )
    }

    dialogs()
}

/*
 * The list side of the window: the stations, or - once the podcast side is chosen - the
 * subscriptions and the episodes of one feed. Both layouts host this, so the two screens
 * behave the same in landscape as in portrait.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ContentPane(
    state: AppState,
    actions: AppActions,
    screen: AppScreen,
    filter: String,
    onFilterChange: (String) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    podcastUuid: String,
    onOpenPodcast: (String) -> Unit,
    onClosePodcast: () -> Unit,
    podcastFolder: String,
    onPodcastFolderChange: (String) -> Unit,
    podcastQuery: String,
    onPodcastQueryChange: (String) -> Unit,
    onAddPodcast: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPodcasts: () -> Unit,
    onOpenRadio: () -> Unit,
    onDeleteRequest: (Station) -> Unit,
) {
    if (screen != AppScreen.Podcasts) {
        StationsPane(
            state = state,
            actions = actions,
            filter = filter,
            onFilterChange = onFilterChange,
            query = query,
            onQueryChange = onQueryChange,
            onOpenSettings = onOpenSettings,
            onOpenPodcasts = onOpenPodcasts,
            onDeleteRequest = onDeleteRequest,
        )
        return
    }

    // Same margins as the station list, so both screens line up.
    val listPadding = PaddingValues(
        start = 12.dp,
        end = 12.dp,
        // No top inset: AppHeader takes the status bar inset and the gap under it itself,
        // exactly as on the station list, so the two screens start at the same height.
        top = 0.dp,
        bottom = 30.dp,
    )
    val podcast: Podcast? = state.podcastLibrary.podcast(podcastUuid)
    val playingEpisodeId: String = state.currentEpisode?.id ?: ""
    if (podcast != null) {
        PodcastDetailScreen(
            podcast = podcast,
            folders = state.podcastLibrary.folders,
            progress = state.podcastProgress,
            refreshing = podcast.uuid in state.refreshingPodcasts,
            playingEpisodeId = playingEpisodeId,
            isPlaying = state.playback.isPlaying,
            contentPadding = listPadding,
            onBack = onClosePodcast,
            onToggleEpisode = { episode -> actions.podcasts.onToggleEpisode(podcast, episode) },
            onRefresh = { actions.podcasts.onRefresh(podcast.uuid) },
            onToggleStarred = { actions.podcasts.onToggleStarred(podcast.uuid) },
            onRemove = {
                actions.podcasts.onRemove(podcast.uuid)
                onClosePodcast()
            },
            onAssignFolder = { folderUuid -> actions.podcasts.onAssignFolder(podcast.uuid, folderUuid) },
            onOpenRadio = onOpenRadio,
            onOpenSettings = onOpenSettings,
        )
    } else {
        PodcastLibraryScreen(
            podcasts = state.podcastLibrary.podcasts,
            folders = state.podcastLibrary.folders,
            libraryLoaded = state.podcastLibraryLoaded,
            folderFilter = podcastFolder,
            onFolderFilterChange = onPodcastFolderChange,
            podcastSearchEnabled = state.podcastSearchEnabled,
            query = podcastQuery,
            onQueryChange = onPodcastQueryChange,
            progress = state.podcastProgress,
            refreshing = state.refreshingPodcasts,
            importProgress = state.podcastImportProgress,
            playingEpisodeId = playingEpisodeId,
            isPlaying = state.playback.isPlaying,
            contentPadding = listPadding,
            onAddFeed = onAddPodcast,
            onOpenPodcast = { opened -> onOpenPodcast(opened.uuid) },
            onToggleEpisode = actions.podcasts.onToggleEpisode,
            onRefresh = { refreshed -> actions.podcasts.onRefresh(refreshed.uuid) },
            onToggleStarred = { starred -> actions.podcasts.onToggleStarred(starred.uuid) },
            onRemove = { removed -> actions.podcasts.onRemove(removed.uuid) },
            onCreateFolder = actions.podcasts.onCreateFolder,
            onRenameFolder = actions.podcasts.onRenameFolder,
            onDeleteFolder = actions.podcasts.onDeleteFolder,
            onAssignFolder = actions.podcasts.onAssignFolder,
            onOpenRadio = onOpenRadio,
            onOpenSettings = onOpenSettings,
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StationsPane(
    state: AppState,
    actions: AppActions,
    filter: String,
    onFilterChange: (String) -> Unit,
    query: String,
    onQueryChange: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPodcasts: () -> Unit,
    onDeleteRequest: (Station) -> Unit,
) {
    val selectedFolder: Folder? = state.folders.firstOrNull { it.uuid == filter }
    val folderSizes: Map<String, Int> = remember(state.stations) {
        state.stations.groupingBy { it.folderId }.eachCount()
    }
    // The numbers on the row's two fixed chips: everything the list holds, and how much of it
    // is starred - the folders carry their own counts in the same shape.
    val favoriteCount: Int = remember(state.stations) { state.stations.count { it.starred } }
    var showFolderManager by remember { mutableStateOf(false) }
    var pendingFolderDelete by remember { mutableStateOf<Folder?>(null) }
    // The station whose folder is being picked from its "⋮" menu. Holds the station itself
    // rather than its uuid so the dialog can show which folder it is filed in right now.
    var filingStation by remember { mutableStateOf<Station?>(null) }
    // The chip row's own way of managing a folder without opening the manager: a long press on
    // a folder asks to rename or delete it. Making a folder lives in the manager dialog.
    var folderToEdit by remember { mutableStateOf<Folder?>(null) }

    // Favourites are always sorted to the front of the collection (see
    // CollectionHelper.sortCollection), so that list is a plain prefix of state.stations and
    // its indices line up with the full list. A folder is picked out by membership instead,
    // which keeps no such property -- hence reorderEnabled below.
    val filterStations = when {
        filter == LIST_FILTER_FAVORITES -> state.stations.filter { it.starred }
        selectedFolder != null -> state.stations.filter { it.folderId == selectedFolder.uuid }
        else -> state.stations
    }
    // The search matches the name, which also holds the #tags, ignoring case and accents.
    // A search does not keep that prefix property, so reordering is off while it is active.
    // Switched off in the settings: no field, and a term still typed in it filters nothing.
    val searchTerm = if (state.stationSearchEnabled) query.trim() else ""
    val visibleStations = if (searchTerm.isEmpty()) filterStations
        else filterStations.filter { matchesSearch(it.name, searchTerm) }

    // Same rule as the player's playback button and border: the current station's own
    // accent color, but only while it's actually playing -- once stopped this goes back to
    // primary instead of staying tinted for a station no longer live.
    val accentColor = if (state.playback.isPlaying && state.currentStation.imageColor != -1) {
        Color(state.currentStation.imageColor)
    } else {
        MaterialTheme.colorScheme.primary
    }

    // The header is shared with the podcast screen (AppHeader): the switch and the settings
    // button are in the same place on both, and this screen's own row under it holds the
    // add button and the filter chips. The filter drops out during onboarding -- there is
    // nothing to filter yet -- but the add button and settings stay, because adding the first
    // station is the whole point of that screen.
    val topBar: @Composable (Modifier) -> Unit = { rowModifier ->
        // No status bar padding here: AppHeader takes that inset once, for both screens, so
        // the switch sits at the same height whichever one is showing.
        Column(modifier = rowModifier) {
            AppHeader(
                podcastsSelected = false,
                onSelectRadio = {},
                onSelectPodcasts = onOpenPodcasts,
                onOpenSettings = onOpenSettings,
                accentColor = accentColor,
            ) {
                HeaderCircleButton(
                    icon = R.drawable.ic_add_24dp,
                    contentDescription = stringResource(R.string.dialog_find_station_title),
                    onClick = actions.onAddStation,
                )
                if (!state.showOnboarding) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppHeaderSpec.ControlGap),
                        modifier = Modifier.weight(1f),
                    ) {
                        FolderChipRow(
                            folders = state.folders,
                            selectedFilter = filter,
                            counts = folderSizes,
                            accentColor = accentColor,
                            allLabel = stringResource(R.string.tab_stations_all),
                            onSelectFilter = onFilterChange,
                            onFolderLongPress = { folderToEdit = it },
                            modifier = Modifier.weight(1f),
                            allCount = state.stations.size,
                        ) {
                            FolderChip(
                                label = folderChipLabel(stringResource(R.string.tab_stations_favorites), favoriteCount),
                                selected = filter == LIST_FILTER_FAVORITES,
                                onClick = { onFilterChange(LIST_FILTER_FAVORITES) },
                                accentColor = accentColor,
                            )
                        }
                        // Renaming and deleting folders also live behind this button, which is
                        // what the podcast row has in the same place.
                        HeaderCircleButton(
                            icon = R.drawable.ic_folder_24dp,
                            contentDescription = stringResource(R.string.folders_title),
                            onClick = { showFolderManager = true },
                        )
                    }
                } else {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
            // Only worth showing once there is something to search through.
            if (state.stationSearchEnabled && !state.showOnboarding && state.stations.size > 1) {
                ListSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    hint = stringResource(R.string.stations_search_hint),
                    clearDescription = stringResource(R.string.stations_search_clear),
                    // The header already leaves AppHeaderSpec.BottomGap below itself; this
                    // adds the smaller gap the search field wants over a list card.
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }
        }
    }

    if (filter == LIST_FILTER_FAVORITES && filterStations.isEmpty() && !state.showOnboarding) {
        // A static message, not a scrolling list -- there is nothing here for the header to
        // scroll away from, so it stays fixed above it like it used to everywhere.
        Column(modifier = Modifier.fillMaxSize()) {
            topBar(Modifier.padding(horizontal = 12.dp))

            Box(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.stations_favorites_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                )
            }
        }
    } else {
        StationListScreen(
            stations = visibleStations,
            playingStationUuid = if (state.playback.isPlaying) state.playback.stationUuid else "",
            expandedStationUuid = state.expandedStationUuid,
            editStationsEnabled = state.editStationsEnabled,
            editStreamUrisEnabled = state.editStreamUrisEnabled,
            showOnboarding = state.showOnboarding,
            hasActiveDownloads = state.hasActiveDownloads,
            folders = state.folders,
            onTogglePlayback = actions.onTogglePlayback,
            onToggleEditor = actions.onToggleEditor,
            onSaveStation = actions.onSaveStation,
            onCancelEdit = actions.onCancelEdit,
            onChangeImage = actions.onChangeImage,
            onEnterLogoUrl = actions.onEnterLogoUrl,
            onPlaceOnHomeScreen = actions.onPlaceOnHomeScreen,
            onDeleteRequest = onDeleteRequest,
            onToggleStarred = actions.onToggleStarred,
            onAssignFolder = { station, folderUuid -> actions.onAssignFolder(station.uuid, folderUuid) },
            onMoveToFolderRequest = { filingStation = it },
            onMove = actions.onMove,
            onMoveFinished = actions.onMoveFinished,
            reorderEnabled = searchTerm.isEmpty() && selectedFolder == null && filter != LIST_FILTER_FAVORITES,
            emptyMessage = when {
                searchTerm.isNotEmpty() -> stringResource(R.string.stations_search_no_results, searchTerm)
                selectedFolder != null -> stringResource(R.string.folder_empty_message)
                else -> null
            },
            contentPadding = PaddingValues(
                start = 12.dp,
                end = 12.dp,
                // The header carries the status bar inset and the gap under it itself, so the
                // list adds nothing on top -- the station list starts exactly where the
                // podcast list does.
                top = 0.dp,
                // No room reserved for the player here: the list's container already
                // stops above it.
                bottom = 30.dp,
            ),
            // Scrolls away with the rest of the list instead of staying pinned above it --
            // that pin was the point being complained about. Onboarding has no scrolling
            // content to speak of, so StationListScreen keeps it fixed there instead; this
            // same lambda covers both, with no horizontal padding of its own so the list's
            // contentPadding is the single source of that margin when it lands as a row.
            header = { topBar(Modifier) },
        )
    }

    if (showFolderManager) {
        FolderManagerDialog(
            folders = state.folders,
            stationCounts = folderSizes,
            onCreate = actions.onCreateFolder,
            onRename = actions.onRenameFolder,
            onDelete = { folderUuid ->
                // The dialog stays open behind the confirmation, and a folder that was just
                // renamed there is looked up again by its uuid rather than by a stale copy.
                pendingFolderDelete = state.folders.firstOrNull { it.uuid == folderUuid }
            },
            onDismiss = { showFolderManager = false },
        )
    }

    // Filing one station from its "⋮" menu: the same picker the subscription card opens,
    // listing "no folder" first so a station can be taken back out again.
    filingStation?.let { station ->
        FolderPickerDialog(
            title = stringResource(R.string.podcast_move_to_folder),
            folders = state.folders,
            selectedFolderId = station.folderId,
            onSelect = { folderUuid ->
                actions.onAssignFolder(station.uuid, folderUuid)
                filingStation = null
            },
            onDismiss = { filingStation = null },
        )
    }

    pendingFolderDelete?.let { folder ->
        FolderDeleteDialog(
            folderName = folder.name,
            onConfirm = {
                // A folder that is being emptied from view must not leave the list pointing
                // at a filter that no longer exists.
                if (filter == folder.uuid) onFilterChange(FOLDER_FILTER_ALL)
                actions.onDeleteFolder(folder.uuid)
            },
            onDismiss = { pendingFolderDelete = null },
        )
    }

    // Long-pressing a folder chip: rename it here, or delete it through the same confirmation
    // the folder manager uses.
    folderToEdit?.let { folder ->
        FolderNameDialog(
            title = stringResource(R.string.folder_rename),
            initialName = folder.name,
            takenNames = state.folders.filter { it.uuid != folder.uuid }.map { it.name },
            confirmLabel = stringResource(R.string.folder_rename_save),
            onConfirm = { name -> actions.onRenameFolder(folder.uuid, name) },
            onDelete = {
                folderToEdit = null
                pendingFolderDelete = folder
            },
            onDismiss = { folderToEdit = null },
        )
    }
}


/* True when every word of the search term occurs in the name - "jazz bay" finds "Bayern Jazz". */
private fun matchesSearch(name: String, term: String): Boolean {
    val normalizedName: String = normalizeForSearch(name)
    return normalizeForSearch(term).split(' ').filter { it.isNotEmpty() }.all { normalizedName.contains(it) }
}

/* Lowercase and without accents, so "Ö1" is found by "o1" and "Café" by "cafe". */
private fun normalizeForSearch(text: String): String =
    Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerPicker(onConfirm: (Long) -> Unit, onDismiss: () -> Unit) {
    // Defaults to one minute, 24-hour clock -- same as the old MaterialTimePicker setup.
    TimerPicker(
        title = stringResource(R.string.descr_expanded_player_sleep_timer_start_button),
        initialMinute = 1,
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}

/* Asks for a duration in hours and minutes - used by the sleep timer and the recording timer. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerPicker(
    title: String,
    initialMinute: Int,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val timeState = rememberTimePickerState(initialHour = 0, initialMinute = initialMinute, is24Hour = true)
    TimePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val millis = timeState.hour * 3_600_000L + timeState.minute * 60_000L + 1000L
                onConfirm(millis)
            }) { Text(stringResource(R.string.dialog_generic_button_okay)) }
        },
        title = { Text(title) },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_generic_button_cancel))
            }
        },
    ) {
        TimePicker(state = timeState)
    }
}

private fun previousIndex(current: Int, size: Int): Int =
    if (size <= 0) -1 else if (current > 0) current - 1 else size - 1

private fun nextIndex(current: Int, size: Int): Int =
    if (size <= 0) -1 else if (current < size - 1) current + 1 else 0
