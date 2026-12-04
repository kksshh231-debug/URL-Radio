/*
 * FolderUi.kt
 * The folder pieces both lists share: the chip row above a list, and the dialogs that
 * create, rename, delete and pick a folder
 *
 * The radio list and the podcast list file their entries in folders the same way, so they
 * draw the same row with the same numbers rather than each keeping its own copy: a change
 * here moves both screens together. The chips are all AppHeaderSpec.ControlHeight tall, which
 * is what keeps the row under the header one clean band on either screen.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Folder
import com.jamal2367.urlradio.ui.dialogs.WideDialogModifier
import com.jamal2367.urlradio.ui.dialogs.WideDialogProperties

/** The filter value that means "everything, in no folder in particular". */
const val FOLDER_FILTER_ALL: String = ""

/**
 * The chips above a list: everything, then one chip per folder, then the chip that creates a
 * folder. It scrolls sideways rather than wrapping - the number of folders is up to the user,
 * and a row that grows downwards would push the list off the screen.
 *
 * [extraChips] is where a screen puts a chip of its own between "all" and the folders (the
 * station list's favourites); a long press on a folder chip asks to rename or delete it.
 */
@Composable
fun FolderChipRow(
    folders: List<Folder>,
    selectedFilter: String,
    counts: Map<String, Int>,
    accentColor: Color,
    allLabel: String,
    onSelectFilter: (String) -> Unit,
    onCreateFolder: () -> Unit,
    onFolderLongPress: (Folder) -> Unit,
    modifier: Modifier = Modifier,
    extraChips: (@Composable RowScope.() -> Unit)? = null,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier.horizontalScroll(rememberScrollState()),
    ) {
        FolderChip(
            label = allLabel,
            selected = selectedFilter == FOLDER_FILTER_ALL,
            onClick = { onSelectFilter(FOLDER_FILTER_ALL) },
            accentColor = accentColor,
        )
        extraChips?.invoke(this)
        folders.forEach { folder ->
            val count: Int = counts[folder.uuid] ?: 0
            FolderChip(
                label = if (count > 0) "${folder.name}  $count" else folder.name,
                selected = selectedFilter == folder.uuid,
                onClick = { onSelectFilter(folder.uuid) },
                onLongClick = { onFolderLongPress(folder) },
                accentColor = accentColor,
            )
        }
        FolderAddChip(onClick = onCreateFolder)
    }
}

/**
 * One chip. The selected one is a light wash of the accent color with its label in the full
 * color - the same treatment the player's playback button uses - rather than a solid fill.
 */
@Composable
fun FolderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
) {
    val background by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        label = "folderChipBackground",
    )
    val content by animateColorAsState(
        targetValue = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "folderChipContent",
    )

    Surface(shape = RoundedCornerShape(24.dp), color = background, modifier = modifier) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                // Same height as the buttons beside it, so the second row is one band.
                .height(AppHeaderSpec.ControlHeight)
                .padding(horizontal = 14.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = content,
                maxLines = 1,
            )
        }
    }
}

/* The chip that makes a folder, an add symbol in the shape of the chips beside it. */
@Composable
private fun FolderAddChip(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onClick)
                .height(AppHeaderSpec.ControlHeight)
                .padding(horizontal = 12.dp),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_add_24dp),
                contentDescription = stringResource(R.string.folder_add),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/**
 * A folder's name - for a new folder, or for renaming one. [onDelete] is what the long press
 * on a folder chip opens the same dialog for: renaming and deleting both act on one folder,
 * so having them in one place keeps the chip row from owing a menu.
 */
@Composable
fun FolderNameDialog(
    title: String,
    initialName: String,
    takenNames: List<String>,
    confirmLabel: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    val taken: Boolean = remember(name, takenNames) {
        val trimmed: String = name.trim()
        trimmed.isNotEmpty() && takenNames.any { it.equals(trimmed, ignoreCase = true) }
    }
    val canConfirm: Boolean = name.isNotBlank() && !taken

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        title = { Text(title) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.folder_name_hint)) },
                    singleLine = true,
                    isError = taken,
                    supportingText = if (taken) {
                        { Text(stringResource(R.string.folder_name_taken)) }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (onDelete != null) {
                    TextButton(
                        onClick = { onDelete() },
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_remove_circle_24dp),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = stringResource(R.string.folder_delete),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (canConfirm) {
                        onConfirm(name)
                        onDismiss()
                    }
                },
                enabled = canConfirm,
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.dialog_generic_button_cancel))
            }
        },
    )
}

/**
 * Asks which folder something belongs to - "no folder" first, so a subscription can be taken
 * back out of one as easily as it was put in.
 */
@Composable
fun FolderPickerDialog(
    title: String,
    folders: List<Folder>,
    selectedFolderId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        title = { Text(title) },
        text = {
            Column {
                FolderPickerRow(
                    name = stringResource(R.string.folder_none),
                    selected = selectedFolderId.isEmpty(),
                    onClick = { onSelect(FOLDER_FILTER_ALL) },
                )
                folders.forEach { folder ->
                    FolderPickerRow(
                        name = folder.name,
                        selected = folder.uuid == selectedFolderId,
                        onClick = { onSelect(folder.uuid) },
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

@Composable
private fun FolderPickerRow(name: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_folder_24dp),
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp),
        )
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
