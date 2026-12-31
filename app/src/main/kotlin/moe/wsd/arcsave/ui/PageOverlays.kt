package moe.wsd.arcsave.ui

import android.os.SystemClock
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.lifecycle.lifecycleScope
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import kotlinx.coroutines.launch
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.home.log

internal class DialogState {
    var modal by mutableStateOf<Modal?>(null)
    var modalVisible by mutableStateOf(false)
    var modalCounter = 0L
    val confirmationGuard = TapGuard()
    val messages = SnackbarHostState()
    var messageActive by mutableStateOf(false)
}

// 提示窗口的触摸事件交给下层页面处理
private val messageProperties =
    PopupProperties(
        flags =
            LayoutParams.FLAG_NOT_TOUCHABLE or
                LayoutParams.FLAG_NOT_FOCUSABLE or
                LayoutParams.FLAG_NOT_TOUCH_MODAL,
        dismissOnBackPress = false,
        dismissOnClickOutside = false,
        excludeFromSystemGesture = false,
    )

internal data class Modal(
    val id: Long,
    val title: String,
    val summary: String?,
    val requiresRoot: Boolean,
    val panel: (@Composable (Long) -> Unit)?,
    val onClose: () -> Unit,
    val buttons: @Composable (Long) -> Unit,
)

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
    panel: (@Composable (Long) -> Unit)? = null,
    onClose: () -> Unit = {},
    buttons: @Composable (Long) -> Unit,
) {
    if (requiresRoot && !gameState.canUseGames) return
    dialogs.modal?.let { close(it.id) {} }
    dialogs.modal =
        Modal(++dialogs.modalCounter, title, summary, requiresRoot, panel, onClose, buttons)
    dialogs.modalVisible = true
}

internal fun EditorSession.close(id: Long, action: () -> Unit) {
    val modal = dialogs.modal ?: return
    if (modal.id != id || !dialogs.modalVisible) return
    dialogs.modalVisible = false
    modal.onClose()
    action()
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

// 两次确认的按钮可能出现在同一位置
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
        snackbarHost = {
            if (!hasBottomBar) {
                MessageHost(
                    Modifier.windowInsetsPadding(
                        WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)
                    )
                )
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) { content() }
    }
}

@Composable
internal fun EditorSession.PageOverlays(active: Boolean) {
    val modal = dialogs.modal
    if (active && modal != null && (!modal.requiresRoot || gameState.canUseGames))
        key(modal.id) {
            OverlayDialog(
                show = dialogs.modalVisible,
                title = modal.title,
                summary = modal.summary,
                onDismissRequest = {
                    if (dialogs.modal?.id == modal.id) {
                        saves.cancelWrite()
                        close(modal.id) {}
                    }
                },
                onDismissFinished = {
                    if (dialogs.modal?.id == modal.id && !dialogs.modalVisible) dialogs.modal = null
                },
                customContent =
                    if (modal.panel == null) null
                    else {
                        { modal.panel(modal.id) }
                    },
            ) {
                modal.buttons(modal.id)
            }
        }
}

@Composable
internal fun EditorSession.MessageHost(modifier: Modifier) {
    var rendered by remember { mutableIntStateOf(0) }
    if (!dialogs.messageActive && rendered == 0) return
    Box(modifier) {
        // 锚点高度用于计算提示条相对底栏的位置
        BoxWithConstraints(Modifier.fillMaxWidth().height(1.dp)) {
            val hostWidth = maxWidth
            Popup(alignment = Alignment.BottomCenter, properties = messageProperties) {
                SnackbarHost(
                    state = dialogs.messages,
                    modifier = Modifier.width(hostWidth),
                    canSwipeToDismiss = false,
                ) { data ->
                    DisposableEffect(data) {
                        rendered++
                        onDispose { rendered-- }
                    }
                    Snackbar(data)
                }
            }
        }
    }
}

internal fun EditorSession.showMessage(id: Int) = showMessage(localized(id))

internal fun EditorSession.showMessage(message: String) {
    activity.lifecycleScope.launch {
        dialogs.messages.newestSnackbarData()?.dismiss()
        dialogs.messageActive = true
        dialogs.messages.showSnackbar(message, duration = SnackbarDuration.Custom(2200L))
        dialogs.messageActive = dialogs.messages.newestSnackbarData() != null
    }
}
