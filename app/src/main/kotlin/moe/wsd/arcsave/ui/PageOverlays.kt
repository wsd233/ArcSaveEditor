package moe.wsd.arcsave.ui

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathHitTester
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.requireLayoutDirection
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPanelMaterialBlur
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.squircle.SquircleShape
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.home.log

internal class DialogState {
    private val queue = mutableStateListOf<Modal>()
    private var closingId by mutableLongStateOf(0L)
    val modal by derivedStateOf { queue.firstOrNull() }
    // 退出期间仍由弹窗拦截页面操作
    val modalVisible
        get() = modal != null
    val closing
        get() = modal?.id == closingId
    var modalCounter = 0L
    val confirmationGuard = TapGuard()
    val messages = SnackbarHostState()

    fun enqueue(modal: Modal) {
        queue.add(modal)
    }

    fun isOpen(id: Long) = modal?.id == id && closingId != id

    fun close(id: Long, action: () -> Unit) {
        val current = modal ?: return
        if (!isOpen(id)) return
        closingId = id
        // 尚未显示的弹窗没有退出动画
        if (!current.shown) finish(id)
        current.onClose()
        action()
    }

    // 退出动画结束后再显示下一个弹窗
    fun finish(id: Long) {
        if (closingId == id && modal?.id == id) queue.removeAt(0)
    }

    fun discard(matches: (Modal) -> Boolean) {
        val current = modal ?: return
        val removed = queue.filter { it !== current && matches(it) }
        queue.removeAll(removed)
        if (matches(current)) close(current.id) {}
        removed.forEach { it.onClose() }
    }
}

internal data class Modal(
    val id: Long,
    val title: String,
    val summary: String?,
    val requiresRoot: Boolean,
    val writeConfirmation: Boolean,
    val panel: (@Composable (Long) -> Unit)?,
    val onClose: () -> Unit,
    val buttons: @Composable (Long) -> Unit,
) {
    var shown = false
}

internal fun EditorSession.problem(message: String) {
    log(localized(R.string.log_failure, message))
    openModal(localized(R.string.operation_failed), message) { id ->
        DialogButtons(null, localized(R.string.ok), null) { close(id) {} }
    }
}

internal fun EditorSession.openModal(
    title: String,
    summary: String? = null,
    requiresRoot: Boolean = false,
    writeConfirmation: Boolean = false,
    panel: (@Composable (Long) -> Unit)? = null,
    onClose: () -> Unit = {},
    buttons: @Composable (Long) -> Unit,
) {
    if (requiresRoot && !gameState.canUseGames) return
    dialogs.enqueue(
        Modal(
            ++dialogs.modalCounter,
            title,
            summary,
            requiresRoot,
            writeConfirmation,
            panel,
            onClose,
            buttons,
        )
    )
}

internal fun EditorSession.close(id: Long, action: () -> Unit) = dialogs.close(id, action)

internal fun EditorSession.dismiss(modal: Modal) {
    close(modal.id) { if (modal.writeConfirmation) saves.cancelWrite() }
}

internal fun EditorSession.confirm(
    title: String,
    summary: String,
    requiresRoot: Boolean = false,
    onClose: () -> Unit = {},
    action: () -> Unit,
) {
    openModal(title, summary, requiresRoot = requiresRoot, onClose = onClose) { id ->
        DialogButtons(localized(R.string.cancel), localized(R.string.ok), { close(id) {} }) {
            close(id, action)
        }
    }
}

