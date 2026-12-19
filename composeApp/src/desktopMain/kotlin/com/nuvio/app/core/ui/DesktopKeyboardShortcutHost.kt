package com.nuvio.app.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.FocusDirection
import com.nuvio.app.core.ui.find.FindInPage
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
            if (event.keyCode != KeyEvent.VK_ESCAPE && !event.isPlayerBackspace()) {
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
 * Backspace leaves the player like Escape. Only on the bare player: once a panel or dialog is
 * open it may hold a text field, where Backspace has to delete text.
 */
private fun KeyEvent.isPlayerBackspace(): Boolean =
    keyCode == KeyEvent.VK_BACK_SPACE &&
        modifiersEx == 0 &&
        FindInPage.isPlayerActive() &&
        !DesktopEscapeShortcut.hasModalHandler