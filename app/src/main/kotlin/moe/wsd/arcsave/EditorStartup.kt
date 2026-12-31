package moe.wsd.arcsave

import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import java.security.KeyStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.save.SaveDb
import moe.wsd.arcsave.save.SaveFiles
import moe.wsd.arcsave.settings.UpdateChannel
import moe.wsd.arcsave.settings.checkUpdate

internal fun EditorSession.start(firstLaunch: Boolean) {
    restorePreferences()
    val previouslyGranted = prefs.getBoolean("rootWasGranted", false)
    activity.lifecycleScope.launch(Dispatchers.IO) { catalog.online.initialize() }
    job({
        // 清理旧版 CI 更新凭据
        if (prefs.contains("encryptedActionsToken")) {
            runCatching {
                val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                store.deleteEntry("ArcSaveEditor.Actions")
            }
            prefs.edit { remove("encryptedActionsToken") }
        }
        saves.backupDir.mkdirs()
        SaveFiles.cleanOrphanLogs(activity.filesDir)
        SaveFiles.cleanOrphanLogs(saves.backupDir)
        val file = saves.workFile
        if (file.exists()) SaveDb.read(file) to SaveDb.origin(file) else null
    }) { saved ->
        saves.replace(saved?.first, saved?.second)
        saved?.let { scores.reconcileDrafts(it.first) }
        if (previouslyGranted)
            requestPermission(RootRequest.STARTUP, preserveWorking = !firstLaunch)
    }
    if (updates.autoCheck && firstLaunch) checkUpdate { updates.availableUpdate = it.getOrNull() }
}

private fun EditorSession.restorePreferences() {
    gameState.restore()
    updates.updateChannel =
        if (prefs.getString("updateChannel", "RELEASE") == "CI") UpdateChannel.CI
        else UpdateChannel.RELEASE
    saves.backupLimit =
        prefs.getInt("backupLimit", 0).takeIf { it >= SaveFiles.MIN_BACKUP_LIMIT } ?: 0
    updates.autoCheck = prefs.getBoolean("autoCheckUpdates", false)

    updates.autoResources = prefs.getBoolean("autoResourceUpdates", true)
    catalog.online.autoUpdate = updates.autoResources
    gameState.registered.forEach {
        catalog.rememberVersion(it, prefs.getString("gameVersion:${it.key()}", null))
    }
}
