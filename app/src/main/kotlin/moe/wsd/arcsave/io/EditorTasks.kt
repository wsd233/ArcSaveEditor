package moe.wsd.arcsave.io

import android.app.Activity
import androidx.compose.runtime.*
import java.util.concurrent.ExecutorService
import kotlinx.coroutines.asCoroutineDispatcher

internal enum class EditorTask {
    GENERAL,
    DOWNLOAD_UPDATE,
}

internal class EditorTasks(
    private val activity: Activity,
    val executor: ExecutorService,
    private val onError: (Exception) -> Unit,
) {
    val dispatcher = executor.asCoroutineDispatcher()
    var active by mutableStateOf<EditorTask?>(null)
        private set

    private fun finish(action: () -> Unit) {
        activity.runOnUiThread {
            active = null
            if (!activity.isFinishing && !activity.isDestroyed) action()
        }
    }

    fun <T> submit(work: () -> T, task: EditorTask, done: (T) -> Unit) {
        if (active != null || activity.isFinishing || activity.isDestroyed) return
        active = task
        executor.execute {
            try {
                val data = work()
                finish { done(data) }
            } catch (e: Exception) {
                finish { onError(e) }
            }
        }
    }
}
