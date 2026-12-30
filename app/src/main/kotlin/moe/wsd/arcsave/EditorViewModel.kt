package moe.wsd.arcsave

import androidx.compose.runtime.*
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import java.util.concurrent.Executors
import moe.wsd.arcsave.merge.MergeState
import moe.wsd.arcsave.save.PendingFiles
import moe.wsd.arcsave.scores.Draft

internal class EditorViewModel(val savedState: SavedStateHandle) : ViewModel() {
    val logs = mutableStateListOf<String>()
    val drafts = mutableStateMapOf<String, Draft>()
    val merge = MergeState()
    val files = PendingFiles()
    // 页面重建后的初始化排在进行中的存档读写之后
    val executor = Executors.newSingleThreadExecutor()

    override fun onCleared() {
        executor.shutdownNow()
    }
}
