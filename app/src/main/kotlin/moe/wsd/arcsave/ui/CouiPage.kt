package moe.wsd.arcsave.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.FabPosition
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarScrim
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.ToolbarPosition
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.blur.TopAppBarGlow
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.effect.LocalPanelMaterialBlur
import io.github.suqi8.coui.kmp.effect.LocalPopupMaterialBlur
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import moe.wsd.arcsave.R

enum class CouiTopBarStyle {
    Large,
    Small,
    SettingsHome,
}

@Stable
class CouiPageContentScope(val contentPadding: PaddingValues, val scrollBehavior: ScrollBehavior)

fun Modifier.couiPageScroll(scope: CouiPageContentScope): Modifier =
    this.scrollEndHaptic()
        .overScrollVertical()
        .nestedScroll(scope.scrollBehavior.nestedScrollConnection)
        .fillMaxHeight()

@Composable
fun isWideWindow(): Boolean {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) {
        val width = size.width.toDp()
        val height = size.height.toDp()
        width >= 840.dp || (width >= 600.dp && height < width)
    }
}

@Composable
fun CouiPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    navigationOverride: (@Composable () -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    topBarContainer: @Composable (topBar: @Composable () -> Unit) -> Unit = { topBar -> topBar() },
    topBarSearchState: TopAppBarSearchState? = null,
    scrollBehavior: ScrollBehavior = COUIScrollBehavior(),
    listState: LazyListState? = null,
    hostPadding: PaddingValues? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingBar: Boolean = false,
    overlays: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    floatingToolbar: @Composable () -> Unit = {},
    floatingToolbarPosition: ToolbarPosition = ToolbarPosition.BottomCenter,
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val backdrop = rememberPageBackdrop()
    val materialBackdrop = rememberMaterialBackdropProvider(backdrop)
    val popupBlur = rememberPopupMaterialBlur(backdrop)
    Scaffold(
        modifier = modifier,
        topBar = {
            CompositionLocalProvider(
                LocalPopupMaterialBlur provides popupBlur,
                LocalMaterialBackdrop provides materialBackdrop,
            ) {
                topBarContainer {
                    CouiPageTopBar(
                        title = title,
                        scrollBehavior = scrollBehavior,
                        listState = listState,
                        backdrop = backdrop,
                        subtitle = subtitle,
                        onBack = onBack,
                        navigationOverride = navigationOverride,
                        style = topBarStyle,
                        wide = wide,
                        actions = actions,
                        searchState = topBarSearchState,
                        bottomContent = topBarBottomContent,
                    )
                }
            }
        },
        bottomBar = {
            CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                bottomBar()
            }
        },
        floatingActionButton = {
            CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                floatingActionButton()
            }
        },
        floatingActionButtonPosition = floatingActionButtonPosition,
        floatingToolbar = {
            CompositionLocalProvider(LocalMaterialBackdrop provides materialBackdrop) {
                floatingToolbar()
            }
        },
        floatingToolbarPosition = floatingToolbarPosition,
    ) { innerPadding ->
        val safeBottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding()
        // 布局阶段读取边距，让列表和折叠标题同步移动
        val padding =
            remember(innerPadding, safeBottom, hostPadding) {
                PageContentPadding(innerPadding, safeBottom, hostPadding)
            }
        val scope =
            remember(padding, scrollBehavior) { CouiPageContentScope(padding, scrollBehavior) }
        Box(
            Modifier.fillMaxSize()
                .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
        ) {
            CompositionLocalProvider(
                LocalPopupMaterialBlur provides popupBlur,
                LocalPanelMaterialBlur provides popupBlur,
            ) {
                Box(Modifier.fillMaxSize()) {
                    content(scope)
                    if (floatingBar)
                        FloatingNavigationBarScrim(Modifier.align(Alignment.BottomCenter))
                }
                overlays()
            }
        }
    }
}

