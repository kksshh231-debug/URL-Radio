/*
 * PodcastDialogs.kt
 * Adding a feed - by name, by address, or from an OPML file
 *
 * The dialog used to be one field for an RSS address, which only helps someone who already
 * has that address. A name is what people actually know, so the search comes first: type
 * 컬투쇼, tap the show, done. The address field and the OPML import stay below it for the
 * cases the catalogue cannot cover (a private feed, a list exported by another app).
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui.podcasts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.jamal2367.urlradio.R
import com.jamal2367.urlradio.podcast.PodcastSearchClient
import com.jamal2367.urlradio.podcast.PodcastSearchResult
import com.jamal2367.urlradio.ui.AppHeaderSpec
import com.jamal2367.urlradio.ui.dialogs.ErrorHint
import com.jamal2367.urlradio.ui.dialogs.WideDialogModifier
import com.jamal2367.urlradio.ui.dialogs.WideDialogProperties
import kotlinx.coroutines.launch

/**
 * Adds a podcast, in whichever of the three ways suits.
 *
 * [onSearch] answers what the Apple catalogue holds for a name; [onSubmit] answers null once
 * a feed address is in the library, otherwise why it is not - the same contract LogoUrlDialog
 * uses, so a failing address is reported next to the field instead of closing the dialog.
 * [subscribedFeedUrls] is what the library already holds, so a show found by search says it is
 * subscribed instead of offering it again.
 *
 * [onImportOpml] is the third way in: a whole subscription list at once, for someone moving
 * over from another podcast app (or from the address generator's own file). All three sit in
 * the same dialog so none of them has to be looked for anywhere else.
 */
