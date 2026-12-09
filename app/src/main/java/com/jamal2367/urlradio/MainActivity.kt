/*
 * MainActivity.kt
 * The single activity. Hosts the Compose UI and owns the playback connection.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.ActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.WindowHeightSizeClass
import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.jamal2367.urlradio.core.Station
import com.jamal2367.urlradio.helpers.AppThemeHelper
import com.jamal2367.urlradio.helpers.BackupHelper
import com.jamal2367.urlradio.helpers.CollectionHelper
import com.jamal2367.urlradio.helpers.DownloadHelper
import com.jamal2367.urlradio.helpers.FileHelper
import com.jamal2367.urlradio.helpers.ImportHelper
import com.jamal2367.urlradio.helpers.PreferencesHelper
import com.jamal2367.urlradio.widget.RadioWidget
import com.jamal2367.urlradio.widget.WidgetTheme
import com.jamal2367.urlradio.helpers.ShortcutHelper
import com.jamal2367.urlradio.helpers.UpdateCheckHelper
import com.jamal2367.urlradio.helpers.UserMessages
import com.jamal2367.urlradio.playback.PlaybackConnection
import com.jamal2367.urlradio.playback.RecordingEvent
import com.jamal2367.urlradio.podcast.Podcast
import com.jamal2367.urlradio.podcast.OpmlHelper
import com.jamal2367.urlradio.podcast.PodcastEpisode
import com.jamal2367.urlradio.podcast.PodcastProgressRepository
import com.jamal2367.urlradio.podcast.PodcastProgressRules
import com.jamal2367.urlradio.recording.RecordingStorage
import com.jamal2367.urlradio.ui.AppActions
import com.jamal2367.urlradio.ui.AppState
import com.jamal2367.urlradio.ui.PodcastActions
import com.jamal2367.urlradio.ui.UrlRadioApp
import com.jamal2367.urlradio.ui.dialogs.AddStationDialog
import com.jamal2367.urlradio.ui.dialogs.ConfirmDialog
import com.jamal2367.urlradio.ui.dialogs.ErrorDialog
import com.jamal2367.urlradio.ui.dialogs.FindStationDialog
import com.jamal2367.urlradio.ui.dialogs.LogoUrlDialog
import com.jamal2367.urlradio.ui.dialogs.StationSearchViewModel
import com.jamal2367.urlradio.ui.podcasts.PodcastNotice
import com.jamal2367.urlradio.ui.podcasts.PodcastsViewModel
import com.jamal2367.urlradio.ui.settings.SettingsCallbacks
import com.jamal2367.urlradio.ui.stations.StationsViewModel
import com.jamal2367.urlradio.ui.theme.UrlRadioTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

class MainActivity : ComponentActivity() {

    private val tag: String = MainActivity::class.java.simpleName

    private lateinit var playback: PlaybackConnection

    /* Set by intents that arrive before the UI is ready. */
    private var pendingImportStations by mutableStateOf<List<Station>>(emptyList())
    private var pendingRestoreUri by mutableStateOf<Uri?>(null)

    /*
     * A playback request from an intent, held until the MediaController is actually
     * connected. Intents are delivered in onCreate/onNewIntent, but the controller is only
     * built in onStart and connects asynchronously, so acting immediately would call into a
     * null controller and silently do nothing. The pre-Compose code had the same ordering
     * requirement and solved it by running handleStartIntent() from setupController().
     */
    private var pendingPlaybackIntent by mutableStateOf<Intent?>(null)

    // ---- activity result launchers ----

    private val pickImageLauncher =
        registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            val stationUuid = imageTargetStationUuid
            imageTargetStationUuid = ""
            if (uri == null || stationUuid.isEmpty()) {
                showMessage(R.string.snackbar_failed_picking_media)
            } else {
                stationsViewModelRef?.setStationImage(uri, stationUuid)
            }
        }
    private var stationSearchEnabled by mutableStateOf(PreferencesHelper.loadStationSearchEnabled())
    private var podcastSearchEnabled by mutableStateOf(PreferencesHelper.loadPodcastListSearchEnabled())
    // What each list opens with. Kept here as well as in the preferences so the settings row
    // says what was just picked without waiting for the app to be restarted.
    private var radioStartupFolder by mutableStateOf(PreferencesHelper.loadRadioStartupFolder())
    private var podcastStartupFolder by mutableStateOf(PreferencesHelper.loadPodcastStartupFolder())

    private var imageTargetStationUuid: String = ""
    private var stationsViewModelRef: StationsViewModel? = null
    private var podcastsViewModelRef: PodcastsViewModel? = null

    private val saveM3uLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            copyExport(result, FileHelper.getM3ulUri(this), R.string.snackbar_save_m3u, "M3U")
        }

    private val savePlsLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            copyExport(result, FileHelper.getPlsqlUri(this), R.string.snackbar_save_pls, "PLS")
        }

    private val backupLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val target = result.data?.data
            if (result.resultCode == RESULT_OK && target != null) {
                BackupHelper.backup(this, target) { message -> UserMessages.notify(message) }
            } else {
                Log.w(tag, "Station backup failed.")
            }
        }

    private val restoreLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val source = result.data?.data
            if (result.resultCode == RESULT_OK && source != null) {
                pendingRestoreUri = source
            }
        }

    private val importPlaylistLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val source = result.data?.data
            if (result.resultCode == RESULT_OK && source != null) {
                importPlaylist(source)
            } else {
                Log.w(tag, "Playlist import cancelled.")
            }
        }

    private val importOpmlLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val source = result.data?.data
            if (result.resultCode == RESULT_OK && source != null) {
                podcastsViewModelRef?.importOpml(source)
            } else {
                Log.w(tag, "OPML import cancelled.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // house-keeping for installs that predate the current version
        if (PreferencesHelper.isHouseKeepingNecessary()) {
            ImportHelper.removeDefaultStationImageUris(this)
            if (PreferencesHelper.loadCollectionSize() != -1) {
                PreferencesHelper.saveEditStationsEnabled(true)
            }
            PreferencesHelper.saveHouseKeepingNecessaryState()
        }

        FileHelper.createNoMediaFile(getExternalFilesDir(null))

        playback = PlaybackConnection(applicationContext, lifecycleScope)

        // where podcast episodes were left off - read once, then kept in step in memory and
        // written back by the player service as playback moves
        PodcastProgressRepository.ensureLoaded(applicationContext)

        // volume keys control the music stream, as before
        volumeControlStream = android.media.AudioManager.STREAM_MUSIC

        setContent { AppRoot() }

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        playback.connect()
    }

    override fun onStop() {
        super.onStop()
        playback.release()
    }

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    @Composable
    private fun AppRoot() {
        val stationsViewModel: StationsViewModel = viewModel()
        val searchViewModel: StationSearchViewModel = viewModel()
        val podcastsViewModel: PodcastsViewModel = viewModel()
        stationsViewModelRef = stationsViewModel
        podcastsViewModelRef = podcastsViewModel

        val collection by stationsViewModel.collection.collectAsStateWithLifecycle()
        val playbackState by playback.state.collectAsStateWithLifecycle()
        val expandedUuid by stationsViewModel.expandedStationUuid.collectAsStateWithLifecycle()
        val editStations by stationsViewModel.editStationsEnabled.collectAsStateWithLifecycle()
        val editStreamUris by stationsViewModel.editStreamUrisEnabled.collectAsStateWithLifecycle()
        val onboarding by stationsViewModel.showOnboarding.collectAsStateWithLifecycle()
        val downloads by stationsViewModel.hasActiveDownloads.collectAsStateWithLifecycle()
        val searchState by searchViewModel.state.collectAsStateWithLifecycle()
        val podcastLibrary by podcastsViewModel.library.collectAsStateWithLifecycle()
        val podcastLibraryLoaded by podcastsViewModel.libraryLoaded.collectAsStateWithLifecycle()
        val podcastProgress by podcastsViewModel.progress.collectAsStateWithLifecycle()
        val refreshingPodcasts by podcastsViewModel.refreshing.collectAsStateWithLifecycle()
        val podcastImportProgress by podcastsViewModel.importProgress.collectAsStateWithLifecycle()
        val podcastNotice by podcastsViewModel.notice.collectAsStateWithLifecycle()

        // The player holds a podcast episode as the item "podcast:<episode id>"; the library is
        // what turns that back into a title and a cover for the player UI.
        val playingPodcast: Pair<Podcast, PodcastEpisode>? = remember(podcastLibrary, playbackState.stationUuid) {
            if (playbackState.stationUuid.startsWith(Keys.PODCAST_MEDIA_ID_PREFIX)) {
                podcastLibrary.findEpisode(playbackState.stationUuid.removePrefix(Keys.PODCAST_MEDIA_ID_PREFIX))
            } else {
                null
            }
        }

        var themeSelection by remember { mutableStateOf(PreferencesHelper.loadThemeSelection()) }
        var largeBuffer by remember { mutableStateOf(PreferencesHelper.loadLargeBufferSize()) }
        // the home screen widget's own settings - changing one redraws the placed widget at once
        var widgetSettings by remember { mutableStateOf(PreferencesHelper.loadWidgetSettings()) }
        var recordingFormat by remember { mutableStateOf(PreferencesHelper.loadRecordingFormat()) }
        var recordingBitrate by remember { mutableIntStateOf(PreferencesHelper.loadRecordingBitrate()) }
        var showFindDialog by remember { mutableStateOf(false) }
        // the station whose logo address is being entered, by UUID so it survives recreation
        var logoUrlStationUuid by rememberSaveable { mutableStateOf<String?>(null) }
        // Selection of the playlist import dialog. Kept here rather than in the search view
        // model because the imported list does not come from a search.
        var importSelection by remember { mutableStateOf<Set<String>>(emptySet()) }
        var errorDialog by remember { mutableStateOf<Pair<Int, Int>?>(null) }

        // A playlist that just arrived - from the find dialog's M3U button, the settings entry
        // or an opened playlist file - starts with everything ticked: adding a whole file is
        // what the button promises. The list still shows each station, and any of them can be
        // unticked before the one tap that adds them.
        LaunchedEffect(pendingImportStations) {
            importSelection = pendingImportStations.map { it.uuid }.toSet()
        }

        val snackbarHostState = remember { SnackbarHostState() }

        val systemDark = isSystemInDarkTheme()
        val darkTheme = when (themeSelection) {
            Keys.STATE_THEME_LIGHT_MODE -> false
            Keys.STATE_THEME_DARK_MODE -> true
            else -> systemDark
        }

        // The station the player shows: whatever is loaded, else the first in the list.
        val currentStation: Station = remember(collection, playbackState.stationUuid) {
            when {
                playbackState.stationUuid.isNotEmpty() ->
                    CollectionHelper.getStation(collection, playbackState.stationUuid)

                collection.stations.isNotEmpty() -> collection.stations.first()
                else -> Station()
            }
        }

        val connectionFailed = stringResource(R.string.snackbar_connection_failed)
        LaunchedEffect(playbackState.errorEvent) {
            if (playbackState.errorEvent != null) {
                snackbarHostState.showSnackbar(connectionFailed)
                playback.consumeError()
            }
        }

        val recordingFailed = stringResource(R.string.snackbar_recording_failed)
        LaunchedEffect(playbackState.recordingEvent) {
            when (val event = playbackState.recordingEvent) {
                is RecordingEvent.Saved -> {
                    val folder = RecordingStorage.folderDescription(this@MainActivity)
                    playback.consumeRecordingEvent()
                    snackbarHostState.showSnackbar(getString(R.string.snackbar_recording_saved, folder, event.fileName))
                }
                RecordingEvent.Failed -> {
                    playback.consumeRecordingEvent()
                    snackbarHostState.showSnackbar(recordingFailed)
                }
                null -> Unit
            }
        }

        LaunchedEffect(podcastNotice) {
            when (val notice = podcastNotice) {
                is PodcastNotice.Added ->
                    snackbarHostState.showSnackbar(getString(R.string.snackbar_podcast_added, notice.title))
                is PodcastNotice.Removed ->
                    snackbarHostState.showSnackbar(getString(R.string.snackbar_podcast_removed, notice.title))
                is PodcastNotice.RefreshFailed ->
                    snackbarHostState.showSnackbar(getString(R.string.snackbar_podcast_refresh_failed, notice.title))
                is PodcastNotice.Imported ->
                    snackbarHostState.showSnackbar(
                        getString(
                            R.string.snackbar_podcast_opml_imported,
                            notice.added,
                            notice.skipped,
                            notice.failed,
                        )
                    )
                is PodcastNotice.ImportFailed ->
                    snackbarHostState.showSnackbar(
                        getString(
                            when (notice.problem) {
                                OpmlHelper.Problem.NOT_XML -> R.string.snackbar_podcast_opml_not_xml
                                OpmlHelper.Problem.NOT_OPML -> R.string.snackbar_podcast_opml_not_opml
                                OpmlHelper.Problem.NO_FEEDS -> R.string.snackbar_podcast_opml_empty
                            }
                        )
                    )
                is PodcastNotice.RefreshManyFailed ->
                    snackbarHostState.showSnackbar(
                        getString(R.string.snackbar_podcast_refresh_many_failed, notice.failed)
                    )
                is PodcastNotice.AllRemoved ->
                    snackbarHostState.showSnackbar(getString(R.string.snackbar_podcast_all_removed))
                null -> Unit
            }
            if (podcastNotice != null) podcastsViewModel.consumeNotice()
        }

        // Update check, as before roughly five seconds after start. Bound to the
        // composition, so leaving the app cancels it.
        val updateAvailable = stringResource(R.string.snackbar_update_available)
        val showAction = stringResource(R.string.snackbar_show)
        val releasesApiUrl = stringResource(R.string.snackbar_github_update_check_url)
        val releasesPageUrl = stringResource(R.string.snackbar_url_app_home_page)
        val appName = stringResource(R.string.app_name)
        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(5_000.milliseconds)
            val newer = UpdateCheckHelper.findNewerRelease(releasesApiUrl, BuildConfig.VERSION_NAME)
            if (newer != null) {
                val result = snackbarHostState.showSnackbar(
                    message = "$appName $newer $updateAvailable",
                    actionLabel = showAction,
                    duration = androidx.compose.material3.SnackbarDuration.Long,
                )
                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                    openUrl(releasesPageUrl)
                }
            }
        }

        // Every snackbar the app shows funnels through here -- including from plain helper
        // objects (CollectionHelper, DownloadHelper, ShortcutHelper, ...) that have no View
        // or coroutine scope of their own to show one through.
        LaunchedEffect(Unit) {
            UserMessages.messages.collect { snackbarHostState.showSnackbar(it) }
        }

        // Runs a start intent only once the controller is live.
        LaunchedEffect(playbackState.isConnected, pendingPlaybackIntent) {
            val intent = pendingPlaybackIntent
            if (intent != null && playbackState.isConnected) {
                pendingPlaybackIntent = null
                handleStartPlayer(intent)
            }
        }

        // Only the failure is announced: a running preview is visible on the row itself.
        LaunchedEffect(searchState.previewStartedEvent, searchState.previewUnsupportedEvent) {
            if (searchState.previewUnsupportedEvent != null) {
                showMessage(R.string.snackbar_preview_playback_failed)
            }
            if (searchState.previewUnsupportedEvent != null || searchState.previewStartedEvent != null) {
                searchViewModel.consumeEvents()
            }
        }

        UrlRadioTheme(darkTheme = darkTheme) {
            val windowSizeClass = calculateWindowSizeClass(this)
            val isWide = windowSizeClass.widthSizeClass != WindowWidthSizeClass.Compact &&
                windowSizeClass.heightSizeClass != WindowHeightSizeClass.Compact

            UrlRadioApp(
                state = AppState(
                    stations = collection.stations,
                    folders = collection.folders,
                    currentStation = currentStation,
                    playback = playbackState,
                    expandedStationUuid = expandedUuid,
                    editStationsEnabled = editStations,
                    editStreamUrisEnabled = editStreamUris,
                    showOnboarding = onboarding,
                    hasActiveDownloads = downloads,
                    versionSummary = "${getString(R.string.pref_app_version_summary)} " +
                        "${BuildConfig.VERSION_NAME} (${getString(R.string.app_version_name)})",
                    themeSelection = themeSelection,
                    themeLabel = AppThemeHelper.getCurrentTheme(this),
                    largeBuffer = largeBuffer,
                    recordingFormat = recordingFormat,
                    recordingBitrate = recordingBitrate,
                    stationSearchEnabled = stationSearchEnabled,
                    podcastSearchEnabled = podcastSearchEnabled,
                    radioStartupFolder = radioStartupFolder,
                    podcastStartupFolder = podcastStartupFolder,
                    podcastLibrary = podcastLibrary,
                    podcastLibraryLoaded = podcastLibraryLoaded,
                    podcastProgress = podcastProgress,
                    refreshingPodcasts = refreshingPodcasts,
                    podcastImportProgress = podcastImportProgress,
                    currentPodcast = playingPodcast?.first,
                    currentEpisode = playingPodcast?.second,
                    widgetOpacity = widgetSettings.opacityPercent,
                    widgetTheme = widgetSettings.theme.key,
                    widgetShowPreviousNext = widgetSettings.showPreviousNext,
                    widgetShowFavorite = widgetSettings.showFavorite,
                    widgetShowSubtitle = widgetSettings.showSubtitle,
                ),
                actions = AppActions(
                    onTogglePlayback = { playback.togglePlayPause(it) },
                    onToggleEditor = { stationsViewModel.toggleEditor(it.uuid) },
                    onSaveStation = { station, name, uri ->
                        stationsViewModel.saveStation(station.uuid, name, uri)
                        stationsViewModel.closeEditor()
                    },
                    onCancelEdit = { stationsViewModel.closeEditor() },
                    onChangeImage = { station ->
                        imageTargetStationUuid = station.uuid
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onEnterLogoUrl = { station -> logoUrlStationUuid = station.uuid },
                    onPlaceOnHomeScreen = { station ->
                        ShortcutHelper.placeShortcut(this, station)
                        stationsViewModel.closeEditor()
                    },
                    onDeleteStation = { stationsViewModel.removeStation(it.uuid) },
                    onToggleStarred = { stationsViewModel.toggleStarred(it.uuid) },
                    onCreateFolder = stationsViewModel::createFolder,
                    onRenameFolder = stationsViewModel::renameFolder,
                    onDeleteFolder = stationsViewModel::removeFolder,
                    onAssignFolder = { stationUuid, folderUuid ->
                        stationsViewModel.setStationFolder(stationUuid, folderUuid)
                    },
                    onMove = stationsViewModel::moveStation,
                    onMoveFinished = stationsViewModel::persistOrder,
                    onAddStation = { showFindDialog = true },
                    onCopy = { copyToClipboard(it) },
                    onCopyFullHistory = {
                        copyToClipboard(
                            PreferencesHelper.loadMetadataHistory()
                                .joinToString("\n") { it.trim() }
                        )
                    },
                    onShare = { station -> shareStation(station) },
                    onStartSleepTimer = { playback.startSleepTimer(it) },
                    onCancelSleepTimer = { playback.cancelSleepTimer() },
                    onStartRecording = { playback.startRecording(it) },
                    onStopRecording = { playback.stopRecording() },
                    settings = SettingsCallbacks(
                        onThemeSelected = {
                            themeSelection = it
                            PreferencesHelper.saveThemeSelection(it)
                        },
                        onWidgetOpacityChanged = { percent ->
                            widgetSettings = widgetSettings.copy(opacityPercent = percent)
                            PreferencesHelper.saveWidgetOpacity(percent)
                            RadioWidget.refresh(this)
                        },
                        onWidgetThemeChanged = { key ->
                            widgetSettings = widgetSettings.copy(theme = WidgetTheme.fromKey(key))
                            PreferencesHelper.saveWidgetTheme(key)
                            RadioWidget.refresh(this)
                        },
                        onWidgetPreviousNextChanged = { shown ->
                            widgetSettings = widgetSettings.copy(showPreviousNext = shown)
                            PreferencesHelper.saveWidgetShowPreviousNext(shown)
                            RadioWidget.refresh(this)
                        },
                        onWidgetFavoriteChanged = { shown ->
                            widgetSettings = widgetSettings.copy(showFavorite = shown)
                            PreferencesHelper.saveWidgetShowFavorite(shown)
                            RadioWidget.refresh(this)
                        },
                        onWidgetSubtitleChanged = { shown ->
                            widgetSettings = widgetSettings.copy(showSubtitle = shown)
                            PreferencesHelper.saveWidgetShowSubtitle(shown)
                            RadioWidget.refresh(this)
                        },
                        onUpdateStationImages = {
                            if (stationsViewModel.isConnectedToNetwork()) {
                                DownloadHelper.updateStationImages(this)
                                lifecycleScope.launch {
                                    snackbarHostState.showSnackbar(
                                        getString(R.string.snackbar_updating_station_images)
                                    )
                                }
                            } else {
                                errorDialog = R.string.dialog_error_title_no_network to
                                    R.string.dialog_error_message_no_network
                            }
                        },
                        onRemoveAllStations = {
                            // Cleared first, stopped second. Pausing makes the player service
                            // write its own copy of the collection back (see
                            // CollectionHelper.savePlaybackState), so the empty collection
                            // wants to be on its way to storage before that happens.
                            stationsViewModel.removeAllStations()
                            playback.pause()
                        },
                        onRemoveAllPodcasts = {
                            // The same order as the stations' wipe, and the same stop: only a
                            // podcast is paused, since a station of the radio list is not
                            // being removed here.
                            podcastsViewModel.removeAll()
                            if (playback.isPodcast(playbackState.stationUuid)) {
                                playback.pause()
                            }
                        },
                        onImportPlaylist = { launchPlaylistPicker() },
                        onImportOpml = { launchOpmlPicker() },
                        onOpenStationSearch = { showFindDialog = true },
                        onRefreshAllPodcasts = podcastsViewModel::refreshAll,
                        onExportM3u = {
                            launchCreateDocument(saveM3uLauncher, Keys.MIME_TYPE_M3U, "collection", "m3u")
                        },
                        onExportPls = {
                            launchCreateDocument(savePlsLauncher, Keys.MIME_TYPE_PLS, "collection", "pls")
                        },
                        onBackup = {
                            launchCreateDocument(backupLauncher, Keys.MIME_TYPE_ZIP, "URL_Radio", "zip")
                        },
                        onRestore = {
                            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                                addCategory(Intent.CATEGORY_OPENABLE)
                                type = "*/*"
                                putExtra(Intent.EXTRA_MIME_TYPES, Keys.MIME_TYPES_ZIP)
                            }
                            runCatching { restoreLauncher.launch(intent) }.onFailure {
                                Log.e(tag, "Unable to open file picker for ZIP.\n$it")
                            }
                        },
                        onLargeBufferChanged = {
                            largeBuffer = it
                            PreferencesHelper.saveLargeBufferSize(it)
                        },
                        onRecordingFormatChanged = {
                            recordingFormat = it
                            PreferencesHelper.saveRecordingFormat(it)
                            // keeps the bit rate if the new format offers it, else its default
                            recordingBitrate = it.coerceBitrate(recordingBitrate)
                            PreferencesHelper.saveRecordingBitrate(recordingBitrate)
                        },
                        onStationSearchChanged = {
                            stationSearchEnabled = it
                            PreferencesHelper.saveStationSearchEnabled(it)
                        },
                        onPodcastSearchChanged = {
                            podcastSearchEnabled = it
                            PreferencesHelper.savePodcastListSearchEnabled(it)
                        },
                        onRadioStartupFolderChanged = {
                            radioStartupFolder = it
                            PreferencesHelper.saveRadioStartupFolder(it)
                        },
                        onPodcastStartupFolderChanged = {
                            podcastStartupFolder = it
                            PreferencesHelper.savePodcastStartupFolder(it)
                        },
                        onRecordingBitrateChanged = {
                            recordingBitrate = it
                            PreferencesHelper.saveRecordingBitrate(it)
                        },
                        onEditStationsChanged = {
                            PreferencesHelper.saveEditStationsEnabled(it)
                            // turning editing off also clears the dependent option, as before
                            if (!it) PreferencesHelper.saveEditStreamUrisEnabled(false)
                        },
                        onEditStreamUrisChanged = { PreferencesHelper.saveEditStreamUrisEnabled(it) },
                        onOpenUrl = { openUrl(it) },
                        onCopyVersion = { copyToClipboard(it) },
                    ),
                    podcasts = PodcastActions(
                        onAddFeed = { address -> podcastsViewModel.addFeed(address) },
                        onSearchPodcasts = { term -> podcastsViewModel.searchPodcasts(term) },
                        onRefresh = { uuid -> podcastsViewModel.refresh(uuid) },
                        onRemove = podcastsViewModel::remove,
                        onToggleStarred = podcastsViewModel::toggleStarred,
                        onImportOpml = { launchOpmlPicker() },
                        onCreateFolder = podcastsViewModel::createFolder,
                        onRenameFolder = podcastsViewModel::renameFolder,
                        onDeleteFolder = podcastsViewModel::removeFolder,
                        onAssignFolder = { podcastUuid, folderUuid ->
                            podcastsViewModel.setPodcastFolder(podcastUuid, folderUuid)
                        },
                        onToggleEpisode = { podcast, episode ->
                            val mediaId: String = Keys.PODCAST_MEDIA_ID_PREFIX + episode.id
                            if (playbackState.stationUuid == mediaId && playbackState.isPlaying) {
                                // tapping the episode that is playing pauses it, as a station does
                                playback.pause()
                            } else {
                                playback.playPodcast(
                                    episodeId = episode.id,
                                    audioUrl = episode.audioUrl,
                                    episodeTitle = episode.displayTitle(),
                                    podcastTitle = podcast.title,
                                    imageUrl = episode.displayImage(podcast.imageUrl),
                                    // resume where it was left, or from the top
                                    startPositionMs = PodcastProgressRules.resumePositionMs(
                                        podcastProgress[episode.id]
                                    ),
                                )
                            }
                        },
                        onTogglePlayback = { playback.toggleCurrentPlayback() },
                        onSeekTo = { positionMs -> playback.seekTo(positionMs) },
                        onSkipSeconds = { seconds -> playback.skipBy(seconds * 1_000L) },
                    ),
                ),
                isWideLayout = isWide,
                snackbarHostState = snackbarHostState,
            ) {
                logoUrlStationUuid?.let { uuid ->
                    val station: Station? = collection.stations.firstOrNull { it.uuid == uuid }
                    if (station == null) {
                        logoUrlStationUuid = null
                    } else {
                        LogoUrlDialog(
                            stationName = station.name,
                            currentUrl = station.remoteImageLocation,
                            onSubmit = { url -> stationsViewModel.applyLogoUrl(uuid, url) },
                            onDismiss = { logoUrlStationUuid = null },
                        )
                    }
                }

                if (showFindDialog) {
                    FindStationDialog(
                        state = searchState,
                        onQueryChanged = searchViewModel::onQueryChanged,
                        onQuerySubmitted = searchViewModel::onQuerySubmitted,
                        onToggleSelection = searchViewModel::toggleSelection,
                        onTogglePreview = searchViewModel::togglePreview,
                        onSelectAll = searchViewModel::selectAll,
                        onClearSelection = searchViewModel::clearSelection,
                        onAdd = { stations -> addStationsChecked(stationsViewModel, stations) },
                        // The radio counterpart of the podcast dialog's OPML import: a whole
                        // playlist at once. The find dialog steps aside for the file picker,
                        // and the stations it finds come back in the picker with all of them
                        // ticked, ready to be added in one step.
                        onImportM3u = {
                            showFindDialog = false
                            searchViewModel.reset()
                            launchPlaylistPicker()
                        },
                        onDismiss = {
                            showFindDialog = false
                            searchViewModel.reset()
                        },
                    )
                }

                if (pendingImportStations.isNotEmpty()) {
                    val importedUuids = pendingImportStations.map { it.uuid }.toSet()
                    AddStationDialog(
                        stations = pendingImportStations,
                        selectedUuids = importSelection,
                        // The preview player is shared with the find dialog; only one of the
                        // two is ever on screen.
                        previewUuid = searchState.previewUuid,
                        onToggleSelection = { station ->
                            importSelection = if (station.uuid in importSelection) {
                                importSelection - station.uuid
                            } else {
                                importSelection + station.uuid
                            }
                        },
                        onTogglePreview = searchViewModel::togglePreview,
                        onSelectAll = { importSelection = importedUuids },
                        onClearSelection = { importSelection = emptySet() },
                        onAdd = { stations -> addStationsChecked(stationsViewModel, stations) },
                        onDismiss = {
                            pendingImportStations = emptyList()
                            importSelection = emptySet()
                            searchViewModel.stopPreview()
                        },
                    )
                }

                pendingRestoreUri?.let { uri ->
                    if (collection.stations.isNotEmpty()) {
                        ConfirmDialog(
                            message = stringResource(R.string.dialog_restore_collection_replace_existing),
                            confirmLabel = stringResource(R.string.dialog_yes_no_positive_button_default),
                            onConfirm = {
                                // the dialog closes on its own after this, but the file is handed
                                // over exactly once either way
                                pendingRestoreUri = null
                                restoreBackup(uri, podcastsViewModel)
                            },
                            onDismiss = { pendingRestoreUri = null },
                        )
                    } else {
                        LaunchedEffect(uri) {
                            pendingRestoreUri = null
                            restoreBackup(uri, podcastsViewModel)
                        }
                    }
                }

                errorDialog?.let { (title, message) ->
                    ErrorDialog(
                        title = stringResource(title),
                        message = stringResource(message),
                        onDismiss = { errorDialog = null },
                    )
                }
            }
        }
    }

    /*
     * Unpacks a .zip backup and hands what it carried to the running app.
     *
     * Off the main thread: a backup carries every station image, and unpacking one on the UI
     * thread froze the app for seconds right after the file was picked. Then the podcast list
     * is read again (its subscriptions and folders are in the same file tree) and the player
     * service is told to read the collection again - it is the one that resolves a station when
     * one is tapped, and the station tapped next has to be looked up in the restored collection.
     *
     * `BackupHelper.restore` returns null when the picked file could not be opened at all, and
     * says so in its report when the collection inside it was unusable.
     */
    private fun restoreBackup(uri: Uri, podcastsViewModel: PodcastsViewModel) {
        lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) { BackupHelper.restore(this@MainActivity, uri) }
            podcastsViewModel.reload()
            playback.reloadCollection()
            val message: String = when {
                report == null -> getString(R.string.snackbar_restore_failed)
                report.collectionRejected -> getString(R.string.snackbar_restore_failed)
                report.files == 0 -> getString(R.string.snackbar_restore_failed)
                else -> getString(R.string.snackbar_restored)
            }
            UserMessages.notify(message)
            if (report != null && report.files > 0 && report.failed > 0) {
                Log.w(tag, "Restored ${report.files} files, ${report.failed} entries could not be written.")
            }
        }
    }

    /*
     * Adds every station the user picked. Entries whose content type is not known yet are
     * looked up first - search results from a playlist do not always carry one.
     */
    private fun addStationsChecked(viewModel: StationsViewModel, stations: List<Station>) {
        if (stations.isEmpty()) return
        lifecycleScope.launch {
            // first find out what each one serves (search results do not say), then add them
            // all at once - duplicates and invalid ones are skipped instead of ending the import
            stations.forEach { station ->
                if (station.streamContent.isEmpty() ||
                    station.streamContent == Keys.MIME_TYPE_UNSUPPORTED
                ) {
                    val contentType = withContext(Dispatchers.IO) {
                        com.jamal2367.urlradio.helpers.NetworkHelper.detectContentType(station.getStreamUri())
                    }
                    station.streamContent = contentType.type
                }
            }
            val result = viewModel.addStations(stations)
            if (result.duplicates > 0 || result.invalid > 0) {
                UserMessages.notify(addResultMessage(result))
            }
        }
    }

    // ---- intents ----

    private fun handleIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> handleViewIntent(intent)
            // deferred until the controller is connected - see pendingPlaybackIntent
            Keys.ACTION_START -> pendingPlaybackIntent = Intent(intent)
            Keys.ACTION_SHOW_PLAYER -> Log.i(tag, "Tap on notification registered.")
        }
        intent.action = ""
    }

    private fun handleViewIntent(intent: Intent) {
        val uri: Uri = intent.data ?: return
        lifecycleScope.launch {
            val stations: List<Station> = withContext(Dispatchers.IO) {
                val scheme = uri.scheme ?: ""
                when {
                    scheme.startsWith("http") ->
                        CollectionHelper.createStationsFromUrl(uri.toString())

                    scheme.startsWith("content") ->
                        CollectionHelper.createStationListFromContentUri(this@MainActivity, uri)

                    else -> emptyList()
                }
            }
            if (stations.isNotEmpty()) {
                pendingImportStations = stations
            } else {
                showMessage(R.string.snackbar_station_not_valid)
            }
        }
    }

    /*
     * A picked file is read and subscribed to by the view model, so the import keeps going
     * when the screen is turned (the activity is recreated, the view model is not).
     */
    private fun launchOpmlPicker() {
        // "*/*" again: .opml arrives as text/x-opml from a file manager, as
        // application/octet-stream from a download folder, and as plain XML from a mail app.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, Keys.MIME_TYPES_OPML)
        }
        runCatching { importOpmlLauncher.launch(intent) }.onFailure {
            Log.e(tag, "Unable to open file picker for OPML.\n$it")
            showMessage(R.string.snackbar_install_file_helper)
        }
    }

    /*
     * Opens the file picker for a whole playlist - the settings entry and the find dialog's
     * M3U button both come through here, so a playlist is imported the same way from both.
     */
    private fun launchPlaylistPicker() {
        // "*/*" on purpose: plenty of providers report a playlist as
        // application/octet-stream, and a narrow filter grays those out. EXTRA_MIME_TYPES
        // still puts the playlist types first.
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                Keys.MIME_TYPES_M3U + Keys.MIME_TYPES_PLS,
            )
        }
        runCatching { importPlaylistLauncher.launch(intent) }.onFailure {
            Log.e(tag, "Unable to open file picker for playlists.\n$it")
            showMessage(R.string.snackbar_install_file_helper)
        }
    }

    /*
     * Reads a picked .m3u / .pls file and offers whatever it contains for selection.
     *
     * Every entry has to be asked what it actually serves, so this can take a moment on a
     * long playlist -- hence the snackbar before the work starts.
     */
    private fun importPlaylist(uri: Uri) {
        showMessage(R.string.snackbar_playlist_import_running)
        lifecycleScope.launch {
            val stations: List<Station> = withContext(Dispatchers.IO) {
                runCatching {
                    CollectionHelper.createStationListFromContentUri(this@MainActivity, uri)
                }.getOrElse {
                    Log.e(tag, "Unable to read the picked playlist.\n$it")
                    emptyList()
                }
            }
            if (stations.isNotEmpty()) {
                pendingImportStations = stations
            } else {
                showMessage(R.string.snackbar_playlist_import_empty)
            }
        }
    }


    /*
     * App shortcut and the exported START action. The stream-URI branch reaches
     * PlayerService through the custom PLAY_STREAM command.
     */
    private fun handleStartPlayer(intent: Intent) {
        lifecycleScope.launch {
            val collection = FileHelper.readCollectionSuspended(this@MainActivity)
            when {
                intent.hasExtra(Keys.EXTRA_START_LAST_PLAYED_STATION) -> {
                    val uuid = PreferencesHelper.loadLastPlayedStationUuid()
                    playback.play(CollectionHelper.getStation(collection, uuid))
                }

                intent.hasExtra(Keys.EXTRA_STATION_UUID) -> {
                    val uuid = intent.getStringExtra(Keys.EXTRA_STATION_UUID).orEmpty()
                    playback.play(CollectionHelper.getStation(collection, uuid))
                }

                intent.hasExtra(Keys.EXTRA_STREAM_URI) -> {
                    val streamUri = intent.getStringExtra(Keys.EXTRA_STREAM_URI).orEmpty()
                    playback.playStreamDirectly(streamUri)
                }
            }
        }
    }

    // ---- small helpers ----

    private fun copyExport(result: ActivityResult, source: Uri?, messageRes: Int, label: String) {
        val target = result.data?.data
        if (result.resultCode == RESULT_OK && target != null && source != null) {
            lifecycleScope.launch(Dispatchers.IO) {
                FileHelper.saveCopyOfFileSuspended(this@MainActivity, source, target)
            }
            showMessage(messageRes)
        } else {
            Log.w(tag, "$label export failed.")
        }
    }

    private fun launchCreateDocument(
        launcher: androidx.activity.result.ActivityResultLauncher<Intent>,
        mimeType: String,
        baseName: String,
        extension: String,
    ) {
        val timeStamp = SimpleDateFormat("_yyyy-MM-dd'T'HH_mm", Locale.US).format(Date())
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = mimeType
            putExtra(Intent.EXTRA_TITLE, "$baseName$timeStamp.$extension")
        }
        runCatching { launcher.launch(intent) }.onFailure {
            Log.e(tag, "Unable to open the file picker.\n$it")
            showMessage(R.string.snackbar_install_file_helper)
        }
    }

    private fun copyToClipboard(text: CharSequence) {
        val clip = ClipData.newPlainText("simple text", text)
        (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
        // Since Android 13 the system shows its own copy confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            showMessage(R.string.snackbar_copied_to_clipboard)
        }
    }

    private fun shareStation(station: Station) {
        val share = Intent.createChooser(Intent().apply {
            action = Intent.ACTION_SEND
            putExtra(Intent.EXTRA_TITLE, station.name)
            putExtra(Intent.EXTRA_TEXT, station.getStreamUri())
            type = "text/plain"
        }, null)
        startActivity(share)
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }

    /* "3 stations added, 1 already in your list" - or just the one part that applies */
    private fun addResultMessage(result: CollectionHelper.AddResult): String = listOfNotNull(
        resources.getQuantityString(R.plurals.stations_added, result.added, result.added),
        result.duplicates.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.stations_skipped_duplicates, it, it) },
        result.invalid.takeIf { it > 0 }?.let { resources.getQuantityString(R.plurals.stations_skipped_invalid, it, it) },
    ).joinToString(", ")


    private fun showMessage(messageRes: Int) {
        UserMessages.notify(getString(messageRes))
    }
}
