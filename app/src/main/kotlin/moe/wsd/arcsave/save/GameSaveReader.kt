package moe.wsd.arcsave.save

import androidx.lifecycle.lifecycleScope
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.Songlist
import moe.wsd.arcsave.errorMessage
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.scores.exitBatch
import moe.wsd.arcsave.ui.problem

internal fun EditorSession.readGame() {
    if (!gameState.canUseGames || !gameState.hasSelectedGame || busy) return
    readSelectedTarget(gameState.target, GameRead.REFRESH)
}

internal fun EditorSession.cancelPendingRead() {
    if (gameState.pendingRequest == RootRequest.STARTUP)
        gameState.pendingRequest = RootRequest.RESUME
    if (saves.readingGameKey != null) saves.cancelRead()
}

internal fun EditorSession.refreshPlan(
    origin: SaveDb.Origin,
    previousData: SaveDb.Data,
    game: SaveDb.Data,
): SaveDb.Refresh {
    val baseline =
        try {
            SaveDb.read(baselineFile(origin))
        } catch (_: IOException) {
            null
        }
    return SaveDb.refresh(baseline, previousData, game)
}

internal enum class GameRead {
    SELECT,
    REFRESH,
    RESTORE,
    REATTACH,
}

private data class LoadedGame(
    val data: SaveDb.Data,
    val index: Songlist,
    val origin: SaveDb.Origin,
    val install: Boolean,
    val backup: Boolean,
    val hash: String = origin.hash,
)

private class GameReadRequest(
    val game: RootAccess.Target,
    val mode: GameRead,
    val previousData: SaveDb.Data?,
    val previousOrigin: SaveDb.Origin?,
    filesDir: File,
    backupDir: File,
) {
    private val id = UUID.randomUUID()
    val workFile = File(filesDir, "working-$id.st3")
    val baselineFile = File(filesDir, "baseline-$id.tmp")
    val backupFile = File(backupDir, "backup-$id.tmp")
    val previousSource = previousOrigin?.source ?: SaveFiles.IMPORT
    var savedBackup: File? = null

    suspend fun discard() {
        withContext(NonCancellable + Dispatchers.IO) {
            for (file in listOf(workFile, baselineFile, backupFile)) SaveFiles.discardTemp(file)
        }
    }
}

private suspend fun EditorSession.prepareGame(request: GameReadRequest): LoadedGame? =
    withContext(tasks.dispatcher) {
        val snapshot = temp(".db")
        try {
            access(request.game).snapshot(snapshot)
            val data = SaveDb.read(snapshot)
            val hash = FileIO.sha256(snapshot)
            ensureActive()
            prepareSnapshot(request, data, hash)
        } finally {
            SaveFiles.discardTemp(snapshot)
        }
    }

private suspend fun EditorSession.prepareSnapshot(
    request: GameReadRequest,
    data: SaveDb.Data,
    hash: String,
): LoadedGame? {
    val game = request.game
    val previousData = request.previousData
    val previousOrigin = request.previousOrigin
    val unchanged = previousOrigin?.target == game.key() && previousOrigin.hash == hash
    if (request.mode == GameRead.REATTACH) {
        // 重建时仅核对游戏基线，独立导入的工作存档保留原来源
        if (previousData == null || previousOrigin == null || previousOrigin.game() && !unchanged)
            return null
        return LoadedGame(
            previousData,
            catalog.index(game, true),
            previousOrigin,
            install = false,
            backup = false,
            hash = hash,
        )
    }
    val restoring = request.mode == GameRead.RESTORE
    if (request.mode == GameRead.REFRESH || (restoring && !unchanged))
        catalog.invalidateJackets(game)
    val index = catalog.index(game, true)
    currentCoroutineContext().ensureActive()
    if (restoring && unchanged)
        return LoadedGame(
            requireNotNull(previousData),
            index,
            requireNotNull(previousOrigin),
            install = false,
            backup = false,
        )

    val plan =
        if (restoring)
            refreshPlan(requireNotNull(previousOrigin), requireNotNull(previousData), data)
        else SaveDb.Refresh.BACKUP_EDITS
    val keepEdits = plan == SaveDb.Refresh.KEEP_EDITS
    val backupPrevious = previousData != null && plan == SaveDb.Refresh.BACKUP_EDITS
    val nextData = if (keepEdits) requireNotNull(previousData) else data
    val source = if (keepEdits) request.previousSource else game.pkg
    val origin = SaveDb.Origin(game.key(), hash, source)
    if (backupPrevious) SaveDb.portable(request.backupFile, previousData)
    currentCoroutineContext().ensureActive()
    SaveDb.portable(request.baselineFile, data)
    SaveDb.portable(request.workFile, nextData)
    SaveDb.setOrigin(request.workFile, origin)
    return LoadedGame(nextData, index, origin, install = true, backup = backupPrevious)
}

