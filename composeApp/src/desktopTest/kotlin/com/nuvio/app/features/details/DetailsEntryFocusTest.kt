package com.nuvio.app.features.details

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.ui.nuvioTrackFocusPresence
import org.junit.Rule
import kotlin.test.Test

class DetailsEntryFocusTest {
    @get:Rule
    val compose = createComposeRule()

    private val back = FocusRequester()
    private var loaded by mutableStateOf(false)

    private fun showPage(playEnabled: Boolean = true) = compose.setContent {
        val loading = remember { DetailsLoadingFocus() }
        Column(Modifier.nuvioTrackFocusPresence()) {
            if (!loaded) {
                loading.waited = true
                Box(
                    Modifier
                        .focusRequester(back)
                        .onFocusChanged { if (it.isFocused) loading.backFocused = true }
                        .size(40.dp)
                        .focusable(),
                )
            } else {
                CompositionLocalProvider(LocalDetailsEntryFocus provides rememberDetailsEntryFocus(loading, null)) {
                    Box(Modifier.testTag("back").size(40.dp).focusable())
                    Box(Modifier.testTag("play").detailsEntryFocus().size(40.dp).focusable(playEnabled))
                }
            }
        }
    }

    @Test
    fun focusMovesFromTheLoadingBackButtonToPlay() {
        showPage()
        compose.runOnIdle { back.requestFocus() }
        compose.runOnIdle { loaded = true }
        compose.onNodeWithTag("play").assertIsFocused()
    }

    @Test
    fun playIsFocusedWhenNothingWasFocusedWhileLoading() {
        showPage()
        compose.runOnIdle { loaded = true }
        compose.onNodeWithTag("play").assertIsFocused()
    }

    @Test
    fun anotherControlIsFocusedWhenPlayIsUnavailable() {
        showPage(playEnabled = false)
        compose.runOnIdle { loaded = true }
        compose.onNodeWithTag("back").assertIsFocused()
    }

    @Test
    fun aPageThatWasReadyAtOnceIsLeftAlone() {
        loaded = true
        showPage()
        compose.onNodeWithTag("play").assertIsNotFocused()
    }
}
