/*
 * SettingsScreen.kt
 * The settings screen. Replaces SettingsFragment and androidx.preference.
 *
 * Every entry writes to the same SharedPreferences key it used before, so an update keeps
 * the user's existing settings.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.Keys
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.recording.RecordingFormat
import com.jamal2367.urlradio.ui.FOLDER_FILTER_ALL
import com.jamal2367.urlradio.ui.StartupFolder
import com.jamal2367.urlradio.ui.dialogs.ConfirmDialog
import com.jamal2367.urlradio.ui.dialogs.WideDialogModifier
import com.jamal2367.urlradio.ui.dialogs.WideDialogProperties
import com.jamal2367.urlradio.widget.WidgetSettings
import com.jamal2367.urlradio.widget.WidgetTheme
import kotlin.math.roundToInt

data class SettingsCallbacks(
    val onThemeSelected: (String) -> Unit,
    val onUpdateStationImages: () -> Unit,
    val onRemoveAllStations: () -> Unit,
    /** Wipes every podcast subscription, the same way onRemoveAllStations wipes the stations. */
    val onRemoveAllPodcasts: () -> Unit,
    /** Opens the radio's find dialog - the same one the radio screen's "+" opens. */
    val onOpenStationSearch: () -> Unit,
    val onImportPlaylist: () -> Unit,
    /** Opens the file picker for a podcast OPML subscription list. */
    val onImportOpml: () -> Unit,
    /** Reads every subscribed feed again, as the podcast screen's refresh button does. */
    val onRefreshAllPodcasts: () -> Unit,
    val onExportM3u: () -> Unit,
    val onExportPls: () -> Unit,
    val onBackup: () -> Unit,
    val onRestore: () -> Unit,
    val onLargeBufferChanged: (Boolean) -> Unit,
    val onRecordingFormatChanged: (RecordingFormat) -> Unit,
    val onRecordingBitrateChanged: (Int) -> Unit,
    val onStationSearchChanged: (Boolean) -> Unit,
    val onPodcastSearchChanged: (Boolean) -> Unit,
    /** The folder the radio list opens with: everything, the favourites, or one folder. */
    val onRadioStartupFolderChanged: (String) -> Unit,
    /** The same for the podcast list. */
    val onPodcastStartupFolderChanged: (String) -> Unit,
    /** The home screen widget's card opacity, 0..100, as the slider gives it. */
    val onWidgetOpacityChanged: (Int) -> Unit,
    /** The widget's colour theme, by WidgetTheme.key. */
    val onWidgetThemeChanged: (String) -> Unit,
    /** Whether the widget shows the previous / next buttons. */
    val onWidgetPreviousNextChanged: (Boolean) -> Unit,
    /** Whether the widget shows the favourite heart. */
    val onWidgetFavoriteChanged: (Boolean) -> Unit,
    /** Whether the widget shows the current title under the name. */
    val onWidgetSubtitleChanged: (Boolean) -> Unit,
    val onEditStationsChanged: (Boolean) -> Unit,
    val onEditStreamUrisChanged: (Boolean) -> Unit,
    val onOpenUrl: (String) -> Unit,
    val onCopyVersion: (String) -> Unit,
)