private suspend fun EditorSession.publishGame(
    token: WriteSession.Read,
    request: GameReadRequest,
    loaded: LoadedGame,
): Boolean {
    if (!loaded.install) return saves.publishRead(token, loaded.hash, tasks.dispatcher)
    return saves.publishRead(token, loaded.hash, tasks.dispatcher) {
        installGame(request, loaded, this)
    }
}

private fun EditorSession.installGame(
    request: GameReadRequest,
    loaded: LoadedGame,
    scope: CoroutineScope,
) {
    if (loaded.backup)
        request.savedBackup =
            SaveFiles.publishBackup(
                saves.backupDir,
                request.backupFile,
                request.previousSource,
                LocalDateTime.now(),
            )
    scope.ensureActive()
    val destination = baselineFile(loaded.origin)
    if (!destination.exists() && !request.baselineFile.renameTo(destination))
        throw EditorException(R.string.save_file_failed)
    scope.ensureActive()
    if (!request.workFile.renameTo(saves.workFile)) throw EditorException(R.string.save_file_failed)
}

private fun EditorSession.applyLoadedGame(
    request: GameReadRequest,
    loaded: LoadedGame,
    onDone: () -> Unit,
) {
    val (data, index, origin) = loaded
    val game = request.game
    adoptTarget(game, index)
    saves.finishRead(game.key(), data, origin)
    if (request.mode == GameRead.REATTACH) return
    if (loaded.install) scores.drafts.clear()
    exitBatch()
    val savedBackup = request.savedBackup
    val limit = saves.backupLimit
    tasks.executor.execute { cleanAfterLoad(origin, savedBackup, limit) }
    onDone()
    if (request.mode != GameRead.RESTORE)
        notifyResult(quantity(R.plurals.game_scores_loaded, data.rows.size, gameLabel(game)))
}

internal fun EditorSession.readSelectedTarget(
    game: RootAccess.Target,
    mode: GameRead = GameRead.SELECT,
    onDone: () -> Unit = {},
) {
    if (!gameState.canUseGames || busy || !gameState.contains(game)) return
    saves.cancelRead()
    val request =
        GameReadRequest(game, mode, saves.working, saves.origin, activity.filesDir, saves.backupDir)
    saves.read(activity.lifecycleScope, game.key()) { token ->
        try {
            val loaded = prepareGame(request)
            if (!saves.isReading(token)) return@read
            if (
                loaded == null ||
                    !gameState.canUseGames ||
                    saves.working !== request.previousData ||
                    !gameState.contains(game)
            ) {
                saves.cancelRead()
                return@read
            }
            if (publishGame(token, request, loaded)) applyLoadedGame(request, loaded, onDone)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (!saves.failRead(token)) return@read
            if (e is RootAccess.Denied) setRootGranted(false)
            problem(errorMessage(e, R.string.game_read_failed))
        } finally {
            request.discard()
        }
    }
}
