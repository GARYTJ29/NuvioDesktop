package com.nuvio.app.features.streams

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.DialogButton
import com.nuvio.app.core.ui.DialogButtonStyle
import com.nuvio.app.core.ui.PlatformBackHandler
import com.nuvio.app.core.ui.nuvio
import com.nuvio.app.core.ui.nuvioFocusBorder
import com.nuvio.app.isDesktop
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import nuvio.composeapp.generated.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

private const val COUNTDOWN_TICK_MS = 100L

/**
 * Announces what smart ranking is about to play, over the source list. The link is checked during
 * the countdown: [onDead] is called as soon as it turns out dead, [onPlay] only once it is not.
 */
@Composable
internal fun SmartPickCard(
    pick: SmartPick,
    context: SmartRankingContext,
    onPlay: () -> Unit,
    onDead: (DeadLinkReason) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    probe: StreamLinkProbe = StreamLinkProbe.Default,
) {
    val tokens = MaterialTheme.nuvio
    val barColor = tokens.colors.accent
    val totalMs = context.settings.countdownSeconds * 1_000L
    val details = remember(pick.stream, context) {
        // A pick that skips the rules, such as the release of the last episode, still shows what it is.
        val lenient = context.settings.copy(cachedOnly = false, excludedWords = emptyList(), maxSizeGb = Int.MAX_VALUE)
        SmartStreamRanking.rank(listOf(pick.stream), context.copy(settings = lenient)).firstOrNull()
    }
    var leftMs by remember(pick.stream) { mutableLongStateOf(totalMs) }
    var playNow by remember(pick.stream) { mutableStateOf(false) }
    val barFraction = remember(pick.stream) { Animatable(1f) }
    val latestOnPlay by rememberUpdatedState(onPlay)
    val latestOnDead by rememberUpdatedState(onDead)
    val cancelFocus = remember { FocusRequester() }

    PlatformBackHandler(enabled = true, onBack = onCancel)

    LaunchedEffect(Unit) {
        if (!isDesktop) return@LaunchedEffect
        withFrameNanos { }
        runCatching { cancelFocus.requestFocus() }
    }
    // The bar moves with every frame; the loop below only has to be exact enough for the seconds.
    LaunchedEffect(pick.stream, playNow) {
        if (playNow) {
            barFraction.snapTo(0f)
        } else {
            barFraction.animateTo(0f, tween(totalMs.toInt(), easing = LinearEasing))
        }
    }
    LaunchedEffect(pick.stream) {
        coroutineScope {
            val check = async { probe.deadReason(pick.stream) }
            val startedMs = epochMs()
            while (leftMs > 0 && !playNow) {
                if (check.isCompleted && check.await() != null) break
                delay(COUNTDOWN_TICK_MS)
                leftMs = (totalMs - (epochMs() - startedMs)).coerceIn(0L, totalMs)
            }
            leftMs = if (playNow) 0L else leftMs
            val deadReason = check.await()
            if (deadReason != null) latestOnDead(deadReason) else latestOnPlay()
        }
    }

    Column(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            // Clear of the controller hints along the bottom edge.
            .padding(start = 16.dp, end = if (isDesktop) 32.dp else 16.dp, bottom = if (isDesktop) 72.dp else 16.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(tokens.colors.surfaceDialog)
            .border(1.dp, tokens.colors.borderDefault, RoundedCornerShape(16.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = stringResource(Res.string.smart_pick_title),
                style = MaterialTheme.typography.titleSmall,
                color = tokens.colors.textPrimary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (leftMs > 0) {
                    stringResource(Res.string.smart_pick_playing_in, ceil(leftMs / 1_000.0).toInt())
                } else {
                    stringResource(Res.string.smart_pick_checking)
                },
                style = MaterialTheme.typography.labelLarge,
                color = tokens.colors.accent,
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(tokens.colors.borderDefault)
                .drawBehind {
                    drawRect(barColor, size = Size(size.width * barFraction.value, size.height))
                },
        )
        pick.lastDeadReason?.let { reason ->
            Text(
                text = stringResource(Res.string.smart_pick_trying_next, stringResource(reason.messageRes)),
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
            )
        }
        Text(
            text = listOfNotNull(
                pick.stream.name?.lineSequence()?.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: pick.stream.addonName,
                details?.quality?.takeIf { it.isNotEmpty() },
                details?.sizeGb?.let(::formatSize),
                details?.language,
                when (details?.namesEpisode) {
                    true -> stringResource(Res.string.smart_pick_episode_named)
                    false -> stringResource(Res.string.smart_pick_episode_not_named)
                    null -> null
                },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.colors.textPrimary,
        )
        details?.title?.takeIf { it.isNotBlank() }?.let { title ->
            Text(
                text = title,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.colors.textMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DialogButton(
                text = stringResource(Res.string.action_cancel),
                onClick = onCancel,
                modifier = Modifier.weight(1f).focusRequester(cancelFocus).nuvioFocusBorder(tokens.shapes.button),
            )
            DialogButton(
                text = stringResource(Res.string.smart_pick_play_now),
                onClick = { playNow = true },
                modifier = Modifier.weight(1f).nuvioFocusBorder(tokens.shapes.button),
                style = DialogButtonStyle.Primary,
                loading = playNow,
            )
        }
    }
}

private fun formatSize(sizeGb: Double): String =
    if (sizeGb >= 1) "${(sizeGb * 100).roundToInt() / 100.0} GB" else "${(sizeGb * 1024).roundToInt()} MB"

private val DeadLinkReason.messageRes: StringResource
    get() = when (this) {
        DeadLinkReason.DOWNLOADING -> Res.string.smart_pick_dead_downloading
        DeadLinkReason.FAILED -> Res.string.smart_pick_dead_failed
        DeadLinkReason.ARCHIVE -> Res.string.smart_pick_dead_archive
        DeadLinkReason.TOO_BIG -> Res.string.smart_pick_dead_too_big
        DeadLinkReason.REMOVED -> Res.string.smart_pick_dead_removed
        DeadLinkReason.ACCOUNT -> Res.string.smart_pick_dead_account
    }
