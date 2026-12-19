package com.nuvio.app.features.playlist

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.runtime.Composable
import com.nuvio.app.core.ui.NuvioBottomSheetActionRow
import com.nuvio.app.core.ui.PosterZoomOverlayAction
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.stringResource

/** The right-click menu action that opens [PlaylistPicker] for [target]. */
@Composable
internal fun playlistAction(target: PlaylistTarget, onAdd: (PlaylistTarget) -> Unit): PosterZoomOverlayAction =
    PosterZoomOverlayAction(
        icon = Icons.AutoMirrored.Filled.PlaylistAdd,
        label = stringResource(
            when (target) {
                is PlaylistTarget.Title -> Res.string.playlist_add
                is PlaylistTarget.NextEpisode -> Res.string.playlist_add_next_episode
            },
        ),
        onSelected = { onAdd(target) },
    )

@Composable
internal fun PlaylistActionRow(onClick: () -> Unit) {
    NuvioBottomSheetActionRow(
        icon = Icons.AutoMirrored.Filled.PlaylistAdd,
        title = stringResource(Res.string.playlist_add),
        onClick = onClick,
    )
}
