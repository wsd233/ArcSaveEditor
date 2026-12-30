package moe.wsd.arcsave.save

import java.io.File
import java.time.LocalDateTime
import java.util.UUID
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.home.logException
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.scores.exitBatch

internal fun EditorSession.temp(suffix: String) =
    File.createTempFile("arcaea-", suffix, activity.cacheDir)

internal fun EditorSession.backup(
    data: SaveDb.Data,
    source: String = saves.origin?.source ?: SaveFiles.IMPORT,
    limit: Int = saves.backupLimit,
) = SaveFiles.backup(saves.backupDir, data, source, LocalDateTime.now(), limit)

internal fun EditorSession.writeWorking(data: SaveDb.Data, origin: SaveDb.Origin? = saves.origin) {
    val temporary = File(activity.filesDir, "working-${UUID.randomUUID()}.st3")
    try {
        SaveDb.portable(temporary, data)
        SaveDb.setOrigin(temporary, origin)
        if (!temporary.renameTo(saves.workFile)) throw EditorException(R.string.save_file_failed)
    } finally {
        SaveFiles.discardTemp(temporary)
    }
}

internal fun EditorSession.baselineFile(origin: SaveDb.Origin): File {
    require(origin.hash.matches(Regex("[a-f0-9]{64}")))
    val digest = FileIO.sha256(origin.target)
    return File(activity.filesDir, "baseline-$digest-${origin.hash}.st3")
}

internal fun EditorSession.storeBaseline(
    data: SaveDb.Data,
    game: RootAccess.Target,
    hash: String,
    source: String = game.pkg,
): SaveDb.Origin {
    val origin = SaveDb.Origin(game.key(), hash, source)
    val dest = baselineFile(origin)
    if (!dest.exists()) {
        val temporary = File(activity.filesDir, "baseline-${UUID.randomUUID()}.tmp")
        try {
            SaveDb.portable(temporary, data)
            if (!temporary.renameTo(dest)) throw EditorException(R.string.save_file_failed)
        } finally {
            SaveFiles.discardTemp(temporary)
        }
    }
    writeWorking(data, origin)
    cleanBaselines(origin)
    return origin
}

private fun EditorSession.cleanBaselines(origin: SaveDb.Origin) {
    val keep = if (origin.game()) baselineFile(origin).name else null
    activity.filesDir
        .listFiles()
        ?.forEach {
            if (it.name.startsWith("baseline-") && it.name.endsWith(".st3") && it.name != keep)
                it.delete()
        }
}

// 和存档读写在同一队列中执行，避免删除下一次读取刚生成的基线。
internal fun EditorSession.cleanAfterLoad(origin: SaveDb.Origin, newest: File?, limit: Int) {
    cleanBaselines(origin)
    if (newest == null || limit == 0) return
    try {
        SaveFiles.trimBackups(saves.backupDir, limit, newest)
    } catch (e: Exception) {
        activity.runOnUiThread { logException(R.string.backup_cleanup_failed, e) }
    }
}

internal fun EditorSession.loadData(
    data: SaveDb.Data,
    source: String = SaveFiles.IMPORT,
    restored: Boolean = false,
    onDone: () -> Unit = {},
) {
    cancelPendingRead()
    val previousData = saves.working
    val gameKey = gameState.target.key()
    val restoreHash = if (restored) saves.restoreHash(gameKey) else null
    val origin =
        if (restoreHash != null) SaveDb.Origin(gameKey, restoreHash, source, true)
        else SaveDb.Origin("", "", source, restored)
    val limit = saves.backupLimit
    saves.invalidateWrite()
    job({
        // 先提交再按上限清理备份，以保留恢复来源
        val previousBackup = previousData?.let { backup(it, limit = 0) }
        writeWorking(data, origin)
        cleanAfterLoad(origin, previousBackup, limit)
        activity.runOnUiThread { scores.drafts.clear() }
    }) {
        saves.replace(data, origin)
        exitBatch()
        notifyResult(localized(R.string.save_loaded))
        onDone()
    }
}
