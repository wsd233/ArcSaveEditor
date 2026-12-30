package moe.wsd.arcsave.ui.navigation

import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.ChipTabContent
import io.github.suqi8.coui.kmp.nav.transition.NavSettleSpec
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import kotlinx.coroutines.flow.drop
import moe.wsd.arcsave.ui.LocalPagerMoving

internal fun NavSettleSpec.animationSpec(visibilityThreshold: Float = 0.0025f) =
    when (this) {
        is NavSettleSpec.Spring -> spring<Float>(dampingRatio, stiffness, visibilityThreshold)
        is NavSettleSpec.Tween -> tween<Float>(durationMillis, easing = easing)
    }

@Composable
private fun tabFlingBehavior(state: PagerState) = with(LocalDensity.current) {
    val width by remember(state) { derivedStateOf { state.layoutInfo.pageSize.coerceAtLeast(1) } }
    key(width) {
        PagerDefaults.flingBehavior(
            state = state,
            snapAnimationSpec = NavTransitions.COUIPageMotion.commit.animationSpec(width * 0.0025f),
            snapPositionalThreshold = minOf(56.dp.toPx() / width, 0.18f),
        )
    }
}

@Composable
internal fun TabPages(
    index: Int,
    count: Int,
    enabled: Boolean,
    onSettled: (Int) -> Unit,
    onMoving: (Boolean) -> Unit,
    content: @Composable (page: Int, interactive: Boolean) -> Unit,
) {
    val layers =
        remember(count) {
            mutableStateListOf(PagerState(index) { count }, PagerState(index) { count })
        }
    var current by remember(count) { mutableIntStateOf(0) }
    val pager = layers[current]
    val select by rememberUpdatedState(onSettled)
    val moving by rememberUpdatedState(onMoving)
    val mounted = remember { mutableStateListOf<Int>() }
    val ready = mounted.singleOrNull() == current

    LaunchedEffect(index) {
        if (pager.settledPage != index) {
            val next = 1 - current
            // 复用已经退出过渡的分页状态，连续点击时不移动仍在显示的旧页面
            if (next in mounted) layers[next] = PagerState(index) { count }
            else layers[next].requestScrollToPage(index)
            current = next
        }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }
            .drop(1)
            .collect { page -> if (pager === layers[current]) select(page) }
    }
    LaunchedEffect(ready, pager.isScrollInProgress) { moving(!ready || pager.isScrollInProgress) }
    ChipTabContent(selectedTabIndex = current, modifier = Modifier.fillMaxSize()) { slot ->
        DisposableEffect(slot) {
            mounted.add(slot)
            onDispose { mounted.remove(slot) }
        }
        val state = layers[slot]
        val active = slot == current && ready
        val input =
            if (active) Modifier
            else
                Modifier.pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach {
                            it.consume()
                        }
                    }
                }
        HorizontalPager(
            state = state,
            modifier = Modifier.fillMaxSize().then(input),
            userScrollEnabled = enabled && active,
            flingBehavior = tabFlingBehavior(state),
        ) { page ->
            val movingNow = remember(state) { { state.isScrollInProgress } }
            CompositionLocalProvider(LocalPagerMoving provides movingNow) {
                content(page, active && page == index)
            }
        }
    }
}
