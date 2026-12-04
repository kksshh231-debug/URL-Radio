/*
 * AppHeader.kt
 * The header both top-level screens (radio and podcasts) draw at the top of their list
 *
 * The radio and the podcast screen are one app, so their headers are one layout: the same
 * switch row with the settings button at its end, then one row of controls that belongs to
 * the screen. Sharing the composable - rather than copying the numbers - is what keeps the
 * settings button and the switch from jumping when the two screens are switched.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.R

/**
 * The numbers every header is built from. Both screens read these instead of their own
 * values, so a change here moves the radio and the podcast screen together: the switch row,
 * the settings button, the action row and the chips all keep the same height and the same
 * gaps whichever screen is showing.
 */
object AppHeaderSpec {
    /** Distance from the status bar down to the top of the switch. */
    val TopGap = 6.dp

    /** Height of every control in the header, and the width of the round ones. */
    val ControlHeight = 48.dp

    /** Gap between the controls of one row. */
    val ControlGap = 8.dp

    /** Gap between the switch row and the row of controls below it. */
    val RowGap = 10.dp

    /** Gap between the header and whatever comes after it (search field, first card). */
    val BottomGap = 8.dp
}

/**
 * The header: the radio / podcasts switch with the settings button at the far end, then the
 * one row of controls the current screen puts under it ([actions]).
 *
 * The status bar inset is taken here, once, so both screens start at the same place under the
 * clock and neither caller adds an inset of its own.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AppHeader(
    podcastsSelected: Boolean,
    onSelectRadio: () -> Unit,
    onSelectPodcasts: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    actions: @Composable RowScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(top = AppHeaderSpec.TopGap, bottom = AppHeaderSpec.BottomGap),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            ModeSwitch(
                podcastsSelected = podcastsSelected,
                onSelectRadio = onSelectRadio,
                onSelectPodcasts = onSelectPodcasts,
                accentColor = accentColor,
            )
            Spacer(modifier = Modifier.weight(1f))
            // Settings belongs to the app, not to either screen, so it sits on the switch row
            // at the same end on both - the row it used to share with the station filters put
            // it one line lower on the radio side than on the podcast side.
            HeaderCircleButton(
                icon = R.drawable.ic_settings_24dp,
                contentDescription = stringResource(R.string.fragment_settings_title),
                onClick = onOpenSettings,
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppHeaderSpec.ControlGap),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = AppHeaderSpec.RowGap),
            content = actions,
        )
    }
}

/** A round, [AppHeaderSpec.ControlHeight] button: the settings button and the radio's add button. */
@Composable
fun HeaderCircleButton(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shadowElevation = 4.dp,
        modifier = modifier.size(AppHeaderSpec.ControlHeight),
    ) {
        IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxSize()) {
            Icon(
                painter = painterResource(icon),
                contentDescription = contentDescription,
                tint = if (enabled) LocalContentColor.current
                else LocalContentColor.current.copy(alpha = 0.38f),
            )
        }
    }
}
