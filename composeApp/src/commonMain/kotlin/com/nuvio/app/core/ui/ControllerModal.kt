package com.nuvio.app.core.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.LocalFocusManager
import com.nuvio.app.controller.ControllerFocusEngine
import com.nuvio.app.controller.ControllerManager
import com.nuvio.app.controller.FocusRingOverlay
import com.nuvio.app.controller.FocusRingRegistry
import com.nuvio.app.controller.FocusRingTarget
import com.nuvio.app.controller.LocalFocusRingLayer

// The modal's content may take a few frames to compose and lay out (dialog and sheet entry
// animations); keep offering it focus for about half a second.
private const val SeedFocusAttempts = 30

/**
 * Makes [content] modal for the controller and the keyboard. Put it inside a dialog, sheet, menu or
 * popup, around the content that window layer shows, so it runs under the modal's own focus owner.
 *
 * While it is composed:
 * - the d-pad, arrow keys, A and Enter move and press focus inside it, never on the screen behind;
 * - B and Esc call [onDismissRequest] (only swallowed when [dismissOnBack] is false: a dialog that
 *   must be answered still may not let them go back on the screen behind it);
 * - every other controller button is swallowed (no tab switching, search or scrolling behind it);
 * - the focus ring is drawn on top of it, and the ring behind it is hidden until it closes.
 *
 * With [seedFocus], focus lands on its first control when it opens under controller navigation,
 * unless something inside already took it (a text field asking for focus, an engine overlay row).
 */
@Composable
fun ControllerModal(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissOnBack: Boolean = true,
    seedFocus: Boolean = true,
    content: @Composable () -> Unit,
) {
    val token = remember { Any() }
    val focusManager = LocalFocusManager.current
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val latestDismissOnBack by rememberUpdatedState(dismissOnBack)
    val onBack = remember { { if (latestDismissOnBack) latestDismiss() } }
    val probe = remember { ModalFocusProbe() }
    var hostHasFocus by remember { mutableStateOf(false) }
    // Read off composition (by the focus bridge), so not snapshot state.
    val focusFlag = remember { booleanArrayOf(false) }

    DisposableEffect(focusManager) {
        ComposePopupFocus.push(focusManager) { focusFlag[0] }
        onDispose { ComposePopupFocus.pop(focusManager) }
    }
    DisposableEffect(token) {
        ControllerFocusEngine.pushComposeModal(token, onBack)
        FocusRingRegistry.pushLayer(token)
        onDispose {
            FocusRingRegistry.popLayer(token)
            ControllerFocusEngine.popComposeModal(token)
        }
    }
    // Esc (and the platform back gesture): topmost handler wins, so nested modals close one at a time.
    PlatformBackHandler(enabled = true, onBack = onBack)

    val navigating by ControllerManager.isNavigationActive.collectAsState()
    // Also runs when the controller wakes up while the modal is already open (opened with the mouse).
    LaunchedEffect(navigating, seedFocus) {
        if (!navigating || !seedFocus) return@LaunchedEffect
        repeat(SeedFocusAttempts) {
            withFrameNanos { }
            if (focusFlag[0] || ControllerFocusEngine.hasFocusedOverlayStop()) return@LaunchedEffect
            if (focusManager.moveFocus(FocusDirection.Next) && focusFlag[0]) return@LaunchedEffect
        }
    }

    // A ring for focused controls that do not report one themselves (no nuvioFocusBorder): the
    // probe reads the focused child's bounds each frame while the controller is in use.
    val shape = MaterialTheme.nuvio.shapes.compactCard
    var hostOrigin by remember { mutableStateOf(Offset.Zero) }
    var probedRect by remember { mutableStateOf<Rect?>(null) }
    LaunchedEffect(navigating, hostHasFocus) {
        if (!navigating || !hostHasFocus) {
            probedRect = null
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { }
            val rect = probe.focusedRect()?.takeIf { it.width > 0f && it.height > 0f }
            if (rect != probedRect) probedRect = rect
        }
    }
    val fallback = probedRect?.let { rect ->
        FocusRingTarget(owner = probe, bounds = rect.translate(hostOrigin), shape = shape, layer = token)
    }

    Box(
        modifier = modifier
            .onGloballyPositioned { if (it.isAttached) hostOrigin = it.positionInRoot() }
            .onFocusChanged {
                focusFlag[0] = it.hasFocus
                hostHasFocus = it.hasFocus
            }
            .then(ModalFocusProbeElement(probe)),
    ) {
        CompositionLocalProvider(LocalFocusRingLayer provides token) {
            content()
        }
        FocusRingOverlay(layer = token, fallback = fallback)
    }
}

/** Reads the bounds of the focused control inside a [ControllerModal], relative to the modal. */
private class ModalFocusProbe {
    var node: ModalFocusProbeNode? = null

    fun focusedRect(): Rect? = node?.let { probe -> runCatching { probe.target.getFocusedRect() }.getOrNull() }
}

// A focus target that never takes focus itself: it groups the modal's focusables so getFocusedRect
// can report whichever of them holds focus, and so onFocusChanged above sees hasFocus.
private class ModalFocusProbeNode(private var probe: ModalFocusProbe) : DelegatingNode() {
    val target: FocusTargetModifierNode = delegate(FocusTargetModifierNode(focusability = Focusability.Never))

    override fun onAttach() {
        probe.node = this
    }

    override fun onDetach() {
        if (probe.node === this) probe.node = null
    }

    fun update(next: ModalFocusProbe) {
        if (next === probe) return
        if (probe.node === this) probe.node = null
        probe = next
        if (isAttached) probe.node = this
    }
}

private data class ModalFocusProbeElement(val probe: ModalFocusProbe) : ModifierNodeElement<ModalFocusProbeNode>() {
    override fun create(): ModalFocusProbeNode = ModalFocusProbeNode(probe)

    override fun update(node: ModalFocusProbeNode) = node.update(probe)
}