@Composable
fun SettingsScreen(
    versionSummary: String,
    themeSelection: String,
    themeLabel: String,
    largeBuffer: Boolean,
    recordingFormat: RecordingFormat,
    recordingBitrate: Int,
    stationSearchEnabled: Boolean,
    podcastSearchEnabled: Boolean,
    /** What the radio list opens with, as stored - resolved against [radioFolders] here. */
    radioStartupFolder: String,
    radioFolders: List<Folder>,
    podcastStartupFolder: String,
    podcastFolders: List<Folder>,
    /** The home screen widget's settings, as the widget itself reads them. */
    widgetOpacity: Int,
    widgetTheme: String,
    widgetShowPreviousNext: Boolean,
    widgetShowFavorite: Boolean,
    widgetShowSubtitle: Boolean,
    editStations: Boolean,
    editStreamUris: Boolean,
    callbacks: SettingsCallbacks,
    /** Opens the podcast add dialog, the same one the podcast screen's "+" opens. */
    onOpenPodcastSearch: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    var showThemeDialog by remember { mutableStateOf(false) }
    var showRadioStartupFolderDialog by remember { mutableStateOf(false) }
    var showPodcastStartupFolderDialog by remember { mutableStateOf(false) }
    var showExportFormatDialog by remember { mutableStateOf(false) }
    var showRemoveAllDialog by remember { mutableStateOf(false) }
    var showRemoveAllPodcastsDialog by remember { mutableStateOf(false) }
    var showRecordingFormatDialog by remember { mutableStateOf(false) }
    var showRecordingBitrateDialog by remember { mutableStateOf(false) }
    var showWidgetThemeDialog by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxSize(),
    ) {
        item {
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.pref_app_version_title),
                    summary = versionSummary,
                    icon = R.drawable.ic_info_24dp,
                    onClick = { callbacks.onCopyVersion(versionSummary) },
                )
                SettingsRow(
                    title = stringResource(R.string.pref_license_title),
                    summary = stringResource(R.string.pref_license_summary),
                    icon = R.drawable.ic_library_24dp,
                    onClick = { callbacks.onOpenUrl(LICENSE_URL) },
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_general_title)) }
        item {
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.pref_theme_selection_title),
                    summary = "${stringResource(R.string.pref_theme_selection_summary)} $themeLabel",
                    icon = R.drawable.ic_brush_24dp,
                    onClick = { showThemeDialog = true },
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_station_search_title),
                    summary = stringResource(
                        if (stationSearchEnabled) R.string.pref_station_search_summary_enabled
                        else R.string.pref_station_search_summary_disabled
                    ),
                    icon = R.drawable.ic_search_24dp,
                    checked = stationSearchEnabled,
                    onCheckedChange = callbacks.onStationSearchChanged,
                )
                // The same switch for the podcast list, right under the station one: both
                // lists put a search field above their entries, and both settings say so the
                // same way.
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_podcast_list_search_title),
                    summary = stringResource(
                        if (podcastSearchEnabled) R.string.pref_podcast_list_search_summary_enabled
                        else R.string.pref_podcast_list_search_summary_disabled
                    ),
                    icon = R.drawable.ic_podcast_24dp,
                    checked = podcastSearchEnabled,
                    onCheckedChange = callbacks.onPodcastSearchChanged,
                )
            }
        }

        // The radio and the podcast entries are laid out as the same pair of sections: what
        // you add or look up first, then the file that carries a whole list in or out, then
        // the one action that reaches every entry at once. The screens themselves are
        // symmetric too, so the settings say the same thing about both.
        item { CategoryHeader(stringResource(R.string.pref_widget_title)) }
        item {
            SettingsGroup {
                // The card's own opacity, on a slider: the one setting worth seeing while it
                // is changed, so the widget behind the settings screen follows the finger.
                WidgetOpacityRow(
                    opacity = widgetOpacity,
                    onOpacityChange = callbacks.onWidgetOpacityChanged,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_widget_theme_title),
                    summary = widgetThemeLabel(widgetTheme),
                    icon = R.drawable.ic_brush_24dp,
                    onClick = { showWidgetThemeDialog = true },
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_widget_previous_next_title),
                    summary = stringResource(
                        if (widgetShowPreviousNext) R.string.pref_widget_previous_next_summary_enabled
                        else R.string.pref_widget_previous_next_summary_disabled
                    ),
                    icon = R.drawable.ic_chevron_left_24dp,
                    checked = widgetShowPreviousNext,
                    onCheckedChange = callbacks.onWidgetPreviousNextChanged,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_widget_favorite_title),
                    summary = stringResource(
                        if (widgetShowFavorite) R.string.pref_widget_favorite_summary_enabled
                        else R.string.pref_widget_favorite_summary_disabled
                    ),
                    icon = R.drawable.ic_favorite_24dp,
                    checked = widgetShowFavorite,
                    onCheckedChange = callbacks.onWidgetFavoriteChanged,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_widget_subtitle_title),
                    summary = stringResource(
                        if (widgetShowSubtitle) R.string.pref_widget_subtitle_summary_enabled
                        else R.string.pref_widget_subtitle_summary_disabled
                    ),
                    icon = R.drawable.ic_music_note_24dp,
                    checked = widgetShowSubtitle,
                    onCheckedChange = callbacks.onWidgetSubtitleChanged,
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_section_radio_title)) }
        item {
            SettingsGroup {
                // The list view this tab opens with - above the entries that add to the list,
                // because it is about how the list is shown rather than about its contents.
                SettingsRow(
                    title = stringResource(R.string.pref_startup_folder_title),
                    summary = startupFolderSummary(
                        stored = radioStartupFolder,
                        folders = radioFolders,
                        allLabel = stringResource(R.string.tab_stations_all),
                    ),
                    icon = R.drawable.ic_folder_24dp,
                    onClick = { showRadioStartupFolderDialog = true },
                )
                SettingsRow(
                    title = stringResource(R.string.pref_find_station_title),
                    summary = stringResource(R.string.pref_find_station_summary),
                    icon = R.drawable.ic_radio_24dp,
                    onClick = callbacks.onOpenStationSearch,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_playlist_import_title),
                    summary = stringResource(R.string.pref_playlist_import_summary),
                    icon = R.drawable.ic_playlist_add_24dp,
                    onClick = callbacks.onImportPlaylist,
                )
                // One entry for both playlist formats. Which of the two is written is asked
                // in a dialog rather than through two near-identical rows.
                SettingsRow(
                    title = stringResource(R.string.pref_playlist_export_title),
                    summary = stringResource(R.string.pref_playlist_export_summary),
                    icon = R.drawable.ic_playlist_export_24dp,
                    onClick = { showExportFormatDialog = true },
                )
                SettingsRow(
                    title = stringResource(R.string.pref_update_station_images_title),
                    summary = stringResource(R.string.pref_update_station_images_summary),
                    icon = R.drawable.ic_image_24dp,
                    onClick = callbacks.onUpdateStationImages,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_remove_all_stations_title),
                    summary = stringResource(R.string.pref_remove_all_stations_summary),
                    icon = R.drawable.ic_remove_circle_24dp,
                    onClick = { showRemoveAllDialog = true },
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_section_podcast_title)) }
        item {
            SettingsGroup {
                // The same entry as the radio section's, in the same place.
                SettingsRow(
                    title = stringResource(R.string.pref_startup_folder_title),
                    summary = startupFolderSummary(
                        stored = podcastStartupFolder,
                        folders = podcastFolders,
                        allLabel = stringResource(R.string.folder_all_podcasts),
                    ),
                    icon = R.drawable.ic_folder_24dp,
                    onClick = { showPodcastStartupFolderDialog = true },
                )
                // The same three ways in the podcast screen has: by name, by a whole OPML
                // list, and the refresh that reaches every subscription.
                SettingsRow(
                    title = stringResource(R.string.pref_find_podcast_title),
                    summary = stringResource(R.string.pref_find_podcast_summary),
                    icon = R.drawable.ic_podcast_24dp,
                    onClick = onOpenPodcastSearch,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_opml_import_title),
                    summary = stringResource(R.string.pref_opml_import_summary),
                    icon = R.drawable.ic_playlist_add_24dp,
                    onClick = callbacks.onImportOpml,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_podcast_refresh_all_title),
                    summary = stringResource(R.string.pref_podcast_refresh_all_summary),
                    icon = R.drawable.ic_refresh_24dp,
                    onClick = callbacks.onRefreshAllPodcasts,
                )
                // Last in the podcast section, as the counterpart of the radio section's
                // wipe: it empties everything the podcast list holds after one confirmation.
                SettingsRow(
                    title = stringResource(R.string.pref_remove_all_podcasts_title),
                    summary = stringResource(R.string.pref_remove_all_podcasts_summary),
                    icon = R.drawable.ic_remove_circle_24dp,
                    onClick = { showRemoveAllPodcastsDialog = true },
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_backup_import_export_title)) }
        item {
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.pref_station_export_title),
                    summary = stringResource(R.string.pref_station_export_summary),
                    icon = R.drawable.ic_download_24dp,
                    onClick = callbacks.onBackup,
                )
                SettingsRow(
                    title = stringResource(R.string.pref_station_restore_title),
                    summary = stringResource(R.string.pref_station_restore_summary),
                    icon = R.drawable.ic_upload_24dp,
                    onClick = callbacks.onRestore,
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_recording_title)) }
        item {
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.pref_recording_format_title),
                    summary = recordingFormatLabel(recordingFormat),
                    icon = R.drawable.ic_music_note_24dp,
                    onClick = { showRecordingFormatDialog = true },
                )
                // An uncompressed format has no bit rate to choose.
                SettingsRow(
                    title = stringResource(R.string.pref_recording_bitrate_title),
                    summary = if (recordingFormat.hasBitrate) stringResource(R.string.pref_recording_bitrate_value, recordingBitrate)
                        else stringResource(R.string.pref_recording_bitrate_not_applicable),
                    icon = R.drawable.ic_network_check_24dp,
                    enabled = recordingFormat.hasBitrate,
                    onClick = { showRecordingBitrateDialog = true },
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_advanced_title)) }
        item {
            SettingsGroup {
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_buffer_size_title),
                    summary = stringResource(
                        if (largeBuffer) R.string.pref_buffer_size_summary_enabled
                        else R.string.pref_buffer_size_summary_disabled
                    ),
                    icon = R.drawable.ic_network_check_24dp,
                    checked = largeBuffer,
                    onCheckedChange = callbacks.onLargeBufferChanged,
                )
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_edit_station_title),
                    summary = stringResource(
                        if (editStations) R.string.pref_edit_station_summary_enabled
                        else R.string.pref_edit_station_summary_disabled
                    ),
                    icon = R.drawable.ic_edit_24dp,
                    checked = editStations,
                    onCheckedChange = callbacks.onEditStationsChanged,
                )
                // Editing stream addresses only makes sense while editing is on at all --
                // the old screen disabled and unchecked this entry in the same way.
                SettingsSwitchRow(
                    title = stringResource(R.string.pref_edit_station_stream_title),
                    summary = stringResource(
                        if (editStreamUris) R.string.pref_edit_station_stream_summary_enabled
                        else R.string.pref_edit_station_stream_summary_disabled
                    ),
                    icon = R.drawable.ic_music_note_24dp,
                    checked = editStreamUris,
                    enabled = editStations,
                    onCheckedChange = callbacks.onEditStreamUrisChanged,
                )
            }
        }

        item { CategoryHeader(stringResource(R.string.pref_links_title)) }
        item {
            SettingsGroup {
                SettingsRow(
                    title = stringResource(R.string.pref_github_title),
                    summary = stringResource(R.string.pref_github_summary),
                    icon = R.drawable.ic_github_24dp,
                    onClick = { callbacks.onOpenUrl(GITHUB_URL) },
                )
                SettingsRow(
                    title = stringResource(R.string.pref_codeberg_title),
                    summary = stringResource(R.string.pref_codeberg_summary),
                    icon = R.drawable.ic_codeberg_24dp,
                    onClick = { callbacks.onOpenUrl(CODEBERG_URL) },
                )
            }
        }
    }

    if (showRecordingFormatDialog) {
        ChoiceDialog(
            title = stringResource(R.string.pref_recording_format_title),
            icon = R.drawable.ic_record_24dp,
            options = RecordingFormat.available.map { format ->
                ThemeOption(
                    value = format.key,
                    label = recordingFormatLabel(format),
                    summary = stringResource(
                        when (format) {
                            RecordingFormat.AAC -> R.string.pref_recording_format_aac_summary
                            RecordingFormat.OPUS -> R.string.pref_recording_format_opus_summary
                            RecordingFormat.WAV -> R.string.pref_recording_format_wav_summary
                        }
                    ),
                    icon = R.drawable.ic_music_note_24dp,
                )
            },
            selected = recordingFormat.key,
            onSelect = { key ->
                showRecordingFormatDialog = false
                callbacks.onRecordingFormatChanged(RecordingFormat.fromKey(key))
            },
            onDismiss = { showRecordingFormatDialog = false },
        )
    }

    if (showRecordingBitrateDialog) {
        ChoiceDialog(
            title = stringResource(R.string.pref_recording_bitrate_title),
            icon = R.drawable.ic_network_check_24dp,
            options = recordingFormat.bitratesKbps.map { kbps ->
                ThemeOption(
                    value = kbps.toString(),
                    label = stringResource(R.string.pref_recording_bitrate_value, kbps),
                    // kbit/s * 3600 s / 8 bit / 1000 kB = MB per hour
                    summary = stringResource(R.string.pref_recording_bitrate_size, kbps * 3600 / 8 / 1000),
                    icon = R.drawable.ic_network_check_24dp,
                )
            },
            selected = recordingBitrate.toString(),
            onSelect = { value ->
                showRecordingBitrateDialog = false
                callbacks.onRecordingBitrateChanged(value.toInt())
            },
            onDismiss = { showRecordingBitrateDialog = false },
        )
    }

    if (showThemeDialog) {
        // The dialog stays open on purpose - see ThemeChooserDialog.
        ThemeChooserDialog(
            current = themeSelection,
            onSelect = callbacks.onThemeSelected,
            onDismiss = { showThemeDialog = false },
        )
    }

    if (showWidgetThemeDialog) {
        ChoiceDialog(
            title = stringResource(R.string.pref_widget_theme_title),
            icon = R.drawable.ic_brush_24dp,
            options = listOf(
                ThemeOption(
                    value = WidgetTheme.DARK.key,
                    label = stringResource(R.string.pref_widget_theme_dark),
                    summary = stringResource(R.string.pref_widget_theme_dark_summary),
                    icon = R.drawable.ic_dark_mode_24dp,
                ),
                ThemeOption(
                    value = WidgetTheme.LIGHT.key,
                    label = stringResource(R.string.pref_widget_theme_light),
                    summary = stringResource(R.string.pref_widget_theme_light_summary),
                    icon = R.drawable.ic_light_mode_24dp,
                ),
                ThemeOption(
                    value = WidgetTheme.BLACK.key,
                    label = stringResource(R.string.pref_widget_theme_black),
                    summary = stringResource(R.string.pref_widget_theme_black_summary),
                    icon = R.drawable.ic_smartphone_24dp,
                ),
                ThemeOption(
                    value = WidgetTheme.STATION.key,
                    label = stringResource(R.string.pref_widget_theme_station),
                    summary = stringResource(R.string.pref_widget_theme_station_summary),
                    icon = R.drawable.ic_radio_24dp,
                ),
            ),
            selected = WidgetTheme.fromKey(widgetTheme).key,
            onSelect = { key ->
                showWidgetThemeDialog = false
                callbacks.onWidgetThemeChanged(key)
            },
            onDismiss = { showWidgetThemeDialog = false },
        )
    }

    if (showRadioStartupFolderDialog) {
        ChoiceDialog(
            title = stringResource(R.string.pref_startup_folder_title),
            icon = R.drawable.ic_folder_24dp,
            options = startupFolderOptions(
                folders = radioFolders,
                allLabel = stringResource(R.string.tab_stations_all),
                allSummary = stringResource(R.string.pref_startup_folder_option_all_stations_summary),
                favoritesSummary = stringResource(R.string.pref_startup_folder_option_favorites_summary),
                allIcon = R.drawable.ic_radio_24dp,
            ),
            // A folder that has since been deleted shows the fallback as selected, which is
            // what the list itself opens with.
            selected = StartupFolder.resolve(radioStartupFolder, radioFolders.map { it.uuid }),
            onSelect = { value ->
                showRadioStartupFolderDialog = false
                callbacks.onRadioStartupFolderChanged(value)
            },
            onDismiss = { showRadioStartupFolderDialog = false },
        )
    }

    if (showPodcastStartupFolderDialog) {
        ChoiceDialog(
            title = stringResource(R.string.pref_startup_folder_title),
            icon = R.drawable.ic_folder_24dp,
            options = startupFolderOptions(
                folders = podcastFolders,
                allLabel = stringResource(R.string.folder_all_podcasts),
                allSummary = stringResource(R.string.pref_startup_folder_option_all_podcasts_summary),
                favoritesSummary = stringResource(R.string.pref_startup_folder_option_favorite_podcasts_summary),
                allIcon = R.drawable.ic_podcast_24dp,
            ),
            selected = StartupFolder.resolve(podcastStartupFolder, podcastFolders.map { it.uuid }),
            onSelect = { value ->
                showPodcastStartupFolderDialog = false
                callbacks.onPodcastStartupFolderChanged(value)
            },
            onDismiss = { showPodcastStartupFolderDialog = false },
        )
    }

    if (showExportFormatDialog) {
        ExportFormatDialog(
            onExportM3u = {
                showExportFormatDialog = false
                callbacks.onExportM3u()
            },
            onExportPls = {
                showExportFormatDialog = false
                callbacks.onExportPls()
            },
            onDismiss = { showExportFormatDialog = false },
        )
    }

    if (showRemoveAllDialog) {
        // Wiping the collection is not undoable and there is no per-station swipe to fall
        // back on here, so it goes through the same confirmation the single delete uses.
        ConfirmDialog(
            title = stringResource(R.string.pref_remove_all_stations_title),
            message = stringResource(R.string.dialog_yes_no_message_remove_all_stations),
            confirmLabel = stringResource(R.string.dialog_yes_no_positive_button_remove_all_stations),
            onConfirm = callbacks.onRemoveAllStations,
            onDismiss = { showRemoveAllDialog = false },
        )
    }

    if (showRemoveAllPodcastsDialog) {
        // The same confirmation the radio's wipe uses: a whole list gone cannot be undone,
        // and there is no per-subscription swipe to fall back on here.
        ConfirmDialog(
            title = stringResource(R.string.pref_remove_all_podcasts_title),
            message = stringResource(R.string.dialog_yes_no_message_remove_all_podcasts),
            confirmLabel = stringResource(R.string.dialog_yes_no_positive_button_remove_all_podcasts),
            onConfirm = callbacks.onRemoveAllPodcasts,
            onDismiss = { showRemoveAllPodcastsDialog = false },
        )
    }
}

