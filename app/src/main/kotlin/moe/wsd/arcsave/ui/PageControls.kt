package moe.wsd.arcsave.ui

import android.os.SystemClock
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.DropdownArrowEndAction
import io.github.suqi8.coui.kmp.basic.DropdownDefaults
import io.github.suqi8.coui.kmp.basic.DropdownEntry
import io.github.suqi8.coui.kmp.basic.DropdownImpl
import io.github.suqi8.coui.kmp.basic.DropdownItem
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ListPopupColumn
import io.github.suqi8.coui.kmp.basic.PopupPositionProvider
import io.github.suqi8.coui.kmp.basic.Switch
import io.github.suqi8.coui.kmp.basic.SwitchDefaults
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.More
import io.github.suqi8.coui.kmp.overlay.OverlayListPopup
import io.github.suqi8.coui.kmp.popup.OverlayDropdownPopup
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.CouiHapticEffect
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.rememberCouiHaptic
import kotlinx.coroutines.delay
import moe.wsd.arcsave.R

internal val LocalPagerMoving = compositionLocalOf<() -> Boolean> { { false } }

private class PageGesture {
    val taps = TapGuard.Gesture()
    var buttonHeld by mutableStateOf(false)
}

private val LocalGesture = compositionLocalOf<PageGesture?> { null }
private val LocalPageList = compositionLocalOf<LazyListState?> { null }

internal val cardModifier =
    Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)

@Composable
internal fun PageColumn(
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: LazyListScope.() -> Unit,
) {
    val gesture = remember(state) { PageGesture() }
    val pagerMoving = LocalPagerMoving.current
    val track =
        Modifier.pointerInput(state, pagerMoving) {
            awaitEachGesture {
                val down =
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                gesture.taps.begin(state.isScrollInProgress || pagerMoving())
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val point = event.changes.firstOrNull { it.id == down.id }
                    val distance =
                        if (point == null || event.changes.size > 1) Float.MAX_VALUE
                        else (point.position - down.position).getDistance()
                    gesture.taps.move(
                        distance,
                        viewConfiguration.touchSlop,
                        state.isScrollInProgress || pagerMoving(),
                    )
                } while (event.changes.any { it.pressed })
                awaitPointerEvent(PointerEventPass.Final)
                gesture.taps.begin(false)
            }
        }
    CompositionLocalProvider(LocalPageList provides state, LocalGesture provides gesture) {
        LazyColumn(
            modifier = track.then(modifier),
            state = state,
            contentPadding = contentPadding,
            userScrollEnabled = !gesture.buttonHeld,
            flingBehavior = rememberCOUIFlingBehavior(),
            content = content,
        )
    }
}

// 移动事件留给 COUI 处理，列表只记录拖动距离
@Composable
internal fun Modifier.pageButton(enabled: Boolean): Modifier {
    val gesture = LocalGesture.current ?: return this
    if (!enabled) return this
    val haptic = rememberCouiHaptic()
    return pointerInput(gesture, haptic) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (gesture.buttonHeld || gesture.taps.blocksTap(false)) return@awaitEachGesture
            gesture.buttonHeld = true
            try {
                haptic(CouiHapticEffect.Switch)
                do {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                } while (event.changes.any { it.pressed })
            } finally {
                gesture.buttonHeld = false
            }
        }
    }
}

@Composable
internal fun debouncedQuery(query: String): String {
    var settled by remember { mutableStateOf(query) }
    LaunchedEffect(query) {
        if (query.isNotEmpty()) delay(180)
        settled = query
    }
    return if (query.isEmpty()) "" else settled
}

@Composable
internal fun rememberTapFilter(
    allowControlDrag: Boolean = false,
    allowRapidTaps: Boolean = false,
): () -> Boolean {
    val list = LocalPageList.current
    val gesture = LocalGesture.current
    val pagerMoving = LocalPagerMoving.current
    val guard =
        remember(allowRapidTaps) { if (allowRapidTaps) TapGuard.unthrottled() else TapGuard() }
    return remember(list, gesture, pagerMoving, allowControlDrag, guard) {
        {
            guard.accept(
                SystemClock.elapsedRealtime(),
                list?.isScrollInProgress == true ||
                    pagerMoving() ||
                    gesture?.taps?.blocksTap(allowControlDrag) == true,
            )
        }
    }
}

@Composable
internal fun debouncedClick(action: () -> Unit): () -> Unit {
    val accept = rememberTapFilter()
    val latest by rememberUpdatedState(action)
    return remember(accept) { { if (accept()) latest() } }
}

@Composable
internal fun Modifier.pageTap(
    enabled: Boolean,
    role: Role? = null,
    allowRapidTaps: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier {
    val accept = rememberTapFilter(allowRapidTaps = allowRapidTaps || role == Role.Switch)
    return combinedClickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        enabled = enabled,
        role = role,
        onLongClick = onLongClick?.let { action -> { if (accept()) action() } },
        onClick = { if (accept()) onClick() },
    )
}

