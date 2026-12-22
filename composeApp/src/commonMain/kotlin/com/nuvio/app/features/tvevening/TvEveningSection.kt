package com.nuvio.app.features.tvevening

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.DialogButtons
import com.nuvio.app.core.ui.DialogOption
import com.nuvio.app.core.ui.DialogSurface
import com.nuvio.app.core.ui.NuvioAsyncImage
import com.nuvio.app.core.ui.NuvioCardDepthSurface
import com.nuvio.app.core.ui.NuvioDesktopImageScaling
import com.nuvio.app.core.ui.NuvioShelfSection
import com.nuvio.app.core.ui.PosterZoomAnchorHolder
import com.nuvio.app.core.ui.desktopPosterHoverScale
import com.nuvio.app.core.ui.nuvioCardDepth
import com.nuvio.app.core.ui.nuvioFocusBorder
import com.nuvio.app.core.ui.posterCardClickable
import com.nuvio.app.core.ui.rememberPosterCardStyleUiState
import com.nuvio.app.features.calendar.CalendarNewRelease
import com.nuvio.app.features.home.components.ContinueWatchingLayout
import com.nuvio.app.features.playlist.Playlist
import com.nuvio.app.features.playlist.PlaylistDialog
import com.nuvio.app.features.playlist.PlaylistGlance
import com.nuvio.app.features.playlist.displayName
import com.nuvio.app.features.playlist.rememberWatchedPlaylistKeys
import com.nuvio.app.features.playlist.toPlaylistEntry
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.TvEveningOrder
import com.nuvio.app.features.watchprogress.WatchProgressClock
import com.nuvio.app.isDesktop
import kotlinx.coroutines.launch
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private val EveningTop = Color(0xFF4C1D95)
private val EveningBottom = Color(0xFF0F0A24)
private val ReleaseBadgeText = Color(0xFF6D4AFF)
private val EVENING_HOURS = listOf(1, 2, 3, 4)

private sealed interface TvEveningEntry {
    data object Evening : TvEveningEntry
    data class UserPlaylist(val playlist: Playlist) : TvEveningEntry
    data class Release(val release: CalendarNewRelease) : TvEveningEntry
}