/* Asks which playlist format to write, standing in for the two separate export entries. */
@Composable
private fun ExportFormatDialog(
    onExportM3u: () -> Unit,
    onExportPls: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        icon = {
            Icon(
                painter = painterResource(R.drawable.ic_playlist_export_24dp),
                contentDescription = null,
            )
        },
        title = { Text(stringResource(R.string.pref_playlist_export_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ExportFormatRow(
                    title = stringResource(R.string.pref_m3u_export_title),
                    summary = stringResource(R.string.pref_m3u_export_summary),
                    icon = R.drawable.ic_save_m3u_24dp,
                    onClick = onExportM3u,
                )
                ExportFormatRow(
                    title = stringResource(R.string.pref_pls_export_title),
                    summary = stringResource(R.string.pref_pls_export_summary),
                    icon = R.drawable.ic_save_pls_24dp,
                    onClick = onExportPls,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_generic_button_cancel))
            }
        },
    )
}

@Composable
private fun ExportFormatRow(title: String, summary: String, icon: Int, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondaryContainer),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/* Groups related entries into one rounded card, replacing the flat divider-separated list. */
@Composable
private fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
    ) {
        Column(content = content)
    }
}

@Composable
private fun CategoryHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmallEmphasized,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SettingsRow(
    title: String,
    summary: String,
    icon: Int,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    SettingsRowLayout(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        modifier = Modifier.clickable(enabled = enabled, onClick = onClick),
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    summary: String,
    icon: Int,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    SettingsRowLayout(
        title = title,
        summary = summary,
        icon = icon,
        enabled = enabled,
        modifier = Modifier.clickable(enabled = enabled) { onCheckedChange(!checked) },
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
        },
    )
}

