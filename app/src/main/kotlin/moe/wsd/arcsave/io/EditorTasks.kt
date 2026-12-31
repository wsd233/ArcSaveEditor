package moe.wsd.arcsave.io

import android.app.Activity
import androidx.compose.runtime.*
import java.util.concurrent.ExecutorService
import kotlinx.coroutines.asCoroutineDispatcher

internal class EditorTasks(
    private val activity: Activity,
    val executor: ExecutorService,
    private val onError: (Exception) -> Unit,
) {
    val dispatcher = executor.asCoroutineDispatcher()
    var active by mutableStateOf(false)
        private set

    private fun finish(action: () -> Unit) {
        activity.runOnUiThread {
            active = false
            if (!activity.isFinishing && !activity.isDestroyed) action()
        }
    }

    fun <T> submit(work: () -> T, done: (T) -> Unit) {
        if (active || activity.isFinishing || activity.isDestroyed) return
        active = true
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
