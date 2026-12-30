package moe.wsd.arcsave.save

import android.app.Activity.RESULT_OK
import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.home.writeLog
import moe.wsd.arcsave.ui.problem
import moe.wsd.arcsave.ui.showMessage

internal fun <I> ActivityResultLauncher<I>.launchPicker(
    input: I,
    onMissing: () -> Boolean = { false },
): Boolean =
    try {
        launch(input)
        true
    } catch (_: ActivityNotFoundException) {
        onMissing()
    } catch (_: SecurityException) {
        false
    }

internal fun EditorSession.pickerUnavailable() = showMessage(localized(R.string.picker_unavailable))

internal enum class SaveInput {
    IMPORT,
    FIRST,
    SECOND,
}

internal sealed interface FileSelection {
    class Read(val uri: Uri, val input: SaveInput) : FileSelection {
        var result: Result<Pair<SaveDb.Data, String?>>? = null
    }

    class Export(val directory: Uri, val data: SaveDb.Data) : FileSelection

    class Log(val uri: Uri) : FileSelection
}

internal class PendingFiles {
    var export: SaveDb.Data? = null
    val results = mutableStateListOf<FileSelection>()
}

internal class SavePickers(private val session: EditorSession, private val pending: PendingFiles) {
    private val activity = session.activity
    private val exportFolder = folderPicker(true)
    private val settingsFolder = folderPicker(false)
    private val documents =
        SaveInput.entries.associateWith { savePicker(it, ActivityResultContracts.OpenDocument()) }
    private val log =
        activity.registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
            uri ->
            if (uri != null) pending.results.add(FileSelection.Log(uri))
        }

    private val content =
        SaveInput.entries.associateWith { savePicker(it, ActivityResultContracts.GetContent()) }

    init {
        activity.lifecycleScope.launch {
            activity.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                snapshotFlow {
                        if (session.busy || session.dialogs.modalVisible) null
                        else pending.results.firstOrNull()
                    }
                    .filterNotNull()
                    .collect { selection ->
                        if (selection !is FileSelection.Read) pending.results.remove(selection)
                        when (selection) {
                            is FileSelection.Read ->
                                session.importDocument(selection) {
                                    pending.results.remove(selection)
                                }
                            is FileSelection.Export ->
                                session.exportDocument(selection.directory, selection.data)
                            is FileSelection.Log -> session.writeLog(selection.uri)
                        }
                    }
            }
        }
    }

    private fun <I> savePicker(input: SaveInput, contract: ActivityResultContract<I, Uri?>) =
        activity.registerForActivityResult(contract) { uri ->
            if (uri != null) pending.results.add(FileSelection.Read(uri, input))
        }

    private fun folderPicker(forExport: Boolean) =
        activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            result ->
            val snapshot = if (forExport) pending.export else null
            if (forExport) pending.export = null
            val data = result.data
            if (result.resultCode != RESULT_OK || data == null) return@registerForActivityResult
            if (forExport && snapshot == null) {
                session.problem(session.localized(R.string.export_expired))
                return@registerForActivityResult
            }
            val tree =
                runCatching { session.saves.exporter.remember(data) }
                    .getOrElse {
                        session.problem(session.localized(R.string.export_folder_permission))
                        return@registerForActivityResult
                    }
            session.saves.exportFolder = tree
            if (snapshot != null) pending.results.add(FileSelection.Export(tree, snapshot))
        }

    fun importSave() = open(SaveInput.IMPORT)

    fun mergeSource(isFirst: Boolean) = open(if (isFirst) SaveInput.FIRST else SaveInput.SECOND)

    private fun open(input: SaveInput) {
        val launched =
            documents.getValue(input).launchPicker(arrayOf("*/*")) {
                content.getValue(input).launchPicker("*/*")
            }
        if (!launched) session.pickerUnavailable()
    }

    fun exportLog(name: String) {
        if (!log.launchPicker(name)) session.pickerUnavailable()
    }

    fun chooseFolder(request: SaveDb.Data? = null) {
        if (session.busy || pending.export != null) return
        pending.export = request
        val picker = if (request == null) settingsFolder else exportFolder
        if (!picker.launchPicker(session.saves.exporter.picker())) {
            pending.export = null
            session.pickerUnavailable()
        }
    }
}
