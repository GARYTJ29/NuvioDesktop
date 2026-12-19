package com.nuvio.app.features.playlist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.i18n.localizedSeasonEpisodeCode
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioInputField
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.isDesktop
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun Playlist.displayName(): String = name.ifBlank { stringResource(Res.string.playlist_title) }

/** Asks which playlist [target] goes in. With no playlist yet, it goes straight to naming the first one. */
@Composable
internal fun PlaylistPicker(target: PlaylistTarget?, onDismiss: () -> Unit) {
    // Outlives the dialog, so a show still loads its episode after the choice closes it.
    val scope = rememberCoroutineScope()
    if (target == null) return
    val playlists by remember {
        PlaylistRepository.ensureLoaded()
        PlaylistRepository.playlists
    }.collectAsStateWithLifecycle()
    var naming by remember(target) { mutableStateOf(PlaylistRepository.playlists.value.isEmpty()) }

    fun choose(playlistId: Int?, name: String) {
        onDismiss()
        scope.launch { showPlaylistResult(PlaylistRepository.addOrRemove(target, playlistId, newName = name), name) }
    }

    if (naming) {
        val names = playlists.map { it.displayName() }
        PlaylistNameDialog(
            title = stringResource(Res.string.playlist_new),
            message = stringResource(Res.string.playlist_new_message),
            initialName = "",
            defaultName = defaultPlaylistName(stringResource(Res.string.playlist_title), names),
            confirmText = stringResource(Res.string.playlist_create),
            onConfirm = { name -> choose(null, name) },
            onDismiss = onDismiss,
        )
        return
    }

    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(
            when (target) {
                is PlaylistTarget.Title -> Res.string.playlist_add
                is PlaylistTarget.NextEpisode -> Res.string.playlist_add_next_episode
            },
        ),
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            playlists.forEach { playlist ->
                val name = playlist.displayName()
                val contained = target is PlaylistTarget.Title && playlist.entries.any { it.key == target.entry.key }
                DialogOption(
                    text = name,
                    description = if (contained) {
                        stringResource(Res.string.playlist_already_added)
                    } else {
                        stringResource(Res.string.playlist_card_hint, playlist.entries.size)
                    },
                    selected = contained,
                    role = Role.Checkbox,
                    onClick = { choose(playlist.id, name) },
                )
            }
        }
        DialogButtons {
            DialogButton(text = stringResource(Res.string.playlist_new), onClick = { naming = true })
        }
    }
}

/** Takes a name; leaving it empty uses [defaultName]. */
@Composable
internal fun PlaylistNameDialog(
    title: String,
    message: String,
    initialName: String,
    defaultName: String,
    confirmText: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    val focusRequester = remember { FocusRequester() }
    val confirm = { onConfirm(name.trim().ifBlank { defaultName }) }

    DialogSurface(onDismissRequest = onDismiss, title = title, message = message) {
        if (isDesktop) LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
        NuvioInputField(
            value = name,
            onValueChange = { name = it },
            placeholder = defaultName,
            modifier = Modifier.focusRequester(focusRequester).onPreviewKeyEvent { event ->
                val isEnter = event.key == Key.Enter || event.key == Key.NumPadEnter
                if (isEnter && event.type == KeyEventType.KeyDown) confirm()
                isEnter
            },
        )
        DialogButtons {
            DialogButton(text = stringResource(Res.string.action_cancel), onClick = onDismiss)
            DialogButton(text = confirmText, onClick = confirm, style = DialogButtonStyle.Primary)
        }
    }
}

private suspend fun showPlaylistResult(result: PlaylistAddResult, playlistName: String) {
    fun PlaylistEntry.label() =
        listOfNotNull(title, localizedSeasonEpisodeCode(season, episode)).joinToString(" ")
    NuvioToastController.show(
        when (result) {
            is PlaylistAddResult.Added -> getString(Res.string.playlist_added, result.entry.label(), playlistName)
            is PlaylistAddResult.Removed -> getString(Res.string.playlist_removed, result.entry.label(), playlistName)
            PlaylistAddResult.NothingLeft -> getString(Res.string.playlist_nothing_left)
            PlaylistAddResult.Failed -> getString(Res.string.playlist_add_failed)
        },
    )
}