@Stable
private class PageContentPadding(
    private val innerPadding: PaddingValues,
    private val safeBottom: Dp,
    private val hostPadding: PaddingValues?,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        innerPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = innerPadding.calculateTopPadding() + 12.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        innerPadding.calculateRightPadding(layoutDirection)

    // 共享底栏的高度已包含导航栏边距
    override fun calculateBottomPadding(): Dp =
        maxOf(
            innerPadding.calculateBottomPadding(),
            safeBottom,
            hostPadding?.calculateBottomPadding() ?: 0.dp,
        )
}

@Composable
fun CouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    overlays: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        topBarStyle = topBarStyle,
        wide = wide,
        actions = actions,
        topBarBottomContent = topBarBottomContent,
        listState = listState,
        overlays = overlays,
    ) { scope ->
        CouiPageList(scope, state = listState, content = content)
    }
}

@Composable
internal fun CouiPageList(
    scope: CouiPageContentScope,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
    content: LazyListScope.() -> Unit,
) {
    PageColumn(
        state = state,
        modifier = modifier.fillMaxSize().couiPageScroll(scope),
        contentPadding = scope.contentPadding,
    ) {
        // 固定首项的键，保持异步插入卡片时的滚动位置
        item(key = "coui_page_start") { Spacer(Modifier.height(1.dp)) }
        content()
        item(key = "coui_page_tail") { Spacer(Modifier.height(32.dp)) }
    }
}

@Composable
fun CouiPageTopBar(
    title: String,
    scrollBehavior: ScrollBehavior,
    backdrop: LayerBackdrop?,
    modifier: Modifier = Modifier,
    listState: LazyListState? = null,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    navigationOverride: (@Composable () -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    actions: @Composable RowScope.() -> Unit = {},
    searchState: TopAppBarSearchState? = null,
    bottomContent: @Composable () -> Unit = {},
) {
    val colors = COUITheme.colorScheme
    val barColor = if (backdrop != null) Color.Transparent else colors.backgroundWithCard
    // 恢复列表位置时可能没有嵌套滚动事件，使用实际偏移量补算光晕
    val glowThresholdPx = with(LocalDensity.current) { 30.dp.toPx() }
    val actualScrollOffset: () -> Float = {
        listState?.let { state ->
            if (state.firstVisibleItemIndex > 1) glowThresholdPx
            else state.firstVisibleItemScrollOffset.toFloat().coerceAtLeast(0f)
        } ?: 0f
    }
    val glow: (@Composable BoxScope.() -> Unit)? =
        if (backdrop != null) {
            {
                TopAppBarGlow(
                    backdrop = backdrop,
                    scrollOffsetPx = {
                        maxOf(scrollBehavior.state.glowScrollOffsetPx, actualScrollOffset())
                    },
                    isDark = colors.isDark,
                    baseColor = colors.backgroundWithCard,
                    enabled = true,
                )
            }
        } else {
            null
        }
    val navigationIcon: @Composable () -> Unit =
        navigationOverride
            ?: {
                if (onBack != null) {
                    IconButton(onClick = debouncedClick(onBack)) {
                        Icon(
                            imageVector = COUIIcons.Back,
                            contentDescription = stringResource(R.string.navigate_back),
                            tint = colors.labelPrimary,
                        )
                    }
                }
            }
    if (style == CouiTopBarStyle.Small || (wide && style == CouiTopBarStyle.Large)) {
        SmallTopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            scrollBehavior = scrollBehavior,
            glow = glow,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    } else {
        val home = style == CouiTopBarStyle.SettingsHome
        TopAppBar(
            title = title,
            modifier = modifier,
            subtitle = subtitle,
            color = barColor,
            scrollBehavior = scrollBehavior,
            expandedHeight = if (home) 116.dp else TopAppBarDefaults.ExpandedHeight,
            largeTitleFontSize = if (home) 40.sp else TopAppBarDefaults.largeTitleFontSize(),
            titlePadding = if (home) 24.dp else Dp.Unspecified,
            largeTitleBottomMargin = if (home) 18.dp else Dp.Unspecified,
            fadeLargeTitleOnCollapse = home,
            glow = glow,
            navigationIcon = navigationIcon,
            actions = actions,
            searchState = searchState,
            bottomContent = bottomContent,
        )
    }
}