@Composable
private fun SettingsRowLayout(
    title: String,
    summary: String,
    icon: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null,
) {
    val contentAlpha = if (enabled) 1f else 0.38f
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = contentAlpha),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = contentAlpha),
                modifier = Modifier
                    .padding(10.dp)
                    .size(24.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = contentAlpha),
            )
        }
        trailing?.invoke()
    }
}

/* "AAC (.m4a)" and so on. */
@Composable
private fun recordingFormatLabel(format: RecordingFormat): String = stringResource(
    when (format) {
        RecordingFormat.AAC -> R.string.pref_recording_format_aac
        RecordingFormat.OPUS -> R.string.pref_recording_format_opus
        RecordingFormat.WAV -> R.string.pref_recording_format_wav
    }
)

/*
 * The widget card's opacity: a row like the others, with the slider under it rather than a
 * dialog - the setting is a percentage, and the widget behind this screen shows the result as
 * soon as the finger leaves the slider.
 */
@Composable
private fun WidgetOpacityRow(opacity: Int, onOpacityChange: (Int) -> Unit) {
    var value by remember(opacity) { mutableFloatStateOf(opacity.toFloat()) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Icon(
                    painter = painterResource(R.drawable.ic_opacity_24dp),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .padding(10.dp)
                        .size(24.dp),
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Text(
                    text = stringResource(R.string.pref_widget_opacity_title),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(
                        if (value.roundToInt() <= 0) R.string.pref_widget_opacity_summary_none
                        else R.string.pref_widget_opacity_summary,
                        value.roundToInt(),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = stringResource(R.string.pref_widget_opacity_value, value.roundToInt()),
                style = MaterialTheme.typography.titleMediumEmphasized,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value,
            onValueChange = { value = it },
            // one write per lift of the finger: every step would redraw every placed widget
            onValueChangeFinished = { onOpacityChange(value.roundToInt()) },
            valueRange = WidgetSettings.MIN_OPACITY_PERCENT.toFloat()..WidgetSettings.MAX_OPACITY_PERCENT.toFloat(),
            steps = OPACITY_STEPS,
            modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 4.dp),
        )
    }
}

/* Twenty intervals between 0 and 100 - the slider moves in fives */
private const val OPACITY_STEPS = 19

/* The name of the widget theme, as the settings row shows it. */
@Composable
private fun widgetThemeLabel(themeKey: String): String = stringResource(
    when (WidgetTheme.fromKey(themeKey)) {
        WidgetTheme.DARK -> R.string.pref_widget_theme_dark
        WidgetTheme.LIGHT -> R.string.pref_widget_theme_light
        WidgetTheme.BLACK -> R.string.pref_widget_theme_black
        WidgetTheme.STATION -> R.string.pref_widget_theme_station
    }
)

/* "The list opens on 즐겨찾기" - a stored folder that has since been deleted says everything,
 * which is the view the list falls back to on its own. */
@Composable
private fun startupFolderSummary(stored: String, folders: List<Folder>, allLabel: String): String {
    val resolved: String = StartupFolder.resolve(stored, folders.map { it.uuid })
    val name: String = when (resolved) {
        StartupFolder.FAVORITES -> stringResource(R.string.tab_stations_favorites)
        FOLDER_FILTER_ALL -> allLabel
        else -> folders.firstOrNull { it.uuid == resolved }?.name ?: allLabel
    }
    return stringResource(R.string.pref_startup_folder_summary, name)
}

/* Everything, the favourites, then one entry per folder - the same three answers for both
 * lists, which is why both dialogs are built here rather than twice below. */
@Composable
private fun startupFolderOptions(
    folders: List<Folder>,
    allLabel: String,
    allSummary: String,
    favoritesSummary: String,
    allIcon: Int,
): List<ThemeOption> {
    val favoritesLabel: String = stringResource(R.string.tab_stations_favorites)
    val folderSummary: String = stringResource(R.string.pref_startup_folder_option_folder_summary)
    val options = mutableListOf(
        ThemeOption(value = FOLDER_FILTER_ALL, label = allLabel, summary = allSummary, icon = allIcon),
        ThemeOption(
            value = StartupFolder.FAVORITES,
            label = favoritesLabel,
            summary = favoritesSummary,
            icon = R.drawable.ic_favorite_24dp,
        ),
    )
    for (folder in folders) {
        options.add(
            ThemeOption(
                value = folder.uuid,
                label = folder.name,
                summary = folderSummary,
                icon = R.drawable.ic_folder_24dp,
            )
        )
    }
    return options
}

/* A list of options to pick one from; picking closes the dialog. */
@Composable
private fun ChoiceDialog(
    title: String,
    icon: Int,
    options: List<ThemeOption>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        icon = { Icon(painter = painterResource(icon), contentDescription = null) },
        title = { Text(title) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                // seven bit rates do not fit on every screen
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                options.forEach { option ->
                    ThemeOptionRow(
                        option = option,
                        selected = option.value == selected,
                        onClick = { onSelect(option.value) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_generic_button_cancel))
            }
        },
    )
}

