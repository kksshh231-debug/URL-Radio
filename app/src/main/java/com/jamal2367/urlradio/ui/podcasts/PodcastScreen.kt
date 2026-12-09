/*
 * PodcastScreen.kt
 * The podcast side of the app: the subscriptions, one feed's episodes, and the player's
 * knowledge of what is playing
 *
 * Two levels, both drawn in the same list language as the station list: a card per
 * subscription, then the episodes of the one that was opened. Episodes play through the same
 * player as the radio stations (PlayerService), so the bottom player keeps working - only its
 * content changes, which is why the player is told what a podcast episode is through
 * PodcastNowPlaying.
 *
 * The subscriptions are filed in folders exactly as the stations are: the same chip row, the
 * same "all / one folder" filter, the same "+" chip and long press, and the same single "+"
 * button that opens the add dialog. What the radio does with a station list, this screen does
 * with a subscription list.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.podcast.EpisodeProgress
import com.jamal2367.urlradio.podcast.Podcast
import com.jamal2367.urlradio.podcast.PodcastEpisode
import com.jamal2367.urlradio.podcast.PodcastListSearch
import com.jamal2367.urlradio.podcast.PodcastProgressRules
import com.jamal2367.urlradio.ui.AppHeader
import com.jamal2367.urlradio.ui.AppHeaderSpec
import com.jamal2367.urlradio.ui.FOLDER_FILTER_ALL
import com.jamal2367.urlradio.ui.StartupFolder
import com.jamal2367.urlradio.ui.FolderChip
import com.jamal2367.urlradio.ui.FolderChipRow
import com.jamal2367.urlradio.ui.folderChipLabel
import com.jamal2367.urlradio.ui.FolderNameDialog
import com.jamal2367.urlradio.ui.FolderPickerDialog
import com.jamal2367.urlradio.ui.HeaderCircleButton
import com.jamal2367.urlradio.ui.ListSearchField
import com.jamal2367.urlradio.ui.dialogs.ConfirmDialog
import com.jamal2367.urlradio.ui.dialogs.FolderDeleteDialog
import com.jamal2367.urlradio.ui.dialogs.FolderManagerDialog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.launch

/* ---- the card's swipe, the station list's own ---- */

/**
 * How far a swipe on a subscription card has to actually travel before favouriting/removing
 * locks in -- the station row's own 200dp, so a swipe commits after the same effort on either
 * screen.
 */
private val SwipeCommitDistance = 200.dp

/** The fraction of the finger's travel the card moves by while below [SwipeCommitDistance]. */
private const val SwipeResistance = 0.2f

/** The lighter fraction applied to travel beyond [SwipeCommitDistance]. */
private const val SwipePostCommitResistance = 0.9f

/** What the player shows while a podcast episode plays. */
data class PodcastNowPlaying(
    val episodeId: String,
    val title: String,
    val podcastTitle: String,
    val imageUrl: String,
)

/** The filter value that means "only the starred subscriptions" - the station list's own
 * favourites value, so the same chip picks the same kind of list on either screen. */
const val PODCAST_FILTER_FAVORITES: String = StartupFolder.FAVORITES