/** The row under Continue Watching: TV Evening and the user's playlists first, then shows with new unwatched episodes. */
@Composable
internal fun TvEveningSection(
    candidates: List<ContinueWatchingItem>,
    playlists: List<Playlist>,
    releases: List<CalendarNewRelease>,
    sectionPadding: Dp,
    layout: ContinueWatchingLayout,
    releaseRank: (ContinueWatchingItem) -> Int?,
    onStartEvening: (TvEveningPlan) -> Unit,
    onPlayPlaylist: (playlistId: Int, startKey: String) -> Unit,
    onReleaseClick: (CalendarNewRelease) -> Unit,
    onReleaseLongClick: (CalendarNewRelease) -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
) {
    val entries = remember(candidates.isEmpty(), playlists, releases) {
        buildList {
            if (candidates.isNotEmpty()) add(TvEveningEntry.Evening)
            playlists.forEach { add(TvEveningEntry.UserPlaylist(it)) }
            releases.forEach { add(TvEveningEntry.Release(it)) }
        }
    }
    var choosingDuration by remember { mutableStateOf(false) }
    var plannedEvening by remember { mutableStateOf<TvEveningPlan?>(null) }
    var startingPlaylistId by remember { mutableStateOf<Int?>(null) }
    var editingPlaylistId by remember { mutableStateOf<Int?>(null) }

    NuvioShelfSection(
        title = stringResource(
            if (candidates.isEmpty() && releases.isEmpty()) Res.string.playlist_section_title else Res.string.tv_evening_section_title,
        ),
        entries = entries,
        modifier = modifier,
        headerHorizontalPadding = sectionPadding,
        rowContentPadding = PaddingValues(horizontal = sectionPadding),
        itemSpacing = layout.itemGap,
        key = { entry ->
            when (entry) {
                TvEveningEntry.Evening -> "tv_evening"
                is TvEveningEntry.UserPlaylist -> "playlist_${entry.playlist.id}"
                is TvEveningEntry.Release -> "release_${entry.release.contentId}"
            }
        },
        animatePlacement = true,
        state = listState,
    ) { entry ->
        when (entry) {
            TvEveningEntry.Evening -> TvEveningCard(
                id = "tv_evening",
                title = stringResource(Res.string.tv_evening_title),
                hint = stringResource(Res.string.tv_evening_card_hint),
                artworkUrl = candidates.firstOrNull()?.let { it.poster ?: it.background ?: it.imageUrl },
                layout = layout,
                onClick = { choosingDuration = true },
            )
            is TvEveningEntry.UserPlaylist -> TvEveningCard(
                id = "playlist_${entry.playlist.id}",
                title = entry.playlist.displayName(),
                hint = stringResource(Res.string.playlist_card_hint, entry.playlist.entries.size),
                artworkUrl = entry.playlist.entries.firstOrNull()?.let { it.poster ?: it.background ?: it.thumbnail },
                layout = layout,
                onClick = {
                    if (entry.playlist.entries.isEmpty()) {
                        editingPlaylistId = entry.playlist.id
                    } else {
                        startingPlaylistId = entry.playlist.id
                    }
                },
                onLongClick = {
                    PosterZoomAnchorHolder.discard()
                    editingPlaylistId = entry.playlist.id
                },
            )
            is TvEveningEntry.Release -> NewReleaseCard(
                release = entry.release,
                layout = layout,
                onClick = { onReleaseClick(entry.release) },
                onLongClick = { onReleaseLongClick(entry.release) },
            )
        }
    }

    if (choosingDuration) {
        TvEveningDialog(
            candidates = candidates,
            releaseRank = releaseRank,
            onPlanned = { plan ->
                choosingDuration = false
                // Show which shows were picked before playback starts by itself.
                if (plan.glanceEntries().isEmpty()) onStartEvening(plan) else plannedEvening = plan
            },
            onDismiss = { choosingDuration = false },
        )
    }

    plannedEvening?.let { plan ->
        PlaylistGlance(
            name = stringResource(Res.string.tv_evening_title),
            summary = stringResource(Res.string.tv_evening_summary, plan.episodes.size, plan.totalMinutes),
            entries = remember(plan) { plan.glanceEntries() },
            watchedKeys = emptySet(),
            onPlay = { startKey ->
                plannedEvening = null
                onStartEvening(plan.startingAt(startKey))
            },
            onDismiss = { plannedEvening = null },
        )
    }

    playlists.firstOrNull { it.id == startingPlaylistId }?.let { playlist ->
        PlaylistGlance(
            name = playlist.displayName(),
            entries = playlist.entries,
            watchedKeys = rememberWatchedPlaylistKeys(playlist.entries),
            onPlay = { startKey ->
                startingPlaylistId = null
                onPlayPlaylist(playlist.id, startKey)
            },
            onDismiss = { startingPlaylistId = null },
        )
    }

    playlists.firstOrNull { it.id == editingPlaylistId }?.let { playlist ->
        PlaylistDialog(
            playlist = playlist,
            onPlay = { startKey ->
                editingPlaylistId = null
                onPlayPlaylist(playlist.id, startKey)
            },
            onDismiss = { editingPlaylistId = null },
        )
    }
}

private fun TvEveningPlan.glanceEntries() = episodes.mapNotNull { it.item.toPlaylistEntry() }

/** The plan from the episode picked in the glance on, so picking a later show skips the ones before it. */
private fun TvEveningPlan.startingAt(startKey: String): TvEveningPlan =
    copy(episodes = episodes.dropWhile { it.item.toPlaylistEntry()?.key != startKey }.ifEmpty { episodes })

@Composable
private fun TvEveningCard(
    id: String,
    title: String,
    hint: String,
    artworkUrl: String?,
    layout: ContinueWatchingLayout,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
) {
    PosterTile(
        id = id,
        title = title,
        imageUrl = artworkUrl,
        layout = layout,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(EveningTop.copy(alpha = 0.72f), EveningBottom.copy(alpha = 0.94f)),
                    ),
                ),
        )
        PlayCircle(Modifier.align(Alignment.Center))
        Text(
            text = hint,
            modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp),
            style = MaterialTheme.typography.labelMedium,
            color = Color.White.copy(alpha = 0.85f),
            textAlign = TextAlign.Center,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NewReleaseCard(
    release: CalendarNewRelease,
    layout: ContinueWatchingLayout,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    PosterTile(
        id = "release_${release.contentId}",
        title = release.name,
        imageUrl = release.poster ?: release.background,
        layout = layout,
        onClick = onClick,
        onLongClick = onLongClick,
    ) {
        PlayCircle(Modifier.align(Alignment.Center))
        NewEpisodeCountBadge(release.episodeCount, Modifier.align(Alignment.TopEnd).padding(12.dp))
    }
}

