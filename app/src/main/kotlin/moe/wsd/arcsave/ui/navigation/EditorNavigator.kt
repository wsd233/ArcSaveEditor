package moe.wsd.arcsave.ui.navigation

import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateList
import io.github.suqi8.coui.kmp.nav.core.NavKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.save.cancelPendingRead
import moe.wsd.arcsave.save.readSelectedTarget
import moe.wsd.arcsave.scores.exitBatch
import moe.wsd.arcsave.ui.close
import moe.wsd.arcsave.ui.confirm

internal class EditorNavigator(
    private val session: EditorSession,
    private val stack: SnapshotStateList<NavKey>,
    tab: MutableState<MainTab>,
    counter: MutableLongState,
    private val scope: CoroutineScope,
) {
    val currentRoute
        get() = stack.lastOrNull()

    var selectedTab by tab
        private set
    private var routeCounter by counter
    private var verifyingGameAccess = false

    private fun nextRouteId(): Long {
        routeCounter = maxOf(routeCounter, stack.maxOfOrNull { (it as Route).serial } ?: 0) + 1
        return routeCounter
    }

    fun onSystemBack() {
        if (session.dialogs.modalVisible) {
            session.dialogs.modal?.let { session.close(it.id) {} }
        } else back()
    }

    fun backIfCurrent(route: Route) {
        if (currentRoute == route) back()
    }

    fun back() {
        if (session.saves.installingGame) return
        if (session.saves.readingGameKey != null && currentRoute is Route.Games) {
            session.saves.cancelRead()
        }
        if (session.busy || stack.size <= 1) return
        val route = currentRoute
        if (route is Route.Song && session.scores.drafts.values.any { it.dirty }) {
            if (!session.dialogs.modalVisible)
                session.confirm(
                    session.localized(R.string.unsaved_changes),
                    session.localized(R.string.discard_changes_confirm),
                ) {
                    session.scores.drafts.clear()
                    stack.removeLastOrNull()
                }
        } else {
            if (route is Route.Song) session.scores.drafts.clear()
            if (route is Route.Merge) resetMerge()
            stack.removeLastOrNull()
        }
    }

    fun selectTab(tab: MainTab) {
        if (session.dialogs.modalVisible || selectedTab == tab) return
        session.exitBatch()
        selectedTab = tab
    }

    fun openSong(songId: String) {
        val now = SystemClock.elapsedRealtime()
        if (
            session.busy ||
                session.dialogs.modalVisible ||
                selectedTab != MainTab.SCORES ||
                currentRoute !is Route.Main ||
                now - session.scores.lastSongClick < 250
        )
            return
        session.cancelPendingRead()
        session.scores.lastSongClick = now
        session.scores.drafts.clear()
        stack.add(Route.Song(songId, nextRouteId()))
    }

    fun openGames() {
        if (session.busy || verifyingGameAccess || !session.gameState.canUseGames) return
        if (currentRoute !is Route.Main) return
        verifyingGameAccess = true
        scope.launch {
            try {
                val granted = verifyRootPermission().isSuccess
                if (!granted) session.setRootGranted(false)
                else if (
                    session.gameState.canUseGames &&
                        !session.busy &&
                        !session.dialogs.modalVisible &&
                        selectedTab == MainTab.HOME &&
                        currentRoute is Route.Main
                )
                    stack.add(Route.Games(nextRouteId()))
            } finally {
                verifyingGameAccess = false
            }
        }
    }

    fun closeGamesIfUnauthorized() {
        if (session.busy || session.gameState.rootCheckPending || session.gameState.hasVerifiedRoot)
            return
        while (currentRoute is Route.AddGame || currentRoute is Route.Games) {
            stack.removeLastOrNull()
        }
    }

    fun openAddGame(route: Route.Games) {
        if (session.gameState.canUseGames && !session.busy && currentRoute == route)
            stack.add(Route.AddGame(nextRouteId()))
    }

    fun addGame(route: Route.AddGame, game: RootAccess.Target, label: String) {
        if (!session.gameState.canUseGames || session.busy || currentRoute != route) return
        session.registerGame(game, label)
        back()
        (currentRoute as? Route.Games)?.let { selectGame(it, game) }
    }

    fun selectGame(route: Route.Games, game: RootAccess.Target) {
        if (currentRoute != route) return
        session.readSelectedTarget(game) {
            if (currentRoute == route) stack.removeLastOrNull()
        }
    }

    fun openBackups() {
        if (!session.busy && currentRoute is Route.Main)
            stack.add(Route.Backups(nextRouteId()))
    }

    fun openMerge() {
        if (!session.busy && currentRoute is Route.Main) {
            resetMerge()
            stack.add(Route.Merge(nextRouteId()))
        }
    }

    fun openMergeSource(route: Route.Merge, isFirst: Boolean) {
        if (!session.busy && currentRoute == route)
            stack.add(Route.MergeSource(isFirst, nextRouteId()))
    }

    fun finishMergeSource() {
        if (session.busy || !session.mergeState.sourceSelected) return
        session.mergeState.sourceSelected = false
        if (currentRoute is Route.MergeSource) stack.removeLastOrNull()
    }

    fun openMergeReview(route: Route.Merge, manual: Boolean) {
        if (!session.busy && currentRoute == route)
            stack.add(Route.MergeReview(manual, nextRouteId()))
    }

    fun finishMerge(route: Route.Merge) {
        if (currentRoute != route) return
        resetMerge(invalidateWrite = false)
        stack.removeLastOrNull()
        selectedTab = MainTab.SCORES
    }

    private fun resetMerge(invalidateWrite: Boolean = true) {
        if (invalidateWrite) session.saves.invalidateWrite()
        session.saves.clearMergeTarget()
        session.mergeState.reset()
    }
}
