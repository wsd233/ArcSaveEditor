package moe.wsd.arcsave

import android.app.LocaleManager
import android.content.Context.MODE_PRIVATE
import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.compose.runtime.*
import moe.wsd.arcsave.catalog.*
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.io.EditorTask
import moe.wsd.arcsave.io.EditorTasks
import moe.wsd.arcsave.save.*
import moe.wsd.arcsave.scores.ScoreState
import moe.wsd.arcsave.settings.AppearanceState
import moe.wsd.arcsave.settings.UpdateState
import moe.wsd.arcsave.settings.installPermissionLauncher
import moe.wsd.arcsave.ui.DialogState
import moe.wsd.arcsave.ui.problem

internal class EditorSession(val activity: MainActivity, model: EditorViewModel) {
    val prefs = activity.getPreferences(MODE_PRIVATE)
    val logs = model.logs
    val mergeState = model.merge
    val scores = ScoreState(model.drafts)
    val updates = UpdateState(model.savedState)
    val dialogs = DialogState()
    val gameState = GameState(activity, prefs)
    val saves = SaveState(activity) {
        dialogs.modalVisible = false
        dialogs.modal = null
    }
    val catalog = GameCatalog(activity)
    val catalogState = CatalogState(gameState, saves, catalog)
    val tasks = EditorTasks(activity, model.executor, ::taskFailed)
    val appearance = AppearanceState(prefs, activity.getSystemService(LocaleManager::class.java))
    private var uiResources by mutableStateOf<Resources?>(null, neverEqualPolicy())

    @Volatile
    var foreground = false
        private set

    val busy
        get() = tasks.active != null || saves.installingGame

    val canWriteWorking
        get() =
            gameState.canUseGames &&
                !busy &&
                gameState.hasSelectedGame &&
                saves.canWrite(gameState.target.key())

    val installPermission = installPermissionLauncher()
    val pickers = SavePickers(this, model.files)

    fun configurationChanged() {
        uiResources = activity.resources
        appearance.refreshLanguage()
    }

    fun resume() {
        saves.exportFolder = saves.exporter.directory()
        foreground = true
        appearance.refreshLanguage()
        if (catalogState.useOnline) catalogState.retry++
        if (gameState.canUseGames && !busy && saves.readingGameKey == null)
            requestPermission(RootRequest.RESUME)
    }

    fun stop() {
        foreground = false
        saves.revokePendingWrite()
    }

    fun destroy() {
        saves.destroy()
        gameState.rootCheck?.cancel()
    }

    fun localized(id: Int, vararg args: Any): String =
        (uiResources ?: activity.resources).getString(id, *args)

    fun quantity(@PluralsRes id: Int, count: Int, vararg args: Any): String =
        (uiResources ?: activity.resources).getQuantityString(id, count, count, *args)

    fun <T> job(work: () -> T, task: EditorTask = EditorTask.GENERAL, done: (T) -> Unit) {
        if (!saves.installingGame) tasks.submit(work, task, done)
    }

    private fun taskFailed(error: Exception) {
        saves.handleWriteError()
        if (error is RootAccess.Denied || error.cause is RootAccess.Denied) setRootGranted(false)
        problem(errorMessage(error))
    }
}
