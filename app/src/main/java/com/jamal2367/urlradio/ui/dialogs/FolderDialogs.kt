/*
 * FolderDialogs.kt
 * Managing folders: creating, renaming and deleting them
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.core.Folder

/**
 * Lists the folders with how many stations each holds, and lets the user add one, rename one
 * or remove one. Removing a folder never removes a station - they simply go back to being in
 * no folder, which is why the confirmation says so.
 */
@Composable
fun FolderManagerDialog(
    folders: List<Folder>,
    stationCounts: Map<String, Int>,
    onCreate: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
    onDismiss: () -> Unit,
    /* What the entries are called in this screen: stations on the radio, subscriptions on the
       podcasts. The dialog itself is the same one both lists open. */
    countLabel: @Composable (Int) -> String = { count ->
        stringResource(R.string.folder_station_count, count)
    },
    emptyMessage: String = stringResource(R.string.folders_empty),
) {
    var newName by rememberSaveable { mutableStateOf("") }
    // the folder whose name is being edited, and the name typed in its field
    var renamingUuid by rememberSaveable { mutableStateOf("") }
    var renameText by rememberSaveable { mutableStateOf("") }

    // A folder name that already exists is refused by the helper that writes it, so the
    // field says so before the button is ever pressed.
    fun isTaken(name: String, exceptUuid: String = ""): Boolean =
        folders.any { it.uuid != exceptUuid && it.name.equals(name.trim(), ignoreCase = true) }
    val newNameTaken: Boolean = isTaken(newName)

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        title = { Text(stringResource(R.string.folders_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it },
                        label = { Text(stringResource(R.string.folder_name_hint)) },
                        singleLine = true,
                        isError = newNameTaken,
                        supportingText = if (newNameTaken) {
                            { Text(stringResource(R.string.folder_name_taken)) }
                        } else null,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = {
                            if (newName.isNotBlank() && !newNameTaken) {
                                onCreate(newName)
                                newName = ""
                            }
                        },
                        enabled = newName.isNotBlank() && !newNameTaken,
                    ) {
                        Text(stringResource(R.string.folder_create))
                    }
                }

                if (folders.isEmpty()) {
                    Text(
                        text = emptyMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }

                folders.forEach { folder ->
                    val name: String = folder.name
                    val count: Int = stationCounts[folder.uuid] ?: 0
                    if (renamingUuid == folder.uuid) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = renameText,
                                onValueChange = { renameText = it },
                                label = { Text(stringResource(R.string.folder_name_hint)) },
                                singleLine = true,
                                isError = isTaken(renameText, folder.uuid),
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = {
                                    if (renameText.isNotBlank() && !isTaken(renameText, folder.uuid)) {
                                        onRename(folder.uuid, renameText)
                                    }
                                    renamingUuid = ""
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_check_24dp),
                                    contentDescription = stringResource(R.string.folder_rename_save),
                                )
                            }
                            IconButton(onClick = { renamingUuid = "" }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_clear_24dp),
                                    contentDescription = stringResource(R.string.dialog_generic_button_cancel),
                                )
                            }
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder_24dp),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(24.dp)
                                    .padding(end = 8.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = countLabel(count),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(
                                onClick = {
                                    renamingUuid = folder.uuid
                                    renameText = name
                                },
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_edit_24dp),
                                    contentDescription = stringResource(R.string.folder_rename),
                                )
                            }
                            IconButton(onClick = { onDelete(folder.uuid) }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_remove_circle_24dp),
                                    contentDescription = stringResource(R.string.folder_delete),
                                )
                            }
                        }
                    }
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


/* Asks before a folder is removed - what it held stays, which the message spells out. */
@Composable
fun FolderDeleteDialog(
    folderName: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    /* The radio and the podcast folders hold different things, so each says what stays. */
    message: String = stringResource(R.string.folder_delete_message, folderName),
) {
    ConfirmDialog(
        message = message,
        confirmLabel = stringResource(R.string.folder_delete),
        onConfirm = onConfirm,
        onDismiss = onDismiss,
    )
}