/* ---- library ---- */

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PodcastLibraryScreen(
    podcasts: List<Podcast>,
    folders: List<Folder>,
    /**
     * Whether podcasts.json has been read once (PodcastsViewModel.libraryLoaded). Until it has,
     * an empty [podcasts] means "still reading", not "nothing subscribed". Defaults to true so
     * a caller that has nothing to wait for keeps the screen exactly as it was.
     */
    libraryLoaded: Boolean = true,
    folderFilter: String,
    onFolderFilterChange: (String) -> Unit,
    /** The setting that puts a search field above the list, as the station list has one. */
    podcastSearchEnabled: Boolean,
    query: String,
    onQueryChange: (String) -> Unit,
    progress: Map<String, EpisodeProgress>,
    refreshing: Set<String>,
    importProgress: OpmlImportProgress?,
    playingEpisodeId: String,
    isPlaying: Boolean,
    contentPadding: PaddingValues,
    onAddFeed: () -> Unit,
    onOpenPodcast: (Podcast) -> Unit,
    onToggleEpisode: (Podcast, PodcastEpisode) -> Unit,
    onRefresh: (Podcast) -> Unit,
    onToggleStarred: (Podcast) -> Unit,
    onRemove: (Podcast) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFolder: (String, String) -> Unit,
    onDeleteFolder: (String) -> Unit,
    onAssignFolder: (String, String) -> Unit,
    onOpenRadio: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var pendingRemove by remember { mutableStateOf<Podcast?>(null) }
    // Where a subscription is being filed, by uuid; null while no picker is open.
    var filingPodcast by remember { mutableStateOf<Podcast?>(null) }
    var showFolderManager by remember { mutableStateOf(false) }
    var folderToEdit by remember { mutableStateOf<Folder?>(null) }
    var pendingFolderDelete by remember { mutableStateOf<Folder?>(null) }

    val folderCounts: Map<String, Int> = remember(podcasts) {
        podcasts.groupingBy { it.folderId }.eachCount()
    }
    // The starred ones, which the favourites chip shows and which the library keeps at the
    // front (PodcastLibrary.toggleStarred) - the same prefix the station collection keeps.
    val favoritePodcasts: List<Podcast> = remember(podcasts) {
        podcasts.filter { it.starred }
    }
    // Everything, or the one folder the chips are pointing at - or the favourites.
    val folderPodcasts: List<Podcast> = remember(podcasts, folderFilter, favoritePodcasts) {
        when {
            folderFilter == PODCAST_FILTER_FAVORITES -> favoritePodcasts
            folderFilter == FOLDER_FILTER_ALL -> podcasts
            else -> podcasts.filter { it.folderId == folderFilter }
        }
    }
    // The search looks at a show's name and its author, inside the folder that is showing -
    // the same rule the station list follows for its own list. Switched off in the settings,
    // there is no field and a term still typed in it filters nothing.
    val searchTerm: String = if (podcastSearchEnabled) query.trim() else ""
    val visiblePodcasts: List<Podcast> = remember(folderPodcasts, searchTerm) {
        PodcastListSearch.filter(folderPodcasts, searchTerm)
    }
    val selectedFolderName: String = folders.firstOrNull { it.uuid == folderFilter }?.name.orEmpty()

    // The header is the same whatever the list holds, so it is written once: the switch on the
    // left, settings at the far end, and this screen's own controls in the row under it - the
    // one "+" button, the folder chips and the folder manager, in the same order and the same
    // 48dp height the radio row uses.
    //
    // With nothing subscribed and no folder yet, the row is the "+" alone, exactly as the
    // radio's is before the first station: chips to filter and a folder manager would have
    // nothing to act on. Refreshing all feeds is in the settings, not here.
    val header: @Composable (Modifier) -> Unit = { headerModifier ->
        Column(modifier = headerModifier) {
            AppHeader(
                podcastsSelected = true,
                onSelectRadio = onOpenRadio,
                onSelectPodcasts = {},
                onOpenSettings = onOpenSettings,
            ) {
                HeaderCircleButton(
                    icon = R.drawable.ic_add_24dp,
                    contentDescription = stringResource(R.string.podcast_add_title),
                    onClick = onAddFeed,
                )
                if (podcasts.isEmpty() && folders.isEmpty()) {
                    Spacer(modifier = Modifier.weight(1f))
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppHeaderSpec.ControlGap),
                        modifier = Modifier.weight(1f),
                    ) {
                        FolderChipRow(
                            folders = folders,
                            selectedFilter = folderFilter,
                            counts = folderCounts,
                            accentColor = MaterialTheme.colorScheme.primary,
                            allLabel = stringResource(R.string.folder_all_podcasts),
                            onSelectFilter = onFolderFilterChange,
                            onFolderLongPress = { folderToEdit = it },
                            modifier = Modifier.weight(1f),
                            allCount = podcasts.size,
                        ) {
                            // The same chip the station list puts between "all" and the
                            // folders, in the same place and the same colour.
                            FolderChip(
                                label = folderChipLabel(
                                    stringResource(R.string.tab_stations_favorites),
                                    favoritePodcasts.size,
                                ),
                                selected = folderFilter == PODCAST_FILTER_FAVORITES,
                                onClick = { onFolderFilterChange(PODCAST_FILTER_FAVORITES) },
                                accentColor = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HeaderCircleButton(
                            icon = R.drawable.ic_folder_24dp,
                            contentDescription = stringResource(R.string.folders_title),
                            onClick = { showFolderManager = true },
                        )
                    }
                }
            }
            // Only worth showing once there is something to search through, exactly as the
            // station list decides it. The header already leaves AppHeaderSpec.BottomGap
            // below itself; this adds the smaller gap the search field wants over a card.
            if (podcastSearchEnabled && podcasts.isNotEmpty()) {
                ListSearchField(
                    query = query,
                    onQueryChange = onQueryChange,
                    hint = stringResource(R.string.podcasts_search_hint),
                    clearDescription = stringResource(R.string.podcasts_search_clear),
                    modifier = Modifier.padding(top = 4.dp, bottom = 4.dp),
                )
            }
        }
    }

    if (podcastLibraryStage(podcasts.size, libraryLoaded) == PodcastLibraryStage.Loading) {
        // The first read of the library is still running. The header is already there; under
        // it only the spinner, and neither the empty state nor the folder chips, so nothing
        // says "no podcasts subscribed" for a moment before the subscriptions appear.
        Column(modifier = Modifier.fillMaxSize()) {
            header(Modifier.padding(horizontal = 12.dp))

            Box(modifier = Modifier.weight(1f)) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    } else if (podcasts.isEmpty()) {
        // Before the first subscription this screen does not scroll, exactly as the radio's
        // does before the first station: the header at the top, and the empty state in the
        // middle of what is left under it. The "+" in the header is the one way in - it is
        // not repeated as a button in the middle of the screen.
        Column(modifier = Modifier.fillMaxSize()) {
            header(Modifier.padding(horizontal = 12.dp))

            importProgress?.let { running ->
                OpmlImportRow(running, Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            }

            Box(modifier = Modifier.weight(1f)) {
                PodcastEmptyState(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                )
            }
        }
    } else if (folderFilter == PODCAST_FILTER_FAVORITES && favoritePodcasts.isEmpty()) {
        // A static message, not a scrolling list - the same screen the station list shows
        // when its favourites chip is picked and nothing is starred yet.
        Column(modifier = Modifier.fillMaxSize()) {
            header(Modifier.padding(horizontal = 12.dp))

            Box(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.podcasts_favorites_empty),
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
        LazyColumn(
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            item(key = "header") {
                header(Modifier)
            }

            // An OPML file can hold a few hundred feeds; this is where their arrival shows
            // instead of a screen that looks frozen for a couple of minutes.
            importProgress?.let { running ->
                item(key = "opml-import") {
                    OpmlImportRow(running)
                }
            }

            if (visiblePodcasts.isEmpty()) {
                item(key = "empty-folder") {
                    Text(
                        text = if (searchTerm.isNotEmpty()) {
                            stringResource(R.string.podcasts_search_no_results, searchTerm)
                        } else {
                            stringResource(R.string.podcast_empty_folder_message)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 32.dp),
                    )
                }
            } else {
                items(items = visiblePodcasts, key = { it.uuid }) { podcast ->
                    SwipeablePodcastRow(
                        onToggleStarred = { onToggleStarred(podcast) },
                        onDeleteRequest = { pendingRemove = podcast },
                    ) { cardModifier ->
                        PodcastCard(
                            podcast = podcast,
                            // While one folder is showing, its name on every card would only repeat
                            // the chip that is already selected.
                            folderName = if (folderFilter == FOLDER_FILTER_ALL) {
                                folders.firstOrNull { it.uuid == podcast.folderId }?.name.orEmpty()
                            } else {
                                ""
                            },
                            progress = progress,
                            refreshing = podcast.uuid in refreshing,
                            playingEpisodeId = playingEpisodeId,
                            isPlaying = isPlaying,
                            onOpen = { onOpenPodcast(podcast) },
                            onRefresh = { onRefresh(podcast) },
                            onToggleStarred = { onToggleStarred(podcast) },
                            onToggleEpisode = { episode -> onToggleEpisode(podcast, episode) },
                            onMoveToFolder = { filingPodcast = podcast },
                            onRemoveRequest = { pendingRemove = podcast },
                            modifier = cardModifier,
                        )
                    }
                }
            }
        }
    }

    folderToEdit?.let { folder ->
        FolderNameDialog(
            title = stringResource(R.string.folder_rename),
            initialName = folder.name,
            takenNames = folders.filter { it.uuid != folder.uuid }.map { it.name },
            confirmLabel = stringResource(R.string.folder_rename_save),
            onConfirm = { name -> onRenameFolder(folder.uuid, name) },
            onDelete = {
                folderToEdit = null
                pendingFolderDelete = folder
            },
            onDismiss = { folderToEdit = null },
        )
    }

    if (showFolderManager) {
        FolderManagerDialog(
            folders = folders,
            stationCounts = folderCounts,
            onCreate = onCreateFolder,
            onRename = onRenameFolder,
            onDelete = { folderUuid -> pendingFolderDelete = folders.firstOrNull { it.uuid == folderUuid } },
            onDismiss = { showFolderManager = false },
            countLabel = { count -> stringResource(R.string.folder_podcast_count, count) },
            emptyMessage = stringResource(R.string.folders_empty_podcasts),
        )
    }

    pendingFolderDelete?.let { folder ->
        FolderDeleteDialog(
            folderName = folder.name,
            message = stringResource(R.string.folder_delete_podcast_message, folder.name),
            onConfirm = {
                // The chips must not keep pointing at a folder that is gone.
                if (folderFilter == folder.uuid) onFolderFilterChange(FOLDER_FILTER_ALL)
                onDeleteFolder(folder.uuid)
            },
            onDismiss = { pendingFolderDelete = null },
        )
    }

    filingPodcast?.let { podcast ->
        FolderPickerDialog(
            title = stringResource(R.string.podcast_move_to_folder),
            folders = folders,
            selectedFolderId = podcast.folderId,
            onSelect = { folderUuid ->
                onAssignFolder(podcast.uuid, folderUuid)
                filingPodcast = null
            },
            onDismiss = { filingPodcast = null },
        )
    }

    pendingRemove?.let { podcast ->
        ConfirmDialog(
            message = stringResource(R.string.podcast_remove_message, podcast.title),
            confirmLabel = stringResource(R.string.podcast_remove_confirm),
            onConfirm = { onRemove(podcast) },
            onDismiss = { pendingRemove = null },
        )
    }
}

/*
 * The counts the chip row draws: one per folder uuid, straight from the list it was given.
 */

@Composable
private fun OpmlImportRow(progress: OpmlImportProgress, modifier: Modifier = Modifier) {
    val fraction: Float = if (progress.total > 0) {
        progress.done.toFloat() / progress.total.toFloat()
    } else {
        0f
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 14.dp)) {
            Text(
                text = stringResource(
                    R.string.podcast_opml_import_progress,
                    progress.done,
                    progress.total,
                ),
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
            Text(
                text = stringResource(
                    R.string.podcast_opml_import_progress_detail,
                    progress.added,
                    progress.skipped,
                    progress.failed,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(top = 2.dp),
            )
            LinearProgressIndicator(
                progress = { fraction.coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp),
            )
        }
    }
}

/**
 * The subscription card, wrapped in the station list's own swipe: towards the start (right in
 * LTR) favourites the show, towards the end (left in LTR) asks to unsubscribe behind the same
 * confirmation dialog the "⋮" menu opens. The gesture is the station row's, copied whole -
 * same commit distance, same resistance on either side of it, same haptic when it arms, and
 * the card always springing back to where it was, so nothing is ever removed straight from a
 * swipe.
 */
@Composable
private fun SwipeablePodcastRow(
    onToggleStarred: () -> Unit,
    onDeleteRequest: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (Modifier) -> Unit,
) {
    // rawOffset is the finger's actual, unresisted travel -- what decides direction and whether
    // the commit distance has been cleared -- while visualOffset is what the card is drawn at,
    // which lags behind under resistance so the card keeps following the finger instead of
    // ever stopping dead.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val haptics = LocalHapticFeedback.current
    val coroutineScope = rememberCoroutineScope()
    val commitDistancePx = with(density) { SwipeCommitDistance.toPx() }
    val visualOffsetAtCommitPx = commitDistancePx * SwipeResistance

    var rawOffset by remember { mutableFloatStateOf(0f) }
    var lockedIn by remember { mutableStateOf(false) }
    val visualOffset = remember { Animatable(0f) }

    // A function, not a val: pointerInput(Unit) below sets its gesture callbacks up exactly
    // once, so anything a callback closes over has to be re-read live rather than captured as a
    // plain value -- a val computed out here would freeze at rawOffset == 0f (Settled) on the
    // very first composition and every later swipe would still see that same stale value.
    fun directionOf(offset: Float): SwipeToDismissBoxValue = when {
        offset == 0f -> SwipeToDismissBoxValue.Settled
        (offset > 0f) == (layoutDirection == LayoutDirection.Ltr) -> SwipeToDismissBoxValue.StartToEnd
        else -> SwipeToDismissBoxValue.EndToStart
    }

    // Used by PodcastSwipeBackground below, which recomposes on every rawOffset change, so a
    // plain val is live here and fine.
    val direction = directionOf(rawOffset)

    fun settle(committed: Boolean) {
        // Towards the start (right in LTR) favourites; towards the end (left in LTR) asks to
        // remove -- the removal itself still waits for the confirmation dialog.
        if (committed) {
            when (directionOf(rawOffset)) {
                SwipeToDismissBoxValue.StartToEnd -> onToggleStarred()
                SwipeToDismissBoxValue.EndToStart -> onDeleteRequest()
                SwipeToDismissBoxValue.Settled -> Unit
            }
        }
        rawOffset = 0f
        lockedIn = false
        coroutineScope.launch { visualOffset.animateTo(0f) }
    }

    Box(
        modifier = modifier.pointerInput(Unit) {
            detectHorizontalDragGestures(
                onDragStart = {
                    rawOffset = 0f
                    lockedIn = false
                },
                onDragEnd = { settle(committed = lockedIn) },
                onDragCancel = { settle(committed = false) },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    rawOffset += dragAmount
                    val pastCommitDistance = abs(rawOffset) >= commitDistancePx
                    if (pastCommitDistance && !lockedIn) {
                        lockedIn = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    } else if (!pastCommitDistance && lockedIn) {
                        lockedIn = false
                    }
                    // Continuous at the handover on purpose: at exactly commitDistancePx both
                    // branches agree, so crossing it changes how much further dragging moves
                    // the card, not where the card already is.
                    val target = if (lockedIn) {
                        val excess = abs(rawOffset) - commitDistancePx
                        sign(rawOffset) * (visualOffsetAtCommitPx + excess * SwipePostCommitResistance)
                    } else {
                        rawOffset * SwipeResistance
                    }
                    coroutineScope.launch { visualOffset.snapTo(target) }
                },
            )
        },
        propagateMinConstraints = true,
    ) {
        PodcastSwipeBackground(
            direction = direction,
            modifier = Modifier.matchParentSize(),
        )
        content(
            Modifier.offset { IntOffset(visualOffset.value.roundToInt(), 0) }
        )
    }
}

@Composable
private fun PodcastSwipeBackground(
    direction: SwipeToDismissBoxValue,
    modifier: Modifier = Modifier,
) {
    val isDelete = direction == SwipeToDismissBoxValue.EndToStart
    val isStar = direction == SwipeToDismissBoxValue.StartToEnd
    if (!isDelete && !isStar) return

    // The card's own shape stays behind it: the delete side keeps its error color, the
    // favourite side the app's accent - a subscription has no per-show color to pick up, so
    // it always uses the primary one.
    val accent = MaterialTheme.colorScheme.primary
    val background = if (isDelete) MaterialTheme.colorScheme.errorContainer
    else accent.copy(alpha = 0.15f)
    val tint = if (isDelete) MaterialTheme.colorScheme.onErrorContainer else accent

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (isDelete) Arrangement.End else Arrangement.Start,
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(background)
            .padding(horizontal = 24.dp),
    ) {
        // The same badge shape a starred subscription shows beside its name: a light circle in
        // the icon's own color, the icon at full strength on top.
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(tint.copy(alpha = 0.15f)),
        ) {
            Icon(
                painter = painterResource(
                    if (isDelete) R.drawable.ic_remove_circle_24dp else R.drawable.ic_favorite_24dp
                ),
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun PodcastCard(
    podcast: Podcast,
    folderName: String,
    progress: Map<String, EpisodeProgress>,
    refreshing: Boolean,
    playingEpisodeId: String,
    isPlaying: Boolean,
    onOpen: () -> Unit,
    onRefresh: () -> Unit,
    onToggleStarred: () -> Unit,
    onToggleEpisode: (PodcastEpisode) -> Unit,
    onMoveToFolder: () -> Unit,
    onRemoveRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val newest: PodcastEpisode? = podcast.newestEpisode()
    val newestProgress: EpisodeProgress? = newest?.let { progress[it.id] }

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpen,
                onLongClick = { menuOpen = true },
            ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
        ) {
            PodcastCover(imageUrl = podcast.imageUrl, size = 64.dp)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = podcast.title,
                        style = MaterialTheme.typography.titleMediumEmphasized,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // The same mark the station card shows beside its name: a light circle
                    // in the accent color with the fully-opaque icon on top.
                    if (podcast.starred) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_favorite_default_24dp),
                                contentDescription = stringResource(R.string.descr_card_starred_podcast),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                    }
                }
                Text(
                    text = podcastMetaLine(podcast, folderName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (newest != null) {
                    Text(
                        text = newest.displayTitle(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    if (newestProgress != null && !newestProgress.completed && newestProgress.positionMs > 0L) {
                        ThinProgressBar(
                            fraction = PodcastProgressRules.fraction(newestProgress),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                        )
                    }
                }
            }
            Box(contentAlignment = Alignment.Center) {
                if (refreshing) {
                    Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        ContainedLoadingIndicator()
                    }
                } else {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                    ) {
                        IconButton(onClick = {
                            if (newest != null) onToggleEpisode(newest) else onOpen()
                        }) {
                            Icon(
                                painter = painterResource(
                                    if (isPlaying && newest?.id == playingEpisodeId) R.drawable.ic_pause_24dp
                                    else R.drawable.ic_player_play_symbol_42dp
                                ),
                                contentDescription = stringResource(R.string.podcast_play_newest),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(
                        painter = painterResource(R.drawable.ic_more_vert_24dp),
                        contentDescription = stringResource(R.string.podcast_menu),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    if (podcast.starred) R.string.podcast_star_remove
                                    else R.string.podcast_star_add
                                )
                            )
                        },
                        onClick = {
                            menuOpen = false
                            onToggleStarred()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.podcast_refresh)) },
                        enabled = !refreshing,
                        onClick = {
                            menuOpen = false
                            onRefresh()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.podcast_move_to_folder)) },
                        onClick = {
                            menuOpen = false
                            onMoveToFolder()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.podcast_remove)) },
                        onClick = {
                            menuOpen = false
                            onRemoveRequest()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PodcastEmptyState(modifier: Modifier = Modifier) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.fillMaxWidth(),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_podcast_24dp),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = stringResource(R.string.podcast_empty_title),
            style = MaterialTheme.typography.titleMediumEmphasized,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 16.dp),
        )
        Text(
            text = stringResource(R.string.podcast_empty_message),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/* ---- one feed ---- */

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PodcastDetailScreen(
    podcast: Podcast,
    folders: List<Folder>,
    progress: Map<String, EpisodeProgress>,
    refreshing: Boolean,
    playingEpisodeId: String,
    isPlaying: Boolean,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onToggleEpisode: (PodcastEpisode) -> Unit,
    onRefresh: () -> Unit,
    onToggleStarred: () -> Unit,
    onRemove: () -> Unit,
    onAssignFolder: (String) -> Unit,
    onOpenRadio: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var pendingRemove by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showFolderPicker by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "header") {
            Column {
                // The same header the library and the station list draw: the switch on the
                // left and the settings button at the far end, at the same place on all three
                // screens. What belongs to this feed alone - back to the subscriptions, and
                // the refresh / folder / unsubscribe menu - sits in the row under it, so
                // opening a feed never moves the switch or leaves the header under the status
                // bar.
                AppHeader(
                    podcastsSelected = true,
                    onSelectRadio = onOpenRadio,
                    onSelectPodcasts = {},
                    onOpenSettings = onOpenSettings,
                ) {
                    HeaderCircleButton(
                        icon = R.drawable.ic_chevron_left_24dp,
                        contentDescription = stringResource(R.string.podcast_back),
                        onClick = onBack,
                    )
                    Box {
                        if (refreshing) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(AppHeaderSpec.ControlHeight),
                            ) {
                                ContainedLoadingIndicator()
                            }
                        } else {
                            HeaderCircleButton(
                                icon = R.drawable.ic_more_vert_24dp,
                                contentDescription = stringResource(R.string.podcast_menu),
                                onClick = { menuOpen = true },
                            )
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringResource(
                                            if (podcast.starred) R.string.podcast_star_remove
                                            else R.string.podcast_star_add
                                        )
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onToggleStarred()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.podcast_refresh)) },
                                onClick = {
                                    menuOpen = false
                                    onRefresh()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.podcast_move_to_folder)) },
                                onClick = {
                                    menuOpen = false
                                    showFolderPicker = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.podcast_remove)) },
                                onClick = {
                                    menuOpen = false
                                    pendingRemove = true
                                },
                            )
                        }
                    }
                }

                Row(modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)) {
                    PodcastCover(imageUrl = podcast.imageUrl, size = 88.dp)
                    Column(modifier = Modifier.padding(start = 14.dp)) {
                        Text(
                            text = podcast.title,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = podcastMetaLine(
                                podcast,
                                folders.firstOrNull { it.uuid == podcast.folderId }?.name.orEmpty(),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                if (podcast.description.isNotEmpty()) {
                    Text(
                        text = podcast.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 6,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                }
                if (podcast.episodes.isEmpty()) {
                    Text(
                        text = stringResource(R.string.podcast_no_episodes),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp),
                    )
                }
            }
        }

        items(items = podcast.episodes, key = { it.id }) { episode ->
            EpisodeRow(
                episode = episode,
                podcastImage = podcast.imageUrl,
                progress = progress[episode.id],
                isPlaying = isPlaying && episode.id == playingEpisodeId,
                onToggle = { onToggleEpisode(episode) },
            )
        }
    }

    if (showFolderPicker) {
        FolderPickerDialog(
            title = stringResource(R.string.podcast_move_to_folder),
            folders = folders,
            selectedFolderId = podcast.folderId,
            onSelect = { folderUuid ->
                onAssignFolder(folderUuid)
                showFolderPicker = false
            },
            onDismiss = { showFolderPicker = false },
        )
    }

    if (pendingRemove) {
        ConfirmDialog(
            message = stringResource(R.string.podcast_remove_message, podcast.title),
            confirmLabel = stringResource(R.string.podcast_remove_confirm),
            onConfirm = onRemove,
            onDismiss = { pendingRemove = false },
        )
    }
}

