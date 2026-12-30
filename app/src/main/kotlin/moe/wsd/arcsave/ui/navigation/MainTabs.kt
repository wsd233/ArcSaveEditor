package moe.wsd.arcsave.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.blur.*
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.GridViewFill
import io.github.suqi8.coui.kmp.icon.extended.ListView
import io.github.suqi8.coui.kmp.icon.extended.Notes
import io.github.suqi8.coui.kmp.icon.extended.NotesFill
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.SettingsFill
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.home.HomeContent
import moe.wsd.arcsave.home.LogContent
import moe.wsd.arcsave.home.exportLogs
import moe.wsd.arcsave.scores.*
import moe.wsd.arcsave.settings.SettingsContent
import moe.wsd.arcsave.settings.installResources
import moe.wsd.arcsave.settings.offerUpdate
import moe.wsd.arcsave.ui.*

internal enum class MainTab(val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    HOME(R.string.nav_home, COUIIcons.GridView, COUIIcons.GridViewFill),
    SCORES(R.string.nav_scores, COUIIcons.ListView, COUIIcons.ListViewFill),
    LOGS(R.string.nav_logs, COUIIcons.Notes, COUIIcons.NotesFill),
    SETTINGS(R.string.nav_settings, COUIIcons.Settings, COUIIcons.SettingsFill),
}

internal val couiFade = NavTransitions.COUIPageMotion.programmatic.animationSpec()