@Composable
fun AddFeedDialog(
    subscribedFeedUrls: Set<String>,
    onSubmit: suspend (String) -> FeedError?,
    onSearch: suspend (String) -> PodcastSearchOutcome,
    onImportOpml: () -> Unit,
    onDismiss: () -> Unit,
) {
    var address by rememberSaveable { mutableStateOf("") }
    var checking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<FeedError?>(null) }

    var term by rememberSaveable { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var searchedTerm by remember { mutableStateOf(String()) }
    var searchError by remember { mutableStateOf(String()) }
    var results by remember { mutableStateOf<List<PodcastSearchResult>>(emptyList()) }

    /* The feed being subscribed right now, by [PodcastSearchClient.feedKey]. */
    var subscribingKey by remember { mutableStateOf(String()) }
    var subscribeError by remember { mutableStateOf<Pair<String, FeedError>?>(null) }
    /* Shows subscribed from this dialog: the library list behind the dialog updates, but the
     * rows here should say so without waiting for it. */
    var subscribedHere by remember { mutableStateOf<Set<String>>(emptySet()) }

    val scope = rememberCoroutineScope()
    val subscribed: Set<String> = remember(subscribedFeedUrls, subscribedHere) {
        subscribedFeedUrls + subscribedHere
    }
    // A dialog that closed mid-way would cancel the request it is waiting for.
    val busy: Boolean = checking || subscribingKey.isNotEmpty()

    val submitAddress: () -> Unit = {
        val entered: String = address.trim()
        if (entered.isNotEmpty() && !busy) {
            checking = true
            error = null
            scope.launch {
                val result: FeedError? = onSubmit(entered)
                checking = false
                if (result == null) onDismiss() else error = result
            }
        }
    }

    val runSearch: () -> Unit = {
        val query: String = term.trim()
        if (query.isNotEmpty() && !searching) {
            searching = true
            searchError = String()
            searchedTerm = String()
            results = emptyList()
            subscribeError = null
            scope.launch {
                val outcome: PodcastSearchOutcome = onSearch(query)
                searching = false
                if (outcome.isSuccess) {
                    results = outcome.results
                    searchedTerm = query
                } else {
                    searchError = outcome.error
                }
            }
        }
    }

    val subscribe: (PodcastSearchResult) -> Unit = { found ->
        val key: String = PodcastSearchClient.feedKey(found.feedUrl)
        if (key !in subscribed && subscribingKey.isEmpty() && !checking) {
            subscribingKey = key
            subscribeError = null
            scope.launch {
                val problem: FeedError? = onSubmit(found.feedUrl)
                subscribingKey = String()
                if (problem == null) {
                    subscribedHere = subscribedHere + key
                } else {
                    // The catalogue's address differed from the stored one by a slash or a
                    // redirect; the feed is in the library all the same.
                    if (problem.problem == FeedProblem.ALREADY_SUBSCRIBED) {
                        subscribedHere = subscribedHere + key
                    }
                    subscribeError = found.title to problem
                }
            }
        }
    }

    BasicAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        modifier = WideDialogModifier,
        properties = WideDialogProperties,
    ) {
        Surface(
            shape = AlertDialogDefaults.shape,
            color = AlertDialogDefaults.containerColor,
            tonalElevation = AlertDialogDefaults.TonalElevation,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_podcast_24dp),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        text = stringResource(R.string.dialog_podcast_add_title),
                        style = MaterialTheme.typography.headlineSmall,
                        modifier = Modifier.padding(start = 10.dp),
                    )
                }

                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .weight(weight = 1f, fill = false)
                        .fillMaxWidth(),
                ) {
                    item(key = "search-field") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedTextField(
                                value = term,
                                onValueChange = {
                                    term = it
                                    searchError = String()
                                    subscribeError = null
                                },
                                label = { Text(stringResource(R.string.dialog_podcast_search_hint)) },
                                placeholder = { Text(stringResource(R.string.dialog_podcast_search_placeholder)) },
                                singleLine = true,
                                enabled = !searching && subscribingKey.isEmpty(),
                                shape = RoundedCornerShape(16.dp),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                                modifier = Modifier.weight(1f),
                            )
                            FilledTonalButton(
                                onClick = runSearch,
                                enabled = term.isNotBlank() && !searching && subscribingKey.isEmpty(),
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .height(AppHeaderSpec.ControlHeight),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_search_24dp),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.dialog_podcast_search_button),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }

                    if (searching) {
                        item(key = "search-progress") {
                            LinearWavyProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 4.dp)
                            )
                        }
                    }

                    if (searchError.isNotEmpty()) {
                        item(key = "search-error") {
                            ErrorHint(
                                message = stringResource(R.string.dialog_podcast_search_error),
                                detail = searchError,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }

                    if (searchedTerm.isNotEmpty() && results.isEmpty() && !searching && searchError.isEmpty()) {
                        item(key = "search-empty") {
                            Text(
                                text = stringResource(R.string.dialog_podcast_search_no_results, searchedTerm),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }

                    if (results.isEmpty() && searchedTerm.isEmpty() && !searching && searchError.isEmpty()) {
                        item(key = "search-hint") {
                            Text(
                                text = stringResource(R.string.dialog_podcast_search_message),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    items(items = results, key = { it.feedUrl }) { found ->
                        val key: String = PodcastSearchClient.feedKey(found.feedUrl)
                        PodcastSearchRow(
                            result = found,
                            subscribed = key in subscribed,
                            subscribing = key == subscribingKey,
                            enabled = subscribingKey.isEmpty() && !checking,
                            onSubscribe = { subscribe(found) },
                        )
                    }

                    subscribeError?.let { (title, problem) ->
                        item(key = "subscribe-error") {
                            ErrorHint(
                                message = stringResource(R.string.dialog_podcast_search_subscribe_failed, title),
                                detail = problem.detail,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }

                    item(key = "address") {
                        HorizontalDivider(modifier = Modifier.padding(top = 8.dp))
                        Text(
                            text = stringResource(R.string.dialog_podcast_add_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp),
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
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submitAddress() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                        )
                        if (checking) {
                            LinearWavyProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp)
                            )
                        }
                        error?.let { problem ->
                            FeedErrorHint(problem = problem, modifier = Modifier.padding(top = 12.dp))
                        }
                    }

                    item(key = "opml") {
                        HorizontalDivider(modifier = Modifier.padding(top = 16.dp))
                        Text(
                            text = stringResource(R.string.dialog_podcast_opml_message),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp),
                        )
                        OutlinedButton(
                            onClick = {
                                if (!busy) {
                                    onDismiss()
                                    onImportOpml()
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp, bottom = 4.dp)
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
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                ) {
                    TextButton(onClick = onDismiss, enabled = !busy) {
                        Text(stringResource(R.string.dialog_generic_button_cancel))
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    TextButton(onClick = submitAddress, enabled = address.isNotBlank() && !busy) {
                        Text(stringResource(R.string.dialog_podcast_add_button))
                    }
                }
            }
        }
    }
}

/* Why the typed address was not subscribed - the same five answers, shown by both fields. */
@Composable
private fun FeedErrorHint(problem: FeedError, modifier: Modifier = Modifier) {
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
        modifier = modifier,
    )
}

/**
 * One show the catalogue found: cover, name, who makes it and its genre, and on the right
 * either an add symbol, a spinner while its feed is read, or the word that it is subscribed.
 * Tapping the row is what subscribes - the whole row is the target, not just the symbol.
 */
@Composable
private fun PodcastSearchRow(
    result: PodcastSearchResult,
    subscribed: Boolean,
    subscribing: Boolean,
    enabled: Boolean,
    onSubscribe: () -> Unit,
) {
    val context = LocalContext.current
    val artwork = remember(result.artworkUrl) {
        result.artworkUrl.takeIf { it.isNotEmpty() }
            ?.let { ImageRequest.Builder(context).data(it).build() }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled && !subscribed && !subscribing, onClick = onSubscribe)
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_podcast_24dp),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp),
            )
            if (artwork != null) {
                // drawn over the symbol, so that is what remains while it loads or if it fails
                AsyncImage(
                    model = artwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.matchParentSize(),
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = result.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val details: String = listOf(result.artist, result.genre)
                .filter { it.isNotEmpty() }
                .joinToString("  ·  ")
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        when {
            subscribing -> CircularProgressIndicator(
                strokeWidth = 2.dp,
                modifier = Modifier.size(20.dp),
            )

            subscribed -> Text(
                text = stringResource(R.string.dialog_podcast_search_subscribed),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            else -> Icon(
                painter = painterResource(R.drawable.ic_add_24dp),
                contentDescription = stringResource(
                    R.string.dialog_podcast_search_subscribe,
                    result.title,
                ),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
