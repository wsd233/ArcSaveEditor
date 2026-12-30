package moe.wsd.arcsave.merge

import androidx.compose.foundation.lazy.items
import java.io.File
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.home.log
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.save.*
import moe.wsd.arcsave.scores.SaveModel
import moe.wsd.arcsave.ui.*

internal fun EditorSession.selectWorkingSource(isFirst: Boolean, data: SaveDb.Data) {
    val source =
        MergeSource(
            localized(R.string.current_save),
            data,
            catalogState.localIndex.labels.takeIf { catalogState.useLocal },
            gameState.target.takeIf { catalogState.useLocal },
        )
    selectSource(isFirst, source)
}

private fun <T> EditorSession.withMergeSnapshot(
    game: RootAccess.Target,
    read: (File, SaveDb.Data) -> T,
): T {
    val file = temp(".db")
    try {
        access(game).snapshot(file)
        return read(file, SaveDb.read(file))
    } finally {
        SaveFiles.discardTemp(file)
    }
}

internal fun EditorSession.loadGameSource(game: RootAccess.Target, isFirst: Boolean) {
    if (!gameState.canUseGames) return
    job({
        withMergeSnapshot(game) { _, data ->
            val label = gameLabel(game) + "\n" + gameSubtitle(game)
            MergeSource(label, data, catalog.index(game, true).labels, game)
        }
    }) { source ->
        selectSource(isFirst, source)
    }
}

internal fun EditorSession.selectSource(isFirst: Boolean, source: MergeSource) {
    saves.invalidateWrite()
    if (isFirst) mergeState.sourceA = source else mergeState.sourceB = source
    mergeState.choices.clear()
    mergeState.sourceSelected = true
    log(quantity(R.plurals.merge_source_loaded, source.data.rows.size, source.label))
}

internal fun EditorSession.clearGameDestination() {
    saves.clearMergeTarget()
    if (mergeState.destination == MergeDestination.GAME)
        mergeState.destination = MergeDestination.EDITOR
}

internal fun EditorSession.chooseMergeTarget() {
    if (!canWriteWorking) return
    val games = gameState.registered
    openModal(
        localized(R.string.merge_choose_game),
        requiresRoot = true,
        panel = { id ->
            PageColumn {
                items(games, key = { it.key() }) { game ->
                    PageArrow(
                        title = gameLabel(game),
                        summary = gameSubtitle(game),
                        startAction = { GameIcon(game) },
                        enabled = !busy,
                    ) {
                        close(id) { loadMergeTarget(game) }
                    }
                }
            }
        },
    ) { id ->
        DialogButtons(null, localized(R.string.cancel), null) { close(id) {} }
    }
}

internal fun EditorSession.performMerge(onEditorResult: () -> Unit) {
    if (busy) return
    val first = mergeState.sourceA?.data ?: return
    val second = mergeState.sourceB?.data ?: return
    if (first.schemaVersion != second.schemaVersion) {
        problem(localized(R.string.save_schema_mismatch))
        return
    }
    val mode = mergeState.mode
    val choices = if (mode == MergeMode.MANUAL) mergeState.choices.toMap() else null
    val destination = mergeState.destination
    job({ SaveModel.merge(first.rows, second.rows, mode.policy, choices) }) { result ->
        if (destination != mergeState.destination) return@job
        val merged = SaveDb.Data(result.rows, first.schemaVersion)
        val resultSummary =
            quantity(
                R.plurals.merge_confirm_count,
                result.rows.size,
                quantity(R.plurals.merge_conflict_count, result.conflicts),
            )
        when (destination) {
            MergeDestination.EDITOR ->
                confirm(
                    localized(R.string.merge_action_editor),
                    resultSummary + "\n" + localized(R.string.merge_confirm_editor),
                ) {
                    loadData(merged, SaveFiles.MERGE, onDone = onEditorResult)
                }
            MergeDestination.FILE ->
                confirm(localized(R.string.merge_action_file), resultSummary) {
                    requestSaveExport(merged)
                }
            MergeDestination.GAME -> {
                confirmGameWrite(
                    saves.mergeGame ?: return@job,
                    merged,
                    localized(R.string.merge_action_game),
                    resultSummary,
                    merge = true,
                )
            }
        }
    }
}

private fun EditorSession.loadMergeTarget(game: RootAccess.Target) {
    if (!canWriteWorking) return
    saves.invalidateWrite()
    saves.clearMergeTarget()
    job({ withMergeSnapshot(game) { file, _ -> FileIO.sha256(file) } }) { hash ->
        if (!canWriteWorking || mergeState.destination != MergeDestination.GAME) return@job
        if (!gameState.contains(game)) return@job
        saves.selectMergeTarget(game, hash)
    }
}
