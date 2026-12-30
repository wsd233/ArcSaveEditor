package moe.wsd.arcsave.save

import android.net.Uri
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.errorMessage
import moe.wsd.arcsave.home.logException
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.save.SaveFiles.BackupLimitInput
import moe.wsd.arcsave.ui.*

internal fun EditorSession.createBackup(after: () -> Unit) {
    val data = saves.working ?: return
    job({ backup(data) }) {
        after()
        notifyResult(localized(R.string.backup_saved))
    }
}

internal fun EditorSession.restoreBackup(name: String, after: () -> Unit) {
    job({
        val file = SaveFiles.backupFile(saves.backupDir, name)
        SaveDb.read(file) to SaveFiles.backupSource(file)
    }) { (data, source) ->
        confirm(
            localized(R.string.backup_restore_title),
            localized(R.string.backup_restore_confirm, data.rows.size),
        ) {
            loadData(data, source, restored = true, onDone = after)
        }
    }
}

internal fun exportBackupDocument(
    directory: File,
    names: List<String>,
    cache: File,
    document: SaveFiles.Document,
    discard: () -> Unit,
) {
    document.read().use { if (it.read() != -1) throw SaveFiles.Occupied() }
    try {
        val staged = File.createTempFile("backup-export-", ".tmp", cache)
        try {
            // 先生成完整备份，避免中途失败时留下缺少条目的压缩包
            staged.outputStream().buffered().use { SaveFiles.exportBackups(directory, names, it) }
            if (names.size > 1) {
                ZipFile(staged).use { zip ->
                    if (zip.size() != names.size || names.any { zip.getEntry(it) == null })
                        throw IOException("备份条目不完整")
                }
            }
            document.write().use { output ->
                staged.inputStream().use { FileIO.copy(it, output, staged.length()) }
            }
            val hash = document.read().use { FileIO.sha256(it, staged.length()) }
            if (hash != FileIO.sha256(staged)) throw IOException("备份导出校验失败")
        } finally {
            staged.delete()
        }
    } catch (e: Exception) {
        runCatching(discard)
        throw e
    }
}

internal fun EditorSession.exportBackups(names: List<String>, uri: Uri) {
    val resolver = activity.contentResolver
    val document =
        object : SaveFiles.Document {
            override fun read() = resolver.openInputStream(uri) ?: throw IOException()

            override fun write() = resolver.openOutputStream(uri, "wt") ?: throw IOException()
        }
    job({
        runCatching {
            exportBackupDocument(saves.backupDir, names, activity.cacheDir, document) {
                DocumentsContract.deleteDocument(resolver, uri)
            }
        }
    }) { result ->
        result
            .onSuccess { notifyResult(localized(R.string.export_success)) }
            .onFailure {
                logException(R.string.backup_export_failed, it)
                val hint =
                    if (it is SaveFiles.Occupied) R.string.export_occupied
                    else R.string.backup_export_failed
                problem(errorMessage(it, hint))
            }
    }
}

internal fun EditorSession.deleteBackups(names: List<String>, after: () -> Unit) {
    if (busy || names.isEmpty()) return
    val prompt =
        if (names.size == 1) localized(R.string.backup_delete_one, names.single())
        else quantity(R.plurals.backup_delete_many, names.size)
    confirm(localized(R.string.backup_delete), prompt) {
        job({ runCatching { SaveFiles.deleteBackups(saves.backupDir, names) } }) { result ->
            after()
            val error = result.exceptionOrNull()
            if (error == null) {
                notifyResult(quantity(R.plurals.backup_deleted, names.size))
            } else {
                val deleted = (error as? SaveFiles.DeleteFailed)?.deleted ?: 0
                problem(localized(R.string.backup_delete_failed, deleted, names.size))
            }
        }
    }
}

internal fun EditorSession.editBackupLimit() {
    job({ SaveFiles.backups(saves.backupDir).size }) { count ->
        var input by
            mutableStateOf(if (saves.backupLimit == 0) "" else saves.backupLimit.toString())
        val limit by derivedStateOf { BackupLimitInput.parse(input) }
        openModal(
            localized(R.string.backup_limit),
            panel = {
                val value = limit.value
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextField(
                        value = input,
                        onValueChange = { input = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = localized(R.string.backup_unlimited),
                        singleLine = true,
                        showClearButton = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        backgroundMode = TextFieldMode.Rectangle,
                    )
                    if (value == null) {
                        Text(
                            when (limit.issue) {
                                BackupLimitInput.Issue.MINIMUM ->
                                    quantity(
                                        R.plurals.backup_limit_minimum,
                                        SaveFiles.MIN_BACKUP_LIMIT,
                                    )
                                BackupLimitInput.Issue.MAXIMUM ->
                                    quantity(R.plurals.backup_limit_maximum, Int.MAX_VALUE)
                                else -> localized(R.string.backup_limit_integer)
                            },
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.error,
                        )
                    } else if (value in 1 until count) {
                        Text(
                            quantity(R.plurals.backup_trim, count - value),
                            style = COUITheme.textStyles.bodyS,
                            color = COUITheme.colorScheme.error,
                        )
                    }
                }
            },
        ) { id ->
            DialogButtons(
                localized(R.string.cancel),
                localized(R.string.save),
                { close(id) {} },
                positiveEnabled = limit.value != null,
            ) {
                val value = limit.value ?: return@DialogButtons
                close(id) {
                    job({ SaveFiles.trimBackups(saves.backupDir, value, null) }) {
                        saves.backupLimit = value
                        prefs.edit().putInt("backupLimit", value).apply()
                    }
                }
            }
        }
    }
}
