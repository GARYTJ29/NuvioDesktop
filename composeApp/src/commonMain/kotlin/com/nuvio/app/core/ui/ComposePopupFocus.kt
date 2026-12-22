package com.nuvio.app.core.ui

import androidx.compose.ui.focus.FocusManager

/**
 * Tracks the [FocusManager] of the popup composition that currently owns the screen.
 *
 * Compose popups and modal sheets have their own focus owner; moving focus through the root
 * manager does nothing inside them. While a popup is visible its manager is on top of this stack
 * so the desktop key/gamepad bridge moves focus inside the popup (and Compose scrolls its lists).
 */
internal object ComposePopupFocus {
    private class Entry(val manager: FocusManager, val hasFocus: () -> Boolean)

    private val entries = mutableListOf<Entry>()

    val active: FocusManager?
        get() = synchronized(entries) { entries.lastOrNull()?.manager }

    /**
     * True when the topmost popup holds no focus yet (opened with the mouse, or before its content
     * was laid out). The bridge then lands on its first control instead of moving from nowhere.
     */
    val activeNeedsFocus: Boolean
        get() = synchronized(entries) { entries.lastOrNull() }?.hasFocus?.invoke() == false

    fun push(manager: FocusManager, hasFocus: () -> Boolean = { true }) {
        synchronized(entries) {
            entries.removeAll { it.manager === manager }
            entries.add(Entry(manager, hasFocus))
        }
    }

    fun pop(manager: FocusManager) {
        synchronized(entries) { entries.removeAll { it.manager === manager } }
    }
}
