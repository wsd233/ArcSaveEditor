package moe.wsd.arcsave.settings

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.OnlineCatalog
import moe.wsd.arcsave.ui.DialogButtons
import moe.wsd.arcsave.ui.close
import moe.wsd.arcsave.ui.openModal
import moe.wsd.arcsave.ui.showMessage

internal fun EditorSession.installPermissionLauncher() =
    activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        val pending = updates.takePendingInstall() ?: return@registerForActivityResult
        if (!activity.packageManager.canRequestPackageInstalls()) {
            showMessage(R.string.update_permission)
            return@registerForActivityResult
        }
        val file =
            UpdatePolicy.pendingApk(
                activity.cacheDir,
                pending.getString("name"),
                pending.getLong("size"),
            )
        if (file == null) showMessage(R.string.update_expired) else openInstaller(file)
    }

internal enum class ResourceAction(val label: Int) {
    IDLE(R.string.resources_check),
    CHECKING(R.string.update_checking),
    UPDATING(R.string.resources_updating),
}

internal class UpdateState(private val savedState: SavedStateHandle) {
    var updateChannel by mutableStateOf(UpdateChannel.RELEASE)
    var autoCheck by mutableStateOf(false)
    var updateCheck by mutableStateOf<Job?>(null)
    var download by mutableStateOf<Job?>(null)
    var availableUpdate by mutableStateOf<UpdateApk?>(null)
    var autoResources by mutableStateOf(true)
    var resourceOffer by mutableStateOf<OnlineCatalog.Revision?>(null)
    var resourceAction by mutableStateOf(ResourceAction.IDLE)

    // 只保存已校验安装包的文件名和大小
    fun rememberPendingInstall(file: File) {
        savedState["pendingInstall"] = bundleOf("name" to file.name, "size" to file.length())
    }

    fun takePendingInstall(): Bundle? = savedState.remove("pendingInstall")
}

internal fun EditorSession.checkResources() {
    if (updates.resourceAction != ResourceAction.IDLE || updates.resourceOffer != null) return
    updates.resourceAction = ResourceAction.CHECKING
    activity.lifecycleScope.launch {
        val update = withContext(Dispatchers.IO) { catalog.online.checkForUpdate() }
        updates.resourceAction = ResourceAction.IDLE
        when (update) {
            null -> showMessage(R.string.resources_failed)
            catalog.online.revision.value -> showMessage(R.string.resources_current)
            else -> updates.resourceOffer = update
        }
    }
}

internal fun EditorSession.installResources(update: OnlineCatalog.Revision) {
    updates.resourceAction = ResourceAction.UPDATING
    activity.lifecycleScope.launch {
        val success = withContext(Dispatchers.IO) { catalog.online.install(update) }
        updates.resourceAction = ResourceAction.IDLE
        if (success) showMessage(localized(R.string.resources_updated, update.version))
        else showMessage(R.string.resources_failed)
    }
}

internal fun EditorSession.installUpdate(file: File) {
    try {
        if (activity.packageManager.canRequestPackageInstalls()) {
            openInstaller(file)
            return
        }
        updates.rememberPendingInstall(file)
        installPermission.launch(
            Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${activity.packageName}"),
            )
        )
    } catch (_: Exception) {
        updates.takePendingInstall()
        showMessage(R.string.update_install_failed)
    }
}

private fun EditorSession.openInstaller(file: File) {
    try {
        val uri =
            androidx.core.content.FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.updates",
                file,
            )
        activity.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
    } catch (_: Exception) {
        showMessage(R.string.update_install_failed)
    }
}

internal fun EditorSession.cancelUpdateCheck() {
    updates.updateCheck?.cancel()
    updates.updateCheck = null
    updates.availableUpdate = null
}

internal fun EditorSession.checkUpdate(manual: Boolean) {
    if (
        updates.updateCheck != null ||
            updates.availableUpdate != null ||
            updates.download != null
    )
        return
    val channel = updates.updateChannel
    updates.updateCheck =
        activity.lifecycleScope.launch {
            val result =
                withContext(Dispatchers.IO) { runCatching { AppUpdates.check(channel) } }
            updates.updateCheck = null
            // 由主页在其他弹窗关闭后显示更新日志
            updates.availableUpdate = result.getOrNull()
            if (manual && updates.availableUpdate == null) {
                val error = result.exceptionOrNull()
                if (error == null) showMessage(R.string.update_empty)
                else updateFailed(error, R.string.update_failed)
            }
        }
}

private fun EditorSession.updateFailed(error: Throwable, fallback: Int) {
    showMessage(if (error is InvalidUpdate) R.string.update_invalid else fallback)
}

private fun EditorSession.downloadUpdate(id: Long, apk: UpdateApk, onProgress: (Int) -> Unit) {
    updates.download =
        activity.lifecycleScope.launch {
            var pending: File? = null
            try {
                val result =
                    withContext(Dispatchers.IO) {
                        runCatching {
                            AppUpdates.download(activity.applicationContext, apk, onProgress)
                        }.onSuccess { pending = it }
                    }
                updates.download = null
                close(id) {
                    result
                        .onFailure { updateFailed(it, R.string.update_download_failed) }
                        .onSuccess {
                            pending = null
                            installUpdate(it)
                        }
                }
            } finally {
                pending?.let { withContext(NonCancellable + Dispatchers.IO) { it.delete() } }
            }
        }
}

internal fun EditorSession.offerUpdate(apk: UpdateApk) {
    var progress by mutableStateOf<Int?>(null)
    openModal(
        localized(R.string.update_log),
        panel = { UpdateNotes(apk) { progress } },
        onClose = {
            updates.download?.cancel()
            updates.download = null
        },
    ) { id ->
        DialogButtons(
            localized(R.string.cancel),
            localized(R.string.update_install),
            { close(id) {} },
            positiveEnabled = !busy && progress == null,
        ) {
            if (busy || progress != null || !dialogs.isOpen(id)) return@DialogButtons
            progress = 0
            downloadUpdate(id, apk) { progress = it }
        }
    }
}