@Composable
private fun NewEpisodeCountBadge(count: Int, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(modifier) {
        Box(Modifier.matchParentSize().offset(x = 5.dp, y = (-5).dp).background(Color.White.copy(alpha = 0.35f), shape))
        Box(Modifier.matchParentSize().offset(x = 2.5.dp, y = (-2.5).dp).background(Color.White.copy(alpha = 0.55f), shape))
        Text(
            text = "+$count",
            modifier = Modifier.background(Color.White, shape).padding(horizontal = 9.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            color = ReleaseBadgeText,
        )
    }
}

@Composable
private fun PlayCircle(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(52.dp)
            .background(Color.White, CircleShape)
            .padding(2.dp)
            .background(Color(0xFF3F4A5A), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(32.dp))
    }
}

@Composable
private fun PosterTile(
    id: String,
    title: String,
    imageUrl: String?,
    layout: ContinueWatchingLayout,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?,
    overlay: @Composable BoxScope.() -> Unit,
) {
    val cornerRadius = rememberPosterCardStyleUiState().cornerRadiusDp.dp
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = Modifier.desktopPosterHoverScale().width(layout.posterCardWidth),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .let { if (isDesktop) it.aspectRatio(0.675f) else it.height(layout.posterCardHeight) }
                .nuvioFocusBorder(shape)
                .posterCardClickable(
                    onClick = onClick,
                    onLongClick = onLongClick,
                    zoomImageUrl = imageUrl,
                    zoomCornerRadius = cornerRadius,
                    hoverScaleEnabled = false,
                    focusId = id,
                )
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .nuvioCardDepth(shape = shape, surface = NuvioCardDepthSurface.ContinueWatching),
        ) {
            if (imageUrl != null) {
                NuvioAsyncImage(
                    model = imageUrl,
                    contentDescription = title,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    desktopImageScaling = NuvioDesktopImageScaling.Card,
                )
            }
            overlay()
        }
        Text(
            text = title,
            modifier = Modifier.fillMaxWidth().height(layout.posterTitleBlockHeight).padding(horizontal = 4.dp),
            style = MaterialTheme.typography.bodyMedium.copy(
                fontSize = layout.posterTitleSize,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
            ),
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val TvEveningOrder.labelRes: StringResource
    get() = when (this) {
        TvEveningOrder.MIX -> Res.string.tv_evening_order_mix
        TvEveningOrder.RECENTLY_WATCHED -> Res.string.tv_evening_order_recent
        TvEveningOrder.NEW_RELEASES -> Res.string.tv_evening_order_new
        TvEveningOrder.RANDOM -> Res.string.tv_evening_order_random
    }

private val TvEveningOrder.descriptionRes: StringResource
    get() = when (this) {
        TvEveningOrder.MIX -> Res.string.tv_evening_order_mix_desc
        TvEveningOrder.RECENTLY_WATCHED -> Res.string.tv_evening_order_recent_desc
        TvEveningOrder.NEW_RELEASES -> Res.string.tv_evening_order_new_desc
        TvEveningOrder.RANDOM -> Res.string.tv_evening_order_random_desc
    }

/** Asks which shows to pick and for how long; choosing a time starts the evening. */
@Composable
private fun TvEveningDialog(
    candidates: List<ContinueWatchingItem>,
    releaseRank: (ContinueWatchingItem) -> Int?,
    onPlanned: (TvEveningPlan) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val order = ContinueWatchingPreferencesRepository.uiState.collectAsState().value.tvEveningOrder
    var planningHours by remember { mutableStateOf<Int?>(null) }
    DialogSurface(
        onDismissRequest = onDismiss,
        title = stringResource(Res.string.tv_evening_title),
        message = stringResource(
            if (planningHours == null) Res.string.tv_evening_duration_message else Res.string.tv_evening_building,
        ),
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TvEveningOrder.entries.forEach { option ->
                DialogOption(
                    text = stringResource(option.labelRes),
                    description = stringResource(option.descriptionRes),
                    selected = option == order,
                    enabled = planningHours == null,
                    onClick = { ContinueWatchingPreferencesRepository.setTvEveningOrder(option) },
                )
            }
        }
        DialogButtons {
            EVENING_HOURS.forEach { hours ->
                DialogButton(
                    text = stringResource(Res.string.tv_evening_hours, hours),
                    onClick = {
                        if (planningHours == null) {
                            planningHours = hours
                            val ordered = orderTvEvening(
                                candidates = candidates,
                                order = order,
                                nowMs = WatchProgressClock.nowEpochMs(),
                                releaseRank = releaseRank,
                            )
                            scope.launch { onPlanned(TvEveningRepository.plan(ordered, hours * 60)) }
                        }
                    },
                    style = DialogButtonStyle.Primary,
                    enabled = planningHours == null,
                    loading = planningHours == hours,
                )
            }
        }
    }
}