@Composable
internal fun EditorSession.MainTabs(
    selectedTab: MainTab,
    playedSongs: Int?,
    songs: List<SongGroup>?,
    onOpen: (MainTab) -> Unit,
    onSong: (String) -> Unit,
    onGames: () -> Unit,
    onMerge: () -> Unit,
    onBackups: () -> Unit,
    active: Boolean,
) {
    val states =
        MainTab.entries.map { tab ->
            if (tab == MainTab.HOME) remember { LazyListState() } else rememberLazyListState()
        }
    val topStates =
        MainTab.entries.map { tab ->
            if (tab == MainTab.HOME) remember { TopAppBarState(-Float.MAX_VALUE, 0f, 0f) }
            else rememberTopAppBarState()
        }
    val homeList = states[MainTab.HOME.ordinal]
    // 首页异步加载完成前保持标题展开
    var homeUserScrolled by remember { mutableStateOf(false) }
    LaunchedEffect(homeList) {
        snapshotFlow { homeList.isScrollInProgress }.collect { if (it) homeUserScrolled = true }
    }
    LaunchedEffect(gameState.hasVerifiedRoot, saves.working != null, gameState.hasSelectedGame) {
        if (!homeUserScrolled && !homeList.isScrollInProgress) {
            homeList.requestScrollToItem(0)
            topStates[MainTab.HOME.ordinal].heightOffset = 0f
            topStates[MainTab.HOME.ordinal].contentOffset = 0f
        }
    }
    LaunchedEffect(selectedTab) {
        if (selectedTab == MainTab.LOGS) {
            states[MainTab.LOGS.ordinal].requestScrollToItem(0)
            topStates[MainTab.LOGS.ordinal].heightOffset = 0f
            topStates[MainTab.LOGS.ordinal].contentOffset = 0f
        }
    }
    val scrolls = topStates.map { COUIScrollBehavior(state = it) }
    var dragging by remember { mutableStateOf(false) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val debounced = debouncedQuery(query)
    val canOfferUpdate =
        active && !busy && dialogs.modal == null && !searching && !scores.batchMode && !dragging
    LaunchedEffect(canOfferUpdate, updates.availableUpdate, updates.resourceOffer) {
        if (!canOfferUpdate) return@LaunchedEffect
        val apk = updates.availableUpdate
        val update = updates.resourceOffer
        if (apk != null) {
            updates.availableUpdate = null
            offerUpdate(apk)
        } else if (update != null) {
            updates.resourceOffer = null
            if (update != catalog.online.revision.value) {
                confirm(
                    localized(R.string.resources_available),
                    localized(R.string.resources_confirm, update.version),
                ) {
                    installResources(update)
                }
            }
        }
    }
    val searchState =
        rememberTopAppBarSearchState(active = selectedTab == MainTab.SCORES && searching)
    val resultsState = rememberLazyListState()
    BackHandler(
        enabled =
            active &&
                !dialogs.modalVisible &&
                (selectedTab != MainTab.HOME || searching || scores.batchMode)
    ) {
        if (selectedTab == MainTab.SCORES && searching) {
            searching = false
            query = ""
        } else if (scores.batchMode) exitBatch() else onOpen(MainTab.HOME)
    }
    val inBatch = selectedTab == MainTab.SCORES && scores.batchMode
    val titles = catalogState.labels.titles
    val results =
        rememberFiltered(songs, if (searching) debounced else "") { entries, filter ->
            filterSongs(entries, titles, filter)
        }
    val visibleSongs = if (searching) results else songs
    val batchVisibleKeys =
        remember(inBatch, visibleSongs) {
            if (inBatch) visibleSongs.orEmpty().flatMap { it.keys }
            else emptyList()
        }
    val shellBackdrop = rememberPageBackdrop()
    val shellMaterial = rememberMaterialBackdropProvider(shellBackdrop)
    Scaffold(
        modifier = Modifier.fillMaxSize(),
        snackbarHost = {
            if (active) {
                val ime = WindowInsets.ime.exclude(FloatingNavigationBarDefaults.bottomInsets())
                // 底栏高度包含上边距，提示条与底栏间隔 12 dp
                val shift = FloatingNavigationBarDefaults.VerticalOutSidePadding + 32.dp - 12.dp
                MessageHost(Modifier.windowInsetsPadding(ime).offset(y = shift))
            }
        },
        bottomBar = {
            CompositionLocalProvider(LocalMaterialBackdrop provides shellMaterial) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    NavBar(selectedTab, visible = !inBatch) { next ->
                        if (next != selectedTab) {
                            searching = false
                            query = ""
                            onOpen(next)
                        }
                    }
                    FloatingEditToolbar(
                        visible = inBatch,
                        materialEffect = LocalCouiBlurEnabled.current,
                    ) {
                        FloatingEditToolbarItem(
                            onClick =
                                debouncedClick {
                                    deleteWorkingScores(scores.selectedKeys.keys.toSet()) {
                                        exitBatch()
                                    }
                                },
                            icon = COUIIcons.Delete,
                            label = localized(R.string.delete),
                            enabled = inBatch && scores.selectedKeys.isNotEmpty() && !busy,
                        )
                    }
                }
            }
        },
    ) { shellPadding ->
        Box(
            Modifier.fillMaxSize()
                .then(
                    if (shellBackdrop != null) Modifier.layerBackdrop(shellBackdrop) else Modifier
                )
        ) {
            TabPages(
                index = selectedTab.ordinal,
                count = states.size,
                enabled = active && !busy && !dialogs.modalVisible && !inBatch && !searching,
                onSettled = { onOpen(MainTab.entries[it]) },
                onMoving = { dragging = it },
            ) { pageIndex, interactive ->
                val page = MainTab.entries[pageIndex]
                val pageInput = if (interactive) Modifier else Modifier.clearAndSetSemantics {}
                val batchOnPage = page == MainTab.SCORES && scores.batchMode
                val title =
                    when (page) {
                        MainTab.SCORES ->
                            if (batchOnPage) {
                                if (scores.selectedKeys.isEmpty()) localized(R.string.select_items)
                                else quantity(R.plurals.selected_items, scores.selectedKeys.size)
                            } else stringResource(R.string.nav_scores)
                        MainTab.LOGS -> stringResource(R.string.nav_logs)
                        MainTab.SETTINGS -> stringResource(R.string.nav_settings)
                        MainTab.HOME -> "ArcSaveEditor"
                    }
                CouiPageScaffold(
                    title = title,
                    modifier = pageInput,
                    topBarStyle = CouiTopBarStyle.Large,
                    wide = isWideWindow(),
                    scrollBehavior = scrolls[pageIndex],
                    listState =
                        if (page == MainTab.SCORES && searchState.isResultsVisible) resultsState
                        else states[pageIndex],
                    navigationOverride =
                        if (batchOnPage) {
                            {
                                ToolbarTextButton(
                                    text = localized(R.string.done),
                                    onClick = debouncedClick { exitBatch() },
                                    backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
                                )
                            }
                        } else null,
                    actions = {
                        if (batchOnPage) {
                            val all =
                                batchVisibleKeys.isNotEmpty() &&
                                    batchVisibleKeys.all { scores.selectedKeys[it] == true }
                            ToolbarTextButton(
                                text =
                                    localized(
                                        if (all) R.string.deselect_all else R.string.select_all
                                    ),
                                enabled = batchVisibleKeys.isNotEmpty() && !busy,
                                onClick = debouncedClick { toggleSelection(batchVisibleKeys) },
                                backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
                            )
                        } else if (page == MainTab.SCORES) {
                            MoreMenu(
                                buildList {
                                    add(localized(R.string.edit_mode) to { enterBatch() })
                                    if (saves.working != null && catalogState.charts.isNotEmpty()) {
                                        add(
                                            localized(
                                                if (scores.showUnplayed) R.string.hide_unplayed
                                                else R.string.show_unplayed
                                            ) to { scores.showUnplayed = !scores.showUnplayed }
                                        )
                                    }
                                }
                            )
                        } else if (page == MainTab.LOGS) {
                            MoreMenu(
                                listOf(
                                    localized(R.string.export_logs) to { exportLogs() },
                                    localized(R.string.clear_logs) to
                                        {
                                            if (logs.isNotEmpty())
                                                confirm(
                                                    localized(R.string.clear_logs),
                                                    localized(R.string.clear_logs_confirm),
                                                ) {
                                                    logs.clear()
                                                }
                                        },
                                )
                            )
                        }
                    },
                    topBarSearchState = if (page == MainTab.SCORES) searchState else null,
                    topBarBottomContent = {
                        if (page == MainTab.SCORES)
                            TopAppBarSearchBar(
                                query = query,
                                onQueryChange = { query = it },
                                expanded = searching,
                                onExpandedChange = {
                                    searching = it
                                    if (!it) query = ""
                                },
                                cancelText = stringResource(R.string.cancel),
                                label = stringResource(R.string.search_song),
                            )
                    },
                    hostPadding = shellPadding,
                    overlays = { PageOverlays(active && interactive) },
                ) { scope ->
                    when (page) {
                        MainTab.HOME ->
                            HomeContent(
                                scope,
                                states[pageIndex],
                                playedSongs,
                                onOpen,
                                onGames,
                                onMerge,
                                onBackups,
                            )
                        MainTab.SCORES ->
                            ScoreContent(
                                scope,
                                states[pageIndex],
                                resultsState,
                                searchState,
                                songs,
                                results,
                                onSong,
                            )
                        MainTab.LOGS -> LogContent(scope, states[pageIndex])
                        MainTab.SETTINGS -> SettingsContent(scope, states[pageIndex])
                    }
                }
            }
            FloatingNavigationBarScrim(Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun NavBar(selected: MainTab, visible: Boolean, onOpen: (MainTab) -> Unit) {
    FloatingNavigationBar(visible = visible, materialEffect = LocalCouiBlurEnabled.current) {
        MainTab.entries.forEach { tab ->
            FloatingNavigationBarItem(
                selected = tab == selected,
                onClick = debouncedClick { onOpen(tab) },
                icon = tab.icon,
                selectedIcon = tab.selectedIcon,
                label = stringResource(tab.label),
            )
        }
    }
}
