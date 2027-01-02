package com.kanarek.ui

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kanarek.R
import com.kanarek.player.PlayerService
import com.kanarek.player.PlayerUiState

/**
 * The app's one local binding to [PlayerService], held by the home shell and shared by the player
 * page and [NowPlayingBar]. One on purpose: the service ends video playback from onUnbind, which
 * runs only when the last local binding goes.
 */
@Composable
internal fun rememberPlayerService(): PlayerService? {
    val context = LocalContext.current
    var bound by remember { mutableStateOf<PlayerService?>(null) }
    DisposableEffect(context) {
        val connection =
            object : ServiceConnection {
                override fun onServiceConnected(
                    name: ComponentName?,
                    binder: IBinder?,
                ) {
                    bound = (binder as? PlayerService.LocalBinder)?.service
                }

                override fun onServiceDisconnected(name: ComponentName?) {
                    bound = null
                }
            }
        context.bindService(
            Intent(context, PlayerService::class.java),
            connection,
            Context.BIND_AUTO_CREATE,
        )
        onDispose { context.unbindService(connection) }
    }
    return bound
}

/** Playback controls for the pages that have none of their own. Nothing until something has played. */
@Composable
internal fun NowPlayingBar(
    service: PlayerService?,
    visible: Boolean,
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (service == null) return
    val state by service.uiState.collectAsStateWithLifecycle()
    AnimatedVisibility(
        visible = visible && state.hasPlayed && state.currentStation != null,
        modifier = modifier,
        enter = expandVertically(),
        exit = shrinkVertically(),
    ) {
        NowPlayingCard(state, onOpenPlayer, service::togglePlayPause)
    }
}

@Composable
internal fun NowPlayingCard(
    state: PlayerUiState,
    onOpenPlayer: () -> Unit,
    onTogglePlayback: () -> Unit,
) {
    // Still set while the bar animates out of a playlist that just became empty.
    val station = state.currentStation ?: return
    val active = state.isPlaying || state.isBuffering
    val openLabel = stringResource(R.string.now_playing_open)
    Surface(
        onClick = onOpenPlayer,
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 8.dp, bottom = 6.dp)
                .semantics { onClick(label = openLabel, action = null) },
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RichStationLogo(station = station, artworkUrl = state.streamArtworkUrl, size = 44.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    station.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    state.nowPlaying?.takeIf(String::isNotBlank)
                        ?: stringResource(if (active) R.string.now_playing_live else R.string.now_playing_paused),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            FilledIconButton(
                onClick = onTogglePlayback,
                modifier = Modifier.size(48.dp),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
            ) {
                Icon(
                    if (active) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(if (active) R.string.action_pause else R.string.action_play),
                )
            }
        }
    }
}
