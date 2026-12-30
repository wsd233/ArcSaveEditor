package moe.wsd.arcsave.save

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.home.log
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.io.StorageException
import moe.wsd.arcsave.io.StorageException.Reason
import moe.wsd.arcsave.merge.MergeDestination
import moe.wsd.arcsave.ui.*

@Composable
private fun EditorSession.WriteTarget(
    game: RootAccess.Target,
    force: Boolean,
    fullRestore: Boolean,
    changeForce: ((Boolean) -> Unit)? = null,
) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)
    ) {
        Card(Modifier.fillMaxWidth()) {
            CardListGroup {
                item {
                    BasicComponent(startAction = { GameIcon(game) }) {
                        Text(
                            gameLabel(game),
                            style = COUITheme.textStyles.headlineXS,
                            color = COUITheme.colorScheme.labelPrimary,
                        )
                        Text(
                            gameSubtitle(game),
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.labelSecondary,
                        )
                    }
                }
                if (changeForce != null) {
                    item {
                        PageSwitch(
                            title = localized(R.string.force_write),
                            checked = force,
                            onCheckedChange = changeForce,
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        if (fullRestore) {
            Text(
                localized(R.string.write_restore_warning),
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.error,
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            localized(
                if (force && changeForce == null) R.string.force_write_prompt
                else R.string.write_prompt
            ),
            style = COUITheme.textStyles.bodyM,
            color = COUITheme.colorScheme.labelPrimary,
        )
    }
}

private fun EditorSession.writeTargetKey(merge: Boolean): String? =
    if (!merge) gameState.target.key()
    else saves.mergeGame?.takeIf { mergeState.destination == MergeDestination.GAME }?.key()

internal fun EditorSession.confirmGameWrite(
    game: RootAccess.Target,
    data: SaveDb.Data,
    title: String,
    summary: String? = null,
    merge: Boolean = false,
) {
    val context =
        if (
            foreground &&
                canWriteWorking &&
                writeTargetKey(merge) == game.key() &&
                gameState.contains(game)
        )
            saves.openWrite(gameState.target.key(), game.key(), merge)
        else null
    if (context == null) {
        problem(localized(R.string.write_context_changed))
        return
    }
    val request =
        WriteRequest(
            game,
            data,
            context,
            fullRestore = !merge && saves.origin?.fullRestore == true,
        )
    var force by mutableStateOf(false)
    openModal(
        title,
        summary,
        requiresRoot = true,
        panel = { WriteTarget(game, force, request.fullRestore) { force = it } },
    ) { id ->
        WriteButtons(id, context, R.string.ok) { confirmAgain(request, force) }
    }
}

private class WriteRequest(
    val game: RootAccess.Target,
    val data: SaveDb.Data,
    val context: WriteSession.Context,
    val fullRestore: Boolean,
)

private fun EditorSession.isWriteValid(request: WriteRequest): Boolean {
    val context = request.context
    return foreground &&
        !activity.isDestroyed &&
        !activity.isFinishing &&
        canWriteWorking &&
        gameState.contains(request.game) &&
        saves.isWritePending(context, gameState.target.key(), writeTargetKey(context.merge))
}

private fun EditorSession.rejectWrite(context: WriteSession.Context) {
    saves.cancelWrite(context)
    if (foreground && !activity.isDestroyed && !activity.isFinishing)
        problem(localized(R.string.write_context_changed))
}

@Composable
private fun EditorSession.WriteButtons(
    id: Long,
    context: WriteSession.Context,
    action: Int,
    confirm: () -> Unit,
) {
    DialogButtons(
        localized(R.string.cancel),
        localized(action),
        { close(id) { saves.cancelWrite(context) } },
    ) {
        close(id, confirm)
    }
}

private fun EditorSession.confirmAgain(request: WriteRequest, force: Boolean) {
    if (!isWriteValid(request)) {
        rejectWrite(request.context)
        return
    }
    val question = if (force) R.string.force_write_confirm else R.string.write_again
    val action = if (force) R.string.force_write else R.string.write_to_game
    openModal(
        localized(question),
        requiresRoot = true,
        panel = { WriteTarget(request.game, force, request.fullRestore) },
    ) { id ->
        WriteButtons(id, request.context, action) { acceptWrite(request, force) }
    }
}

private fun EditorSession.acceptWrite(request: WriteRequest, force: Boolean) {
    val context = request.context
    if (
        !isWriteValid(request) ||
            !saves.consumeWrite(context, gameState.target.key(), writeTargetKey(context.merge))
    ) {
        rejectWrite(context)
        return
    }
    submitWrite(request.data, request.game, context, force)
}

internal fun EditorSession.writeCurrentGame() {
    if (!canWriteWorking) return
    val data = saves.working ?: return
    confirmGameWrite(gameState.target, data, localized(R.string.write_to_game))
}

private fun EditorSession.checkWriteAccess(context: WriteSession.Context) {
    if (!gameState.canUseGames || !foreground || activity.isFinishing || activity.isDestroyed)
        throw WriteSession.Stale()
    saves.checkWrite(context)
}

private data class GameDeltaResult(
    val hash: String,
    val data: SaveDb.Data,
    val added: Int,
    val updated: Int,
    val deleted: Int,
) {
    val changed
        get() = added + updated + deleted > 0
}

internal class CatalogMismatch : EditorException(R.string.write_songlist_mismatch)

internal fun WriteSession.Context.writeFailure(error: Exception): Exception {
    val message =
        when (stage()) {
            WriteSession.Stage.COMMITTING -> {
                // 提交许可发出后，仍可能在替换前被游戏状态或存档校验拦截
                when ((error as? StorageException)?.reason) {
                    Reason.GAME_RUNNING,
                    Reason.GAME_STATE_UNKNOWN,
                    Reason.PENDING_JOURNAL,
                    Reason.SAVE_CHANGED,
                    Reason.SAVE_INACCESSIBLE -> return error
                    else -> R.string.write_result_unknown
                }
            }
            WriteSession.Stage.REPLACED -> R.string.write_replaced_unverified
            WriteSession.Stage.VERIFIED -> R.string.write_sync_failed
            else -> return error
        }
    return EditorException(message).apply { initCause(error) }
}

private fun planGameWrite(
    target: String,
    hash: String,
    origin: SaveDb.Origin?,
    desired: SaveDb.Data,
    original: SaveDb.Data,
    readBaseline: (SaveDb.Origin) -> SaveDb.Data?,
): SaveDelta {
    if (origin != null && origin.game() && origin.target != target)
        throw EditorException(R.string.write_context_changed)
    val baseline =
        when {
            // 以已校验的游戏快照为基线，恢复时也删除备份中不存在的成绩。
            origin?.fullRestore == true -> {
                if (origin.game() && origin.hash != hash)
                    throw EditorException(R.string.reload_before_merge)
                original
            }
            origin == null || !origin.game() -> null
            else ->
                readBaseline(origin)
                    ?: if (origin.hash == hash) original
                    else throw EditorException(R.string.reload_before_merge)
        }
    return SaveDelta.plan(baseline, desired, original)
}

private fun EditorSession.applyGameDelta(
    desired: SaveDb.Data,
    game: RootAccess.Target,
    origin: SaveDb.Origin?,
    force: Boolean,
    context: WriteSession.Context,
): GameDeltaResult {
    val storage = access(game)
    val source = temp(".db")
    val replacement = temp(".db")
    val verificationFile = temp(".db")
    try {
        val sourceHash = saves.snapshotForWrite(storage, context, source)
        val original = SaveDb.read(source)
        val plan = planGameWrite(game.key(), sourceHash, origin, desired, original) {
            val file = baselineFile(it)
            if (file.exists()) SaveDb.read(file) else null
        }
        if (plan.added > 0 && !force) {
            val charts = catalog.index(game, true).charts
            val missing = plan.missingCharts(charts)
            if (missing.isNotEmpty()) {
                val header =
                    localized(
                        if (charts.isEmpty()) R.string.write_empty_songlist_log
                        else R.string.write_missing_log,
                        game.key(),
                        missing.size,
                    )
                val details =
                    missing.joinToString("\n") { row ->
                        val song = row.song.replace('\n', ' ').replace('\r', ' ')
                        "$song  ${row.difficultyName()} (${row.difficulty})"
                    }
                activity.runOnUiThread { log("$header\n$details") }
                throw CatalogMismatch()
            }
        }
        val finalHash: String
        val finalData: SaveDb.Data
        if (plan.changes.isEmpty()) {
            finalHash = sourceHash
            finalData = original
        } else {
            checkWriteAccess(context)
            backup(original, game.pkg)
            FileIO.copy(source, replacement, SaveDb.MAX_FILE)
            finalData = SaveDb.applyDelta(replacement, plan)
            checkWriteAccess(context)
            finalHash = saves.commitWrite(storage, context, replacement, verificationFile)
        }
        return GameDeltaResult(finalHash, finalData, plan.added, plan.updated, plan.deleted)
    } finally {
        SaveFiles.discardTemp(source)
        SaveFiles.discardTemp(replacement)
        SaveFiles.discardTemp(verificationFile)
    }
}

private fun EditorSession.submitWrite(
    data: SaveDb.Data,
    game: RootAccess.Target,
    context: WriteSession.Context,
    force: Boolean,
) {
    if (!canWriteWorking || (!context.merge && saves.working !== data)) {
        saves.cancelWrite(context)
        problem(localized(R.string.write_context_changed))
        return
    }
    val current = saves.working
    val origin = saves.origin
    val mergingCurrentGame =
        context.merge &&
            context.writesCurrentGame() &&
            origin?.target == context.targetKey &&
            current != null
    job({
        saves.runWrite(context) {
            checkWriteAccess(context)
            // 合并结果只新增或更新成绩
            val result =
                applyGameDelta(data, game, if (context.merge) null else origin, force, context)
            val nextOrigin =
                when {
                    !context.merge ->
                        storeBaseline(
                            result.data,
                            game,
                            result.hash,
                            origin?.source ?: SaveFiles.IMPORT,
                        )
                    mergingCurrentGame && result.hash != context.originalHash -> {
                        if (
                            refreshPlan(
                                requireNotNull(origin),
                                requireNotNull(current),
                                result.data,
                            ) == SaveDb.Refresh.BACKUP_EDITS
                        ) {
                            backup(current, origin.source)
                        }
                        storeBaseline(result.data, game, result.hash, SaveFiles.MERGE)
                    }
                    else -> null
                }
            result to nextOrigin
        }
    }) { (result, nextOrigin) ->
        if (nextOrigin != null) {
            saves.replace(result.data, nextOrigin)
        }
        if (context.merge) {
            saves.clearMergeTarget()
            notifyResult(
                localized(R.string.merge_game_done, gameLabel(game), result.added, result.updated)
            )
        } else {
            notifyResult(
                if (!result.changed) localized(R.string.write_no_changes)
                else
                    localized(
                        R.string.write_delta_result,
                        result.added,
                        result.updated,
                        result.deleted,
                    )
            )
        }
    }
}