@Composable
private fun EpisodeRow(
    episode: PodcastEpisode,
    podcastImage: String,
    progress: EpisodeProgress?,
    isPlaying: Boolean,
    onToggle: () -> Unit,
) {
    val played = progress?.completed == true
    val fraction: Float = PodcastProgressRules.fraction(progress)
    val accent = MaterialTheme.colorScheme.primary
    val playingBackground by animateColorAsState(
        targetValue = if (isPlaying) accent.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "episodeBackground",
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = playingBackground,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = episode.displayTitle(),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        color = if (played) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = episodeMetaLine(episode, progress),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (played) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                IconButton(onClick = onToggle) {
                    Icon(
                        painter = painterResource(
                            if (isPlaying) R.drawable.ic_pause_24dp else R.drawable.ic_player_play_symbol_42dp
                        ),
                        contentDescription = stringResource(
                            if (isPlaying) R.string.podcast_pause else R.string.podcast_play
                        ),
                        tint = accent,
                    )
                }
            }
            if (fraction > 0f) {
                ThinProgressBar(
                    fraction = fraction,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(end = 8.dp, top = 8.dp),
                )
            }
        }
    }
}

/* ---- shared pieces ---- */

@Composable
private fun PodcastCover(imageUrl: String, size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val placeholder = painterResource(R.drawable.ic_default_station_image_72dp)
    val request = remember(imageUrl) {
        ImageRequest.Builder(context)
            .data(imageUrl.ifEmpty { null })
            .build()
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            placeholder = placeholder,
            error = placeholder,
            fallback = placeholder,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/* Three pixels of progress, drawn rather than animated - the list scrolls with many of them. */
@Composable
private fun ThinProgressBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(3.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(3.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

/* "작가 · 에피소드 24개 · 2026.12.02 · 폴더명" */
@Composable
private fun podcastMetaLine(podcast: Podcast, folderName: String): String {
    val parts: MutableList<String> = mutableListOf()
    if (podcast.author.isNotEmpty()) parts.add(podcast.author)
    parts.add(stringResource(R.string.podcast_episode_count, podcast.episodeCount()))
    if (podcast.lastUpdated.time > 0L) {
        parts.add(formatDate(podcast.lastUpdated))
    }
    if (folderName.isNotEmpty()) parts.add(folderName)
    return parts.joinToString(" · ")
}

/* "2026.12.02 · 1시간 12분" plus where the listener is in it */
@Composable
private fun episodeMetaLine(episode: PodcastEpisode, progress: EpisodeProgress?): String {
    val parts: MutableList<String> = mutableListOf()
    if (episode.publishedDate.time > 0L) parts.add(formatDate(episode.publishedDate))
    if (episode.durationSeconds > 0L) parts.add(formatDuration(episode.durationSeconds))
    when {
        progress?.completed == true -> parts.add(stringResource(R.string.podcast_episode_completed))
        progress != null && progress.positionMs > 0L -> parts.add(
            stringResource(
                R.string.podcast_episode_remaining,
                formatDuration(PodcastProgressRules.remainingMs(progress) / 1000L),
            )
        )
    }
    return parts.joinToString(" · ")
}

private fun formatDate(date: Date): String =
    SimpleDateFormat("yyyy.MM.dd", Locale.getDefault()).format(date)

/**
 * A length the way a podcast app says it: 45초, 12분, 1시간 12분. Anything under a minute is
 * only ever an episode nobody would listen to; the player itself shows mm:ss while it runs.
 */
@Composable
fun formatDuration(seconds: Long): String {
    if (seconds <= 0L) return stringResource(R.string.podcast_duration_unknown)
    val hours: Long = seconds / 3600L
    val minutes: Long = (seconds % 3600L) / 60L
    val secs: Long = seconds % 60L
    return when {
        hours > 0L && minutes > 0L -> stringResource(R.string.podcast_duration_hours_minutes, hours, minutes)
        hours > 0L -> stringResource(R.string.podcast_duration_hours, hours)
        minutes > 0L -> stringResource(R.string.podcast_duration_minutes, minutes)
        else -> stringResource(R.string.podcast_duration_seconds, secs)
    }
}