private data class ThemeOption(
    val value: String,
    val label: String,
    val summary: String,
    val icon: Int,
)

/*
 * Picking a theme applies it straight away and leaves the dialog open, so the three options
 * can be compared against the live app before settling on one. The old dialog closed on the
 * first tap and only offered a "cancel" button that did not undo anything.
 */
@Composable
private fun ThemeChooserDialog(
    current: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = listOf(
        ThemeOption(
            value = Keys.STATE_THEME_FOLLOW_SYSTEM,
            label = stringResource(R.string.pref_theme_selection_mode_device_default),
            summary = stringResource(R.string.pref_theme_selection_mode_device_default_summary),
            icon = R.drawable.ic_smartphone_24dp,
        ),
        ThemeOption(
            value = Keys.STATE_THEME_LIGHT_MODE,
            label = stringResource(R.string.pref_theme_selection_mode_light),
            summary = stringResource(R.string.pref_theme_selection_mode_light_summary),
            icon = R.drawable.ic_light_mode_24dp,
        ),
        ThemeOption(
            value = Keys.STATE_THEME_DARK_MODE,
            label = stringResource(R.string.pref_theme_selection_mode_dark),
            summary = stringResource(R.string.pref_theme_selection_mode_dark_summary),
            icon = R.drawable.ic_dark_mode_24dp,
        ),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        icon = {
            Icon(painter = painterResource(R.drawable.ic_brush_24dp), contentDescription = null)
        },
        title = { Text(stringResource(R.string.pref_theme_selection_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { option ->
                    ThemeOptionRow(
                        option = option,
                        selected = option.value == current,
                        onClick = { onSelect(option.value) },
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_generic_button_done))
            }
        },
    )
}

@Composable
private fun ThemeOptionRow(option: ThemeOption, selected: Boolean, onClick: () -> Unit) {
    val container by animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.secondaryContainer
        else Color.Transparent,
        label = "themeOptionBackground",
    )
    val iconBackground = if (selected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.surfaceContainerHighest
    val iconTint = if (selected) MaterialTheme.colorScheme.onPrimary
    else MaterialTheme.colorScheme.onSurfaceVariant

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(container)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(iconBackground),
        ) {
            Icon(
                painter = painterResource(option.icon),
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = option.label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = option.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        RadioButton(selected = selected, onClick = null)
    }
}

private const val GITHUB_URL = "https://github.com/jamal2362/URL-Radio"
private const val CODEBERG_URL = "https://codeberg.org/y20k/transistor"
private const val LICENSE_URL = "https://github.com/jamal2362/URL-Radio/blob/master/LICENSE.md"
