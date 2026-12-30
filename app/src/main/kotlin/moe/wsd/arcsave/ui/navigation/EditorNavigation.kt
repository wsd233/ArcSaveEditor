package moe.wsd.arcsave.ui.navigation

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import io.github.suqi8.coui.kmp.nav.core.*
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.merge.MergePage
import moe.wsd.arcsave.merge.MergeReviewPage
import moe.wsd.arcsave.merge.MergeSourcePage
import moe.wsd.arcsave.merge.MergeSummary
import moe.wsd.arcsave.merge.rememberSummary
import moe.wsd.arcsave.save.*
import moe.wsd.arcsave.scores.*
import moe.wsd.arcsave.ui.MessageScaffold
import moe.wsd.arcsave.ui.PageOverlays

@Composable
internal fun EditorSession.EditorNavigation() {
    val stack = rememberNavBackStack<Route>(Route.Main())
    val tabState =
        rememberSaveable(
            stateSaver =
                Saver<MainTab, Int>(
                    save = { it.ordinal },
                    restore = { MainTab.entries.getOrNull(it) },
                )
        ) {
            mutableStateOf(MainTab.HOME)
        }
    val routeCounter = rememberSaveable { mutableLongStateOf(0L) }
    val scope = rememberCoroutineScope()
    val navigator = remember(this, stack, tabState, routeCounter, scope) {
        EditorNavigator(this, stack, tabState, routeCounter, scope)
    }
    LaunchedEffect(gameState.hasVerifiedRoot, gameState.rootCheckPending, busy) {
        navigator.closeGamesIfUnauthorized()
    }
    LaunchedEffect(mergeState.sourceSelected, busy) { navigator.finishMergeSource() }
    val mergeSummary = mergeState.rememberSummary()
    // 切换到曲目详情时保留分组，返回列表时不再重新排序
    val played = rememberPlayedSongs()
    val songs = rememberSongs(played)
    MessageScaffold(navigator.currentRoute is Route.Main) {
        NavDisplay(
            backStack = stack,
            onBack = navigator::onSystemBack,
            transition = NavTransitions.COUIDefault,
        ) {
            mainEntries(this, navigator, played, songs)
            gameEntries(this, navigator)
            mergeEntries(this, navigator, mergeSummary)
        }
    }
}

private fun EditorSession.mainEntries(
    entries: NavEntryBuilder,
    navigator: EditorNavigator,
    played: PlayedSongs?,
    songs: List<SongGroup>?,
) {
    entries.entry<Route.Main> { route ->
        MainTabs(
            selectedTab = navigator.selectedTab,
            playedSongs = played?.size,
            songs = songs,
            onOpen = navigator::selectTab,
            onSong = navigator::openSong,
            onGames = navigator::openGames,
            onMerge = navigator::openMerge,
            onBackups = navigator::openBackups,
            active = navigator.currentRoute == route,
        )
    }
    entries.entry<Route.Song> { route ->
        SongPage(
            route.songId,
            played?.let { it[route.songId].orEmpty() },
            onBack = navigator::back,
            active = navigator.currentRoute == route,
        )
    }
    entries.entry<Route.Backups> { route ->
        val active = navigator.currentRoute == route
        BackupsPage(
            directory = saves.backupDir,
            active = active,
            busy = busy,
            modalVisible = dialogs.modalVisible,
            canCreate = saves.working != null,
            onBack = navigator::back,
            onCreate = ::createBackup,
            onRestore = { name ->
                restoreBackup(name) { navigator.backIfCurrent(route) }
            },
            onExport = ::exportBackups,
            onPickerUnavailable = ::pickerUnavailable,
            onDelete = ::deleteBackups,
            overlays = { PageOverlays(active) },
        )
    }
}

private fun EditorSession.gameEntries(entries: NavEntryBuilder, navigator: EditorNavigator) {
    entries.entry<Route.Games> { route ->
        if (gameState.hasVerifiedRoot)
            GameSelectionPage(
                onSelect = { game -> navigator.selectGame(route, game) },
                onAdd = { navigator.openAddGame(route) },
                onBack = navigator::back,
                active = navigator.currentRoute == route,
            )
    }
    entries.entry<Route.AddGame> { route ->
        if (gameState.hasVerifiedRoot)
            AddGamePage(
                onAdd = { game, label -> navigator.addGame(route, game, label) },
                onBack = navigator::back,
                active = navigator.currentRoute == route,
            )
    }
}

private fun EditorSession.mergeEntries(
    entries: NavEntryBuilder,
    navigator: EditorNavigator,
    mergeSummary: MergeSummary?,
) {
    entries.entry<Route.Merge> { route ->
        MergePage(
            summary = mergeSummary,
            onSource = { isFirst -> navigator.openMergeSource(route, isFirst) },
            onReview = { manual -> navigator.openMergeReview(route, manual) },
            onBack = navigator::back,
            active = navigator.currentRoute == route,
            onEditorResult = { navigator.finishMerge(route) },
        )
    }
    entries.entry<Route.MergeReview> { route ->
        val first = mergeState.sourceA
        val second = mergeState.sourceB
        if (first != null && second != null) {
            MergeReviewPage(
                first = first,
                second = second,
                changes = mergeSummary?.conflicts,
                manual = route.manual,
                onBack = navigator::back,
                active = navigator.currentRoute == route,
            )
        } else {
            LaunchedEffect(route, busy) {
                if (!busy) navigator.backIfCurrent(route)
            }
        }
    }
    entries.entry<Route.MergeSource> { route ->
        MergeSourcePage(
            isFirst = route.slotA,
            onBack = navigator::back,
            active = navigator.currentRoute == route,
        )
    }
}
