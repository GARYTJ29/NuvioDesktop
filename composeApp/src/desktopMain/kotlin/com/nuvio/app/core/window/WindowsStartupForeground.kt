package com.nuvio.app.core.window

import co.touchlab.kermit.Logger
import com.nuvio.app.features.gamepad.AppForeground
import com.nuvio.app.features.player.desktop.AwtNativeViewResolver
import com.nuvio.app.features.player.desktop.DesktopHostOs
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.awt.Window
import kotlinx.coroutines.delay

/**
 * Brings the main window to the foreground once at startup. By the time the window opens, Windows
 * may no longer let the process take the foreground, leaving it visible but inactive: controller
 * input is ignored and Alt+F4 goes to the desktop.
 */
internal object WindowsStartupForeground {
    @Suppress("FunctionName")
    private interface User32 : Library {
        fun SetForegroundWindow(hwnd: Pointer): Boolean
        fun mouse_event(flags: Int, dx: Int, dy: Int, data: Int, extraInfo: Pointer?)
    }

    private const val ATTEMPTS = 20
    private const val RETRY_DELAY_MS = 100L

    private val log = Logger.withTag("StartupForeground")
    private var claimed = false

    /** Retries briefly while the window is being shown, and stops for good once it is in front. */
    suspend fun claimOnce(window: Window) {
        if (claimed || DesktopHostOs.current != DesktopHostOs.WINDOWS) return
        claimed = true
        val user32 = runCatching { Native.load("user32", User32::class.java) }
            .onFailure { log.w(it) { "user32 not available" } }
            .getOrNull() ?: return

        repeat(ATTEMPTS) {
            if (window.isShowing) {
                if (AppForeground.isForeground()) return
                runCatching {
                    val hwnd = Pointer(AwtNativeViewResolver.resolveNativeViewPointer(window))
                    // Windows only lets the process behind the latest input event take the
                    // foreground. An empty mouse event qualifies and does nothing else.
                    user32.mouse_event(0, 0, 0, 0, null)
                    user32.SetForegroundWindow(hwnd)
                }.onFailure { log.w(it) { "Could not claim the foreground" } }
            }
            delay(RETRY_DELAY_MS)
        }
        if (!AppForeground.isForeground()) log.w { "Windows did not give the app the foreground" }
    }
}
