package moe.wsd.arcsave.save

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.games.RootGameStorage
import moe.wsd.arcsave.io.FileIO

internal class SaveState(context: Context, private val onDismissWrite: () -> Unit) {
    val workFile = File(context.filesDir, "working.st3")
    val backupDir = File(context.filesDir, "backups")
    var backupLimit by mutableIntStateOf(0)
    val exporter by lazy { SaveExporter(context.applicationContext) }
    var exportFolder by mutableStateOf<Uri?>(null)

    var working by mutableStateOf<SaveDb.Data?>(null)
        private set
    var origin by mutableStateOf<SaveDb.Origin?>(null)
        private set
    private val writeSession = WriteSession()
    private var writeDialog: WriteSession.Context? = null
    private var mergeTarget by mutableStateOf<MergeTarget?>(null)
    val mergeGame
        get() = mergeTarget?.game

    var readingGameKey by mutableStateOf<String?>(null)
        private set
    var readyGameKey by mutableStateOf<String?>(null)
        private set
    var installingGame by mutableStateOf(false)
        private set
    private var readJob: Job? = null

    fun canWrite(gameKey: String) =
        working != null &&
            readyGameKey == gameKey &&
            writeSession.isReady(gameKey) &&
            SaveDb.canWriteOrigin(origin, readyGameKey, gameKey)

    fun restoreHash(gameKey: String): String? = writeSession.readyHash(gameKey)

    fun replace(data: SaveDb.Data?, origin: SaveDb.Origin?) {
        working = data
        this.origin = origin
    }

    fun edit(data: SaveDb.Data) {
        invalidateWrite()
        working = data
    }

    fun setRootGranted(granted: Boolean) {
        writeSession.setRootGranted(granted)
        readJob?.cancel()
        clearReadState()
    }

    fun read(scope: CoroutineScope, gameKey: String, block: suspend (WriteSession.Read) -> Unit) {
        val token = writeSession.select(gameKey)
        readingGameKey = gameKey
        readJob = scope.launch { block(token) }
    }

    fun isReading(token: WriteSession.Read) = writeSession.isLoading(token)

    suspend fun publishRead(
        token: WriteSession.Read,
        hash: String,
        dispatcher: CoroutineDispatcher,
        install: (CoroutineScope.() -> Unit)? = null,
    ): Boolean {
        if (install == null) return writeSession.publish(token, hash) {}
        // 提交期间不再切换存档，文件操作不占用主线程或会话锁
        installingGame = true
        try {
            return withContext(dispatcher) { writeSession.publish(token, hash) { install() } }
        } finally {
            installingGame = false
        }
    }

    fun finishRead(gameKey: String, data: SaveDb.Data, origin: SaveDb.Origin) {
        readingGameKey = null
        replace(data, origin)
        readyGameKey = gameKey
    }

    fun cancelRead() {
        writeSession.invalidate()
        readJob?.cancel()
        clearReadState()
    }

    fun failRead(token: WriteSession.Read): Boolean {
        if (!writeSession.failRead(token)) return false
        clearReadState()
        return true
    }

    private fun clearReadState() {
        readJob = null
        readingGameKey = null
        readyGameKey = null
        clearMergeTarget()
        dismissWriteDialog()
    }

    fun selectMergeTarget(game: RootAccess.Target, hash: String) {
        mergeTarget = MergeTarget(game, hash)
    }

    fun clearMergeTarget() {
        mergeTarget = null
    }

    fun invalidateWrite() {
        writeSession.invalidateWrite()
    }

    fun openWrite(selectedKey: String, targetKey: String, merge: Boolean): WriteSession.Context? {
        val hash =
            if (merge) mergeTarget?.takeIf { it.game.key() == targetKey }?.hash
            else writeSession.readyHash(selectedKey)
        val context = writeSession.open(selectedKey, targetKey, hash, merge) ?: return null
        writeDialog = context
        return context
    }

    fun isWritePending(context: WriteSession.Context, selectedKey: String, targetKey: String?) =
        writeSession.isPending(context, selectedKey, targetKey)

    fun consumeWrite(
        context: WriteSession.Context,
        selectedKey: String,
        targetKey: String?,
    ): Boolean {
        if (!writeSession.consume(context, selectedKey, targetKey)) return false
        writeDialog = null
        return true
    }

    fun cancelWrite(context: WriteSession.Context? = writeDialog) {
        if (context == null) return
        writeSession.finish(context)
        if (writeDialog === context) writeDialog = null
    }

    fun revokePendingWrite() {
        writeSession.revoke()
        dismissWriteDialog()
    }

    private fun dismissWriteDialog() {
        if (writeDialog == null) return
        writeDialog = null
        onDismissWrite()
    }

    fun checkWrite(context: WriteSession.Context) = writeSession.check(context)

    fun <T> runWrite(context: WriteSession.Context, write: () -> T): T {
        try {
            return write()
        } catch (e: Exception) {
            // songlist 不匹配时可以沿用当前会话重试
            if (e !is CatalogMismatch && e !is WriteSession.Stale) writeSession.failWrite(context)
            throw context.writeFailure(e)
        } finally {
            writeSession.finish(context)
        }
    }

    fun snapshotForWrite(
        storage: RootGameStorage,
        context: WriteSession.Context,
        source: File,
    ): String {
        storage.snapshot(source)
        val hash = FileIO.sha256(source)
        writeSession.verifySource(context, hash)
        return hash
    }

    fun commitWrite(
        storage: RootGameStorage,
        context: WriteSession.Context,
        replacement: File,
        verificationFile: File,
    ): String {
        val expectedHash = storage.commit(writeSession, context, replacement)
        storage.snapshot(verificationFile)
        val hash = FileIO.sha256(verificationFile)
        if (hash != expectedHash) throw EditorException(R.string.write_verify_failed)
        writeSession.committed(context, hash)
        return hash
    }

    fun handleWriteError() {
        if (!writeSession.hasError()) return
        if (readingGameKey != null) readJob?.cancel()
        clearReadState()
    }

    fun destroy() {
        writeSession.destroy()
        readJob?.cancel()
    }

    private class MergeTarget(val game: RootAccess.Target, val hash: String)
}
