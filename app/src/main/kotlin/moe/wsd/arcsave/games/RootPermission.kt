package moe.wsd.arcsave.games

import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.Songlist
import moe.wsd.arcsave.errorMessage
import moe.wsd.arcsave.home.ConsoleCard
import moe.wsd.arcsave.home.log
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.merge.clearGameDestination
import moe.wsd.arcsave.save.GameRead
import moe.wsd.arcsave.save.readSelectedTarget
import moe.wsd.arcsave.ui.DialogButtons
import moe.wsd.arcsave.ui.close
import moe.wsd.arcsave.ui.openModal
import moe.wsd.arcsave.ui.problem

internal enum class RootRequest {
    ENABLE,
    STARTUP,
    RESUME,
}

internal suspend fun verifyRootPermission(): Result<Unit> =
    withContext(Dispatchers.IO) { runCatching { RootAccess.requestRoot() } }

internal fun EditorSession.setRootGranted(granted: Boolean) {
    gameState.pendingRequest = null
    saves.setRootGranted(granted)
    gameState.setRoot(granted)
    if (!granted) {
        catalogState.localIndex = Songlist()
        scores.showUnplayed = false
        clearGameDestination()
        if (dialogs.modal?.requiresRoot == true) {
            dialogs.modalVisible = false
            dialogs.modal = null
        }
    }
    catalogState.artwork.invalidate()
}

internal fun EditorSession.requestPermission(
    request: RootRequest = RootRequest.ENABLE,
    preserveWorking: Boolean = false,
) {
    if (busy || activity.isDestroyed) return
    gameState.pendingRequest = request
    // 连续切换时共用授权弹窗，以最后一次操作为准
    if (gameState.rootCheck?.isActive == true) return
    val initialSave = saves.working
    gameState.rootCheck =
        activity.lifecycleScope.launch {
            val result = verifyRootPermission()
            val pending = gameState.pendingRequest ?: return@launch
            gameState.pendingRequest = null
            if (gameState.hasVerifiedRoot && result.isSuccess) return@launch
            setRootGranted(result.isSuccess)
            if (pending == RootRequest.ENABLE) {
                if (result.isSuccess) notifyResult(localized(R.string.root_authorization_success))
                else
                    problem(
                        errorMessage(result.exceptionOrNull(), R.string.root_authorization_failed)
                    )
            }
            if (
                pending == RootRequest.STARTUP &&
                    result.isSuccess &&
                    gameState.hasSelectedGame &&
                    saves.working === initialSave &&
                    !scores.batchMode
            ) {
                val origin = saves.origin
                val mode =
                    when {
                        saves.working != null && (preserveWorking || origin?.fullRestore == true) ->
                            GameRead.REATTACH
                        saves.working != null && origin?.target == gameState.target.key() ->
                            GameRead.RESTORE
                        scores.drafts.isEmpty() -> GameRead.REFRESH
                        else -> return@launch
                    }
                readSelectedTarget(gameState.target, mode)
            }
        }
}

internal fun EditorSession.diagnosePath() {
    if (!gameState.canUseGames || !gameState.hasSelectedGame) return
    val game = gameState.target
    job({ runCatching { RootGameStorage.diagnose(game) } }) { result ->
        val error = result.exceptionOrNull()
        val denied = error is RootAccess.Denied
        if (denied) setRootGranted(false)
        val report = result.getOrNull()?.trim().orEmpty()
        log(localized(R.string.diagnostic_log, game.pkg))
        openModal(
            localized(R.string.diagnostic_results),
            requiresRoot = !denied,
            panel = {
                val output = report.ifEmpty { errorMessage(error) }
                ConsoleCard(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    AnnotatedString(output),
                    scrollable = true,
                )
            },
        ) { id ->
            DialogButtons(null, localized(R.string.close), null) { close(id) {} }
        }
    }
}

internal fun EditorSession.access(game: RootAccess.Target): RootGameStorage {
    if (!gameState.canUseGames) throw EditorException(R.string.root_required)
    if (!gameState.contains(game))
        throw EditorException(R.string.add_game_first)
    return RootGameStorage(game)
}
