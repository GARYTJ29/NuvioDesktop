package com.nuvio.app.features.playlist

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedEpisodeTitle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioDragHandle
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

private const val GLANCE_SECONDS = 3

/** Where playing a playlist starts: the first entry not watched yet, or the top once all are. */
private fun List<PlaylistEntry>.startKey(watchedKeys: Set<String>): String? =
    (firstOrNull { it.key !in watchedKeys } ?: firstOrNull())?.key

@Composable
internal fun rememberWatchedPlaylistKeys(entries: List<PlaylistEntry>): Set<String> {
    val watchedState by WatchedRepository.uiState.collectAsStateWithLifecycle()
    val progressState by WatchProgressRepository.uiState.collectAsStateWithLifecycle()
    return remember(entries, watchedState, progressState) {
        entries.filter(PlaylistRepository::isWatched).mapTo(mutableSetOf()) { it.key }
    }
}

/** A short look at what is coming before the playlist starts by itself. Picking a title starts there. */
@Composable
internal fun PlaylistGlance(
    name: String,
    entries: List<PlaylistEntry>,
    watchedKeys: Set<String>,
    onPlay: (startKey: String) -> Unit,
    onDismiss: () -> Unit,
    summary: String? = null,
) {
    val startKey = entries.startKey(watchedKeys) ?: return
    val play by rememberUpdatedState { onPlay(startKey) }
    var secondsLeft by remember { mutableIntStateOf(GLANCE_SECONDS) }
    LaunchedEffect(Unit) {
        while (secondsLeft > 0) {
            delay(1_000L)
            secondsLeft--
        }
        play()
    }
    val countdown = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        countdown.animateTo(1f, tween(durationMillis = GLANCE_SECONDS * 1_000, easing = LinearEasing))
    }

    DialogSurface(
        onDismissRequest = onDismiss,
        title = name,
        message = listOfNotNull(
            summary,
            stringResource(Res.string.playlist_starting_in, secondsLeft.coerceAtLeast(1)),
        ).joinToString(" · "),
    ) {
        LazyColumn(
            state = rememberLazyListState(entries.indexOfFirst { it.key == startKey }),
            modifier = Modifier.weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(entries, key = { it.key }) { entry ->
                PlaylistRow(
                    entry = entry,
                    isWatched = entry.key in watchedKeys,
                    onClick = { onPlay(entry.key) },
                    trailing = {
                        if (entry.key == startKey) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.nuvio.colors.accent,
                            )
                        }
                    },
                )
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(
                text = stringResource(Res.string.playlist_play_now),
                onClick = { play() },
                style = DialogButtonStyle.Primary,
                progress = { countdown.value },
            )
        }
    }
}

/** Shows a playlist to change, delete or play. */
@Composable
internal fun PlaylistDialog(
    playlist: Playlist,
    onPlay: (startKey: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val entries = playlist.entries
    val watchedKeys = rememberWatchedPlaylistKeys(entries)
    var confirmingDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    val name = playlist.displayName()

    if (renaming) {
        PlaylistNameDialog(
            title = stringResource(Res.string.playlist_rename),
            message = stringResource(Res.string.playlist_rename_message),
            initialName = name,
            defaultName = name,
            confirmText = stringResource(Res.string.action_save),
            onConfirm = { newName ->
                PlaylistRepository.rename(playlist.id, newName)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
        return
    }

    DialogSurface(
        onDismissRequest = onDismiss,
        title = name,
        message = stringResource(if (entries.isEmpty()) Res.string.playlist_empty else Res.string.playlist_message),
    ) {
        PlaylistEntryList(
            entries = entries,
            watchedKeys = watchedKeys,
            onClick = onPlay,
            onRemove = { PlaylistRepository.remove(playlist.id, it) },
            onMove = { from, to -> PlaylistRepository.move(playlist.id, from, to) },
            modifier = Modifier.weight(1f, fill = false),
        )
        DialogButtons {
            DialogButton(
                text = stringResource(if (confirmingDelete) Res.string.playlist_delete_confirm else Res.string.action_delete),
                onClick = { if (confirmingDelete) PlaylistRepository.delete(playlist.id) else confirmingDelete = true },
                style = if (confirmingDelete) DialogButtonStyle.Destructive else DialogButtonStyle.Secondary,
            )
            DialogButton(text = stringResource(Res.string.playlist_rename), onClick = { renaming = true })
            DialogButton(
                text = stringResource(Res.string.action_play),
                onClick = { entries.startKey(watchedKeys)?.let(onPlay) },
                style = DialogButtonStyle.Primary,
                enabled = entries.isNotEmpty(),
            )
        }
    }
}

/**
 * As tall as its rows, also while one is dragged. NuvioReorderableLazyColumn adds room below the list
 * during a drag, which suits full-height screens but stretches a dialog and scrolls its rows away.
 */
@Composable
internal fun PlaylistEntryList(
    entries: List<PlaylistEntry>,
    watchedKeys: Set<String>,
    onClick: (key: String) -> Unit,
    onRemove: (key: String) -> Unit,
    onMove: (fromKey: Any, toKey: Any) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to -> onMove(from.key, to.key) }
    LazyColumn(
        state = listState,
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(entries, key = { it.key }) { entry ->
            ReorderableItem(reorderState, key = entry.key) { isDragging ->
                PlaylistRow(
                    entry = entry,
                    isWatched = entry.key in watchedKeys,
                    isDragging = isDragging,
                    onClick = { onClick(entry.key) },
                    trailing = {
                        IconButton(onClick = { onRemove(entry.key) }) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = stringResource(Res.string.playlist_remove),
                                tint = MaterialTheme.nuvio.colors.textMuted,
                            )
                        }
                        NuvioDragHandle(
                            contentDescription = stringResource(Res.string.settings_homescreen_reorder),
                            tint = MaterialTheme.nuvio.colors.textMuted,
                        )
                    },
                )
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    entry: PlaylistEntry,
    isWatched: Boolean,
    onClick: () -> Unit,
    isDragging: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    val tokens = MaterialTheme.nuvio
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(tokens.shapes.compactCard)
            // Solid while dragged, so the rows it passes over do not show through.
            .background(if (isDragging) tokens.colors.surfaceDialog else Color.Transparent)
            .background(tokens.colors.textPrimary.copy(alpha = tokens.opacity.subtle))
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 40.dp, height = 60.dp)
                .clip(MaterialTheme.shapes.extraSmall)
                .background(tokens.colors.surfaceCard),
        ) {
            (entry.poster ?: entry.thumbnail ?: entry.background)?.let { artwork ->
                NuvioAsyncImage(
                    model = artwork,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = entry.title,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isWatched) tokens.colors.textMuted else tokens.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subtitle = listOfNotNull(
                localizedSeasonEpisodeCode(entry.season, entry.episode),
                localizedEpisodeTitle(entry.episodeTitle, entry.episode),
            ).joinToString(" • ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = tokens.colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (isWatched) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = stringResource(Res.string.episodes_cd_watched),
                tint = tokens.colors.accent,
                modifier = Modifier.size(tokens.icons.md),
            )
        }
        trailing()
    }
}
