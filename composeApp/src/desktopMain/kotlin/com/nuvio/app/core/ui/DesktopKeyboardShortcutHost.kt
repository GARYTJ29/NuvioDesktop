package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import com.nuvio.app.core.ui.find.FindInPage
import com.nuvio.app.features.gamepad.GamepadRouter
import java.awt.KeyEventDispatcher
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent

private const val ESCAPE_DEBOUNCE_MS = 300L

/**
 * Installs the desktop Escape shortcut and gives keyboard focus an entry point on app start.
 *
 * Without an initial focus target Compose Desktop has nothing to deliver arrow keys to, so the
 * first press would be dropped. Focusing the first available target on start is what makes the
 * screen keyboard-reachable without an extra press.
 */
@Composable
internal fun DesktopKeyboardShortcutHost() {
    val focusManager = LocalFocusManager.current
    val focusManagerState = rememberUpdatedState(focusManager)

    DisposableEffect(Unit) {
        var lastEscapeAtMs = 0L
        val dispatcher = KeyEventDispatcher { event: KeyEvent ->
            if (event.id != KeyEvent.KEY_PRESSED) return@KeyEventDispatcher false
            // Find in page (Ctrl+F, Enter/F3 to step, Esc to close) goes before Escape-as-back.
            if (FindInPage.handleKey(event)) return@KeyEventDispatcher true
            if (event.keyCode != KeyEvent.VK_ESCAPE && !event.isBackBackspace()) {
                return@KeyEventDispatcher false
            }
            // IR remotes and held gamepad buttons repeat Esc; navigating twice would skip a
            // screen, so swallow presses inside the debounce window.
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastEscapeAtMs < ESCAPE_DEBOUNCE_MS) return@KeyEventDispatcher true
            lastEscapeAtMs = nowMs
            val back = DesktopEscapeShortcut.onBack ?: return@KeyEventDispatcher false
            // Run the handler after the current key dispatch finishes. Acting inside the AWT
            // dispatcher could dispose the focused popup's root while Compose was still handling
            // the key ("RootNodeOwner is already disposed").
            javax.swing.SwingUtilities.invokeLater { back() }
            true
        }
        KeyboardFocusManager.getCurrentKeyboardFocusManager()
            .addKeyEventDispatcher(dispatcher)

        focusManagerState.value.moveFocus(FocusDirection.Next)

        onDispose {
            KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .removeKeyEventDispatcher(dispatcher)
        }
    }
}

/**
 * Backspace goes back like Escape, on every screen, but never while a text field has focus,
 * where it has to delete text. In the player only on the bare player: a panel there may hold
 * a text field that Compose does not see.
 */
private fun KeyEvent.isBackBackspace(): Boolean =
    keyCode == KeyEvent.VK_BACK_SPACE &&
        modifiersEx == 0 &&
        !GamepadRouter.isTextFieldFocused &&
        // The find bar sits outside the app content whose text input GamepadRouter tracks.
        !FindInPage.isFieldFocused &&
        !(FindInPage.isPlayerActive() && DesktopEscapeShortcut.hasModalHandler)