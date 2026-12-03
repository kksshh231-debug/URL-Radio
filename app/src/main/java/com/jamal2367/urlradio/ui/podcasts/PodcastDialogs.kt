/*
 * PodcastDialogs.kt
 * Adding a feed - the only dialog the podcast side needs of its own
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.ui.AppHeaderSpec
import com.jamal2367.urlradio.ui.dialogs.ErrorHint
import com.jamal2367.urlradio.ui.dialogs.WideDialogModifier
import com.jamal2367.urlradio.ui.dialogs.WideDialogProperties
import kotlinx.coroutines.launch

/**
 * Asks for a feed address and subscribes to it. [onSubmit] answers null once the feed is in
 * the library, otherwise why it is not - the same contract LogoUrlDialog uses, so a failing
 * address is reported next to the field instead of closing the dialog.
 *
 * [onImportOpml] is the other way in: a whole subscription list at once, for someone moving
 * over from another podcast app (or from the address generator's own file). It sits in the
 * same dialog so neither way has to be looked for anywhere else.
 */
@Composable
fun AddFeedDialog(
    onSubmit: suspend (String) -> FeedError?,
    onImportOpml: () -> Unit,
    onDismiss: () -> Unit,
) {
    var address by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<FeedError?>(null) }
    val scope = rememberCoroutineScope()

    val submit: () -> Unit = {
        val entered: String = address.trim()
        if (entered.isNotEmpty() && !checking) {
            checking = true
            error = null
            scope.launch {
                val result: FeedError? = onSubmit(entered)
                checking = false
                if (result == null) onDismiss() else error = result
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!checking) onDismiss() },
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
        icon = { Icon(painter = painterResource(R.drawable.ic_podcast_24dp), contentDescription = null) },
        title = { Text(stringResource(R.string.dialog_podcast_add_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(R.string.dialog_podcast_add_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = address,
                    onValueChange = {
                        address = it
                        error = null
                    },
                    label = { Text(stringResource(R.string.dialog_podcast_add_hint)) },
                    placeholder = { Text("https://…/feed.xml") },
                    singleLine = true,
                    enabled = !checking,
                    isError = error != null,
                    shape = RoundedCornerShape(16.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                )
                if (checking) {
                    LinearWavyProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp)
                    )
                }
                error?.let { problem ->
                    ErrorHint(
                        message = stringResource(
                            when (problem.problem) {
                                FeedProblem.INVALID_ADDRESS -> R.string.dialog_podcast_error_invalid_address
                                FeedProblem.UNREACHABLE -> R.string.dialog_podcast_error_unreachable
                                FeedProblem.NOT_A_FEED -> R.string.dialog_podcast_error_not_a_feed
                                FeedProblem.ALREADY_SUBSCRIBED -> R.string.dialog_podcast_error_already_subscribed
                            }
                        ),
                        detail = problem.detail,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }

                HorizontalDivider(modifier = Modifier.padding(top = 16.dp))
                Text(
                    text = stringResource(R.string.dialog_podcast_opml_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp),
                )
                OutlinedButton(
                    onClick = {
                        if (!checking) {
                            onDismiss()
                            onImportOpml()
                        }
                    },
                    enabled = !checking,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .height(AppHeaderSpec.ControlHeight),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_playlist_add_24dp),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.podcast_opml_import),
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = submit, enabled = address.isNotBlank() && !checking) {
                Text(stringResource(R.string.dialog_podcast_add_button))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !checking) {
                Text(stringResource(R.string.dialog_generic_button_cancel))
            }
        },
    )
}
