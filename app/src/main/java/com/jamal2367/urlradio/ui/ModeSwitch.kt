/*
 * ModeSwitch.kt
 * The radio / podcasts switch that sits above the station list and the podcast library
 *
 * Both screens are one app, so the switch looks the same in each and carries the same
 * destination: pressing the side that is already showing does nothing.
 *
 * This file is part of URL Radio
 * Licensed under the MIT-License
 * http://opensource.org/licenses/MIT
 */

package com.jamal2367.urlradio.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.jamal2367.urlradio.R

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ModeSwitch(
    podcastsSelected: Boolean,
    onSelectRadio: () -> Unit,
    onSelectPodcasts: () -> Unit,
    modifier: Modifier = Modifier,
    accentColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(3.dp),
        ) {
            ModeSwitchItem(
                icon = R.drawable.ic_radio_24dp,
                label = stringResource(R.string.tab_radio),
                selected = !podcastsSelected,
                accentColor = accentColor,
                onClick = onSelectRadio,
            )
            ModeSwitchItem(
                icon = R.drawable.ic_podcast_24dp,
                label = stringResource(R.string.tab_podcasts),
                selected = podcastsSelected,
                accentColor = accentColor,
                onClick = onSelectPodcasts,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModeSwitchItem(
    icon: Int,
    label: String,
    selected: Boolean,
    accentColor: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
) {
    // Same light-wash-plus-full-color treatment as the filter chips and the play button: the
    // selected side is tinted with the app's accent rather than filled solid.
    val background by animateColorAsState(
        targetValue = if (selected) accentColor.copy(alpha = 0.15f) else androidx.compose.ui.graphics.Color.Transparent,
        label = "modeSwitchBackground",
    )
    val content by animateColorAsState(
        targetValue = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        label = "modeSwitchContent",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(background)
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = content,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLargeEmphasized,
                color = content,
                maxLines = 1,
            )
        }
    }
}