@Composable
internal fun MoreMenu(options: List<Pair<String, (() -> Unit)?>>, enabled: Boolean = true) {
    var open by remember(enabled) { mutableStateOf(false) }
    Box {
        IconButton(
            onClick = debouncedClick { open = true },
            enabled = enabled,
            material = LocalCouiBlurEnabled.current,
            backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
        ) {
            Icon(COUIIcons.More, contentDescription = stringResource(R.string.more))
        }
        OverlayListPopup(
            show = open,
            alignment = PopupPositionProvider.Align.End,
            onDismissRequest = { open = false },
            materialBlur = LocalCouiBlurEnabled.current,
            materialEffect = LocalCouiBlurEnabled.current,
        ) {
            ListPopupColumn {
                options.forEachIndexed { index, (label, action) ->
                    DropdownImpl(
                        text = label,
                        optionSize = options.size,
                        isSelected = false,
                        index = index,
                        enabled = action != null,
                        onSelectedIndexChange = {
                            if (open && action != null) {
                                open = false
                                action()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
internal fun PageArrow(
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    startAction: (@Composable () -> Unit)? = null,
    endActions: (@Composable RowScope.() -> Unit)? = null,
    tapEnabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tap = Modifier.pageTap(enabled && tapEnabled, onClick = onClick)
    if (endActions == null) {
        ArrowPreference(
            title = title,
            summary = summary,
            selected = selected,
            enabled = enabled,
            startAction = startAction,
            modifier = tap,
        )
    } else {
        ArrowPreference(
            title = title,
            summary = summary,
            selected = selected,
            enabled = enabled,
            startAction = startAction,
            modifier = tap,
            endActions = endActions,
        )
    }
}

@Composable
internal fun PageSwitch(
    title: String,
    summary: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    val acceptSwitch = rememberTapFilter(allowControlDrag = true, allowRapidTaps = true)
    val haptic = rememberCouiHaptic()
    BasicComponent(
        title = title,
        summary = summary,
        enabled = enabled,
        modifier =
            Modifier.pageTap(enabled, role = Role.Switch) {
                onCheckedChange(!checked)
                haptic(CouiHapticEffect.Switch)
            },
        endActions = {
            Switch(
                checked = checked,
                enabled = enabled,
                colors =
                    SwitchDefaults.switchColors(
                        checkedThumbColor = Color.White,
                        uncheckedThumbColor = Color.White,
                    ),
                onCheckedChange = { if (acceptSwitch()) onCheckedChange(it) },
            )
        },
    )
}

@Composable
internal fun PageDropdown(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    enabled: Boolean = true,
    applyAfterDismiss: Boolean = false,
) {
    val canOpen = enabled && items.isNotEmpty()
    var expanded by remember(canOpen) { mutableStateOf(false) }
    var waitingForIme by remember(canOpen) { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    val ime = WindowInsets.ime
    val density = LocalDensity.current
    val window = LocalWindowInfo.current
    val colors = COUITheme.colorScheme
    val latestSelect by rememberUpdatedState(onSelectedIndexChange)
    // 等弹层关闭后再应用主题和语言变化
    var pendingSelection by remember(items, canOpen) { mutableStateOf<Int?>(null) }
    val entry =
        remember(items, selectedIndex, canOpen, applyAfterDismiss) {
            DropdownEntry(
                items.mapIndexed { index, label ->
                    DropdownItem(
                        text = label,
                        selected = index == selectedIndex,
                        onClick = {
                            if (expanded && canOpen) {
                                if (applyAfterDismiss) pendingSelection = index
                                else latestSelect(index)
                            }
                        },
                    )
                }
            )
        }

    // 等键盘收起后再测量菜单锚点
    if (waitingForIme) {
        LaunchedEffect(Unit) {
            delay(if (window.containerSize.height / density.density >= 840f) 240L else 100L)
            waitingForIme = false
            expanded = true
        }
    }

    BasicComponent(
        title = title,
        enabled = canOpen,
        holdDownState = expanded,
        modifier =
            Modifier.pageTap(canOpen, role = Role.DropdownList) {
                when {
                    expanded -> expanded = false
                    waitingForIme || pendingSelection != null -> Unit
                    keyboard != null && ime.getBottom(density) > 0 -> {
                        keyboard.hide()
                        waitingForIme = true
                    }
                    else -> expanded = true
                }
            },
        endActions = {
            items.getOrNull(selectedIndex)?.let { value ->
                Text(
                    text = value,
                    modifier = Modifier.padding(end = 4.dp).weight(1f, fill = false),
                    style = COUITheme.textStyles.bodyS,
                    color = if (canOpen) colors.labelSecondary else colors.labelTertiary,
                    textAlign = TextAlign.End,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            DropdownArrowEndAction(
                actionColor = if (canOpen) colors.labelTertiary else colors.labelQuaternary
            )
            // 使用当前行作为菜单锚点
            OverlayDropdownPopup(
                entry = entry,
                show = expanded,
                onDismiss = { expanded = false },
                onDismissFinished = {
                    val selection = pendingSelection
                    pendingSelection = null
                    if (canOpen && selection != null) latestSelect(selection)
                },
                maxHeight = null,
                dropdownColors = DropdownDefaults.dropdownColors(),
                renderInRootScaffold = true,
                preciseClickState = null,
                materialBlur = LocalCouiBlurEnabled.current,
                materialEffect = LocalCouiBlurEnabled.current,
            )
        },
    )
}