@Composable
internal fun EditorSession.DialogButtons(
    negative: String?,
    positive: String,
    negAction: (() -> Unit)?,
    positiveEnabled: Boolean = true,
    posAction: () -> Unit,
) {
    DialogButtonBar(
        negative = negative?.let { DialogButtonBarAction(it, onClick = negAction ?: {}) },
        positive =
            DialogButtonBarAction(
                positive,
                enabled = positiveEnabled,
                recommended = true,
                onClick = {
                    if (dialogs.confirmationGuard.accept(SystemClock.elapsedRealtime(), false))
                        posAction()
                },
            ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun EditorSession.MessageScaffold(hasBottomBar: Boolean, content: @Composable () -> Unit) {
    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
    ) { padding ->
        val backdrop = if (dialogs.modalVisible) rememberPageBackdrop() else null
        Box(
            Modifier.fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
        ) {
            content()
            MessageHost(hasBottomBar, Modifier.align(Alignment.BottomCenter))
        }
        val modal = dialogs.modal ?: return@Scaffold
        LaunchedEffect(modal.id) { dialogs.messages.newestSnackbarData()?.dismiss() }
        val blur = rememberPopupMaterialBlur(backdrop)
        CompositionLocalProvider(
            LocalPopupMaterialBlur provides blur,
            LocalPanelMaterialBlur provides blur,
        ) {
            key(modal.id) { SessionDialog(modal) }
        }
    }
}

@Composable
private fun EditorSession.SessionDialog(modal: Modal) {
    if (modal.requiresRoot && !gameState.canUseGames && !dialogs.closing) return
    OverlayDialog(
        show = !dialogs.closing,
        title = modal.title,
        summary = modal.summary,
        onDismissRequest = { dismiss(modal) },
        onDismissFinished = { dialogs.finish(modal.id) },
        customContent = modal.panel?.let { panel -> { panel(modal.id) } },
    ) {
        DisposableEffect(modal.id) {
            modal.shown = true
            onDispose { modal.shown = false }
        }
        modal.buttons(modal.id)
    }
}

private data class MessageInput(val pressed: MutableState<Boolean>? = null) :
    ModifierNodeElement<MessageInputNode>() {
    override fun create() = MessageInputNode(pressed)

    override fun update(node: MessageInputNode) {
        node.pressed = pressed
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "messageInput"
        properties["host"] = pressed == null
    }
}

private class MessageInputNode(var pressed: MutableState<Boolean>?) :
    Modifier.Node(), PointerInputModifierNode {
    private val blocked = mutableSetOf<PointerId>()

    // 阴影和动画留白允许下层页面接收触摸
    override fun sharePointerInputWithSiblings() = pressed == null

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        val state = pressed ?: return
        if (pass != PointerEventPass.Initial) return
        for (change in pointerEvent.changes) {
            if (change.pressed && !change.previousPressed && contains(change.position, bounds))
                blocked.add(change.id)
            if (change.id in blocked) change.consume()
            if (!change.pressed) blocked.remove(change.id)
        }
        state.value = blocked.isNotEmpty()
    }

    override fun onCancelPointerInput() {
        blocked.clear()
        pressed?.value = false
    }

    private fun contains(position: Offset, bounds: IntSize) = with(requireDensity()) {
        val margin = Offset(16.dp.roundToPx().toFloat(), 4.dp.roundToPx().toFloat())
        val size = Size(bounds.width - 2 * margin.x, bounds.height - 2 * margin.y)
        val layout = requireLayoutCoordinates()
        val radius =
            if (layout[FirstBaseline] == layout[LastBaseline]) COUIRoundCorner.Full
            else SnackbarDefaults.CornerRadius
        val shape = SquircleShape(radius, COUIRoundCorner.UnspecifiedWeight)
        val outline = shape.createOutline(size, requireLayoutDirection(), this)
        val path = Path().apply { addOutline(outline) }
        position - margin in PathHitTester().apply { updatePath(path) }
    }
}

@Composable
private fun EditorSession.MessageHost(hasBottomBar: Boolean, modifier: Modifier) {
    // 共用提示条容器，切换页面时只调整底部间距
    val insets =
        if (hasBottomBar) WindowInsets.ime.union(FloatingNavigationBarDefaults.bottomInsets())
        else WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
    val bar = FloatingNavigationBarDefaults
    val bottom = if (hasBottomBar) bar.Height + bar.VerticalOutSidePadding + 12.dp - 32.dp else 0.dp
    SnackbarHost(
        state = dialogs.messages,
        modifier =
            modifier.windowInsetsPadding(insets).padding(bottom = bottom).then(MessageInput()),
        canSwipeToDismiss = false,
    ) { data ->
        val pressed = remember(data) { mutableStateOf(false) }
        val accessibility = LocalAccessibilityManager.current
        val held = pressed.value
        LaunchedEffect(data, held) {
            if (held) return@LaunchedEffect
            val duration = 2200L
            delay(
                accessibility?.calculateRecommendedTimeoutMillis(
                    duration,
                    containsIcons = true,
                    containsText = true,
                    containsControls = false,
                ) ?: duration
            )
            data.dismiss()
        }
        Snackbar(data, modifier = MessageInput(pressed))
    }
}

internal fun EditorSession.showMessage(id: Int) = showMessage(localized(id))

internal fun EditorSession.showMessage(message: String) {
    activity.lifecycleScope.launch {
        // 避免提示条遮住下一个弹窗
        if (dialogs.modalVisible) snapshotFlow { dialogs.modalVisible }.first { !it }
        dialogs.messages.newestSnackbarData()?.dismiss()
        dialogs.messages.showSnackbar(message, duration = SnackbarDuration.Indefinite)
    }
}
