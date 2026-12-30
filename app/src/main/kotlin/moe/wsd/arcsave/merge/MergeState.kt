package moe.wsd.arcsave.merge

import androidx.compose.runtime.*
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.ChartLabels
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.save.SaveDb
import moe.wsd.arcsave.scores.SaveModel

internal enum class MergeMode(val label: Int, val policy: SaveModel.Policy) {
    HIGHEST(R.string.merge_keep_highest, SaveModel.Policy.HIGHER),
    FIRST(R.string.merge_keep_first, SaveModel.Policy.CURRENT),
    SECOND(R.string.merge_keep_second, SaveModel.Policy.IMPORTED),
    MANUAL(R.string.merge_choose_manually, SaveModel.Policy.HIGHER),
}

internal enum class MergeDestination(val label: Int, val action: Int) {
    EDITOR(R.string.merge_dest_editor, R.string.merge_action_editor),
    FILE(R.string.merge_dest_file, R.string.merge_action_file),
    GAME(R.string.merge_dest_game, R.string.merge_action_game),
}

internal class MergeState {
    var sourceA by mutableStateOf<MergeSource?>(null)
    var sourceB by mutableStateOf<MergeSource?>(null)
    var sourceSelected by mutableStateOf(false)
    var mode by mutableStateOf(MergeMode.HIGHEST)
    var destination by mutableStateOf(MergeDestination.EDITOR)
    val choices = mutableStateMapOf<String, Boolean>()

    fun reset() {
        sourceA = null
        sourceB = null
        sourceSelected = false
        mode = MergeMode.HIGHEST
        destination = MergeDestination.EDITOR
        choices.clear()
    }
}

internal data class MergeSource(
    val label: String,
    val data: SaveDb.Data,
    val labels: ChartLabels? = null,
    val game: RootAccess.Target? = null,
)
