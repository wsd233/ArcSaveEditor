package moe.wsd.arcsave.save

import android.net.Uri
import java.io.FileNotFoundException
import java.io.FileOutputStream
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.errorMessage
import moe.wsd.arcsave.home.log
import moe.wsd.arcsave.home.logException
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.merge.MergeSource
import moe.wsd.arcsave.merge.selectSource
import moe.wsd.arcsave.ui.*

private fun EditorSession.readDocument(uri: Uri, input: SaveInput): Pair<SaveDb.Data, String?> {
    val copy = temp(".db")
    try {
        val resolver = activity.contentResolver
        val stream = resolver.openInputStream(uri) ?: throw FileNotFoundException()
        stream.use { source ->
            FileOutputStream(copy).use { FileIO.copy(source, it, SaveDb.MAX_FILE) }
        }
        val data = SaveDb.read(copy)
        val name = if (input == SaveInput.IMPORT) null else resolver.displayName(uri)?.take(80)
        return data to name
    } finally {
        SaveFiles.discardTemp(copy)
    }
}

internal fun EditorSession.importDocument(selection: FileSelection.Read, consume: () -> Unit) {
    cancelPendingRead()
    job({
        selection.result
            ?: runCatching { readDocument(selection.uri, selection.input) }
                .also { selection.result = it }
    }) { result ->
        val (data, name) =
            result.getOrElse {
                consume()
                problem(errorMessage(it, R.string.save_read_failed))
                return@job
            }
        if (data.rows.isEmpty()) {
            consume()
            problem(localized(R.string.import_empty_save))
            return@job
        }
        if (selection.input == SaveInput.IMPORT) {
            val count = data.rows.size
            confirm(
                localized(R.string.import_scores),
                quantity(R.plurals.confirm_import, count),
                onClose = consume,
            ) {
                loadData(data)
            }
        } else {
            consume()
            selectSource(
                selection.input == SaveInput.FIRST,
                MergeSource(name ?: localized(R.string.imported_file), data),
            )
        }
    }
}

internal fun EditorSession.requestSaveExport(data: SaveDb.Data) {
    if (busy) return
    val tree = saves.exporter.directory()
    saves.exportFolder = tree
    if (tree == null) pickers.chooseFolder(data) else exportDocument(tree, data)
}

internal fun EditorSession.exportDocument(tree: Uri, data: SaveDb.Data) {
    val folder = saves.exporter.location(tree)
    job({ runCatching { saves.exporter.export(tree, data) } }) { result ->
        result
            .onSuccess { receipt ->
                log(localized(R.string.export_done, "$folder/${receipt.name}"))
                showMessage(localized(R.string.export_done, receipt.name))
            }
            .onFailure { error ->
                val hint =
                    when (error) {
                        is SecurityException -> R.string.export_folder_permission
                        is ExportReceipt.WrongName -> R.string.export_suffix
                        is SaveFiles.Occupied -> R.string.export_occupied
                        is SaveFiles.VerificationFailed -> R.string.export_verify_failed
                        else -> R.string.export_failed
                    }
                val message = localized(hint)
                val actual = (error as? ExportReceipt.WrongName)?.actual
                val location = if (actual.isNullOrBlank()) folder else "$folder/$actual"
                val detail = if (hint == R.string.export_failed) "" else " $message"
                logException(R.string.export_failed, error.cause ?: error, location + detail)
                openModal(localized(R.string.operation_failed), message) { id ->
                    DialogButtons(
                        localized(R.string.cancel),
                        localized(R.string.export_choose),
                        { close(id) {} },
                    ) {
                        close(id) { pickers.chooseFolder(data) }
                    }
                }
            }
    }
}
