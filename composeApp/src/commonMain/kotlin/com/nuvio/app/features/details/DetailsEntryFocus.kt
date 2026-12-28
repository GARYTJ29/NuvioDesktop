package com.nuvio.app.features.details

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import com.nuvio.app.core.ui.FocusPresence
import com.nuvio.app.isDesktop

private const val ENTRY_FOCUS_ATTEMPTS = 30

/** What happened to focus while the details page was still loading. */
internal class DetailsLoadingFocus {
    var waited = false
    var backFocused = false
}

/** Where focus starts on a loaded details page: [episode] when it was opened for one, else Play. */
internal class DetailsEntryFocus(val episode: MetaVideo?) {
    val requester = FocusRequester()
}

internal val LocalDetailsEntryFocus = compositionLocalOf<DetailsEntryFocus?> { null }

/** Marks the Play button (no [episode]) or an episode card as a possible starting point. */
@Composable
internal fun Modifier.detailsEntryFocus(episode: MetaVideo? = null): Modifier {
    val entry = LocalDetailsEntryFocus.current ?: return this
    return if (entry.episode == episode) focusRequester(entry.requester) else this
}

/**
 * Focuses the page once it has loaded. Focus is seeded shortly after a page opens, when a slow one
 * only has its loading Back button; that button goes away with the focus on it, which left the
 * controller with nothing selected. Focus the user has placed elsewhere is kept, and a page that
 * was ready at once (or is returned to) is left alone.
 */
@Composable
internal fun rememberDetailsEntryFocus(
    loading: DetailsLoadingFocus,
    episode: MetaVideo?,
): DetailsEntryFocus {
    val entry = remember(episode) { DetailsEntryFocus(episode) }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(entry) {
        if (!isDesktop || !loading.waited) return@LaunchedEffect
        repeat(ENTRY_FOCUS_ATTEMPTS) {
            withFrameNanos { }
            if (FocusPresence.hasAnyFocus && !loading.backFocused) {
                loading.waited = false
                return@LaunchedEffect
            }
            if (runCatching { entry.requester.requestFocus() }.getOrDefault(false)) {
                loading.waited = false
                return@LaunchedEffect
            }
            // The Back button is gone by now; any focus seen from here on is the user's.
            loading.backFocused = false
        }
        loading.waited = false
        focusManager.moveFocus(FocusDirection.Next)
    }
    return entry
}
