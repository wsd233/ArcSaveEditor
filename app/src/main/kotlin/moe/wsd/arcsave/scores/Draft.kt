package moe.wsd.arcsave.scores

import androidx.compose.runtime.*
import moe.wsd.arcsave.save.SaveDb

internal class Draft(val initial: SaveModel.Row, val isNew: Boolean = false) {
    private fun field(value: Long) = if (isNew) "" else value.toString()

    var score by mutableStateOf(field(initial.score))
    var shiny by mutableStateOf(field(initial.shiny))
    var pure by mutableStateOf(field(initial.pure))
    var far by mutableStateOf(field(initial.far))
    var lost by mutableStateOf(field(initial.lost))
    var health by mutableStateOf(field(initial.health))
    var clear by mutableLongStateOf(initial.clearType)
    val dirty
        get() =
            if (isNew)
                SaveModel.hasNumericInput(score, pure, shiny, far, lost, health) ||
                    input.issue == SaveModel.ScoreInput.Issue.NUMBER
            else
                score != initial.score.toString() ||
                    shiny != initial.shiny.toString() ||
                    pure != initial.pure.toString() ||
                    far != initial.far.toString() ||
                    lost != initial.lost.toString() ||
                    health != initial.health.toString() ||
                    clear != initial.clearType

    val input by derivedStateOf {
        SaveModel.ScoreInput(isNew, score, pure, shiny, far, lost, health)
    }

    fun value(data: SaveDb.Data): SaveModel.Row {
        val row =
            if (isNew)
                SaveModel.newChart(
                    data.rows,
                    initial.song,
                    initial.difficulty,
                    System.currentTimeMillis(),
                )
            else initial.copy()
        input.applyTo(row)
        row.clearType = clear
        row.validate()
        return row
    }
}
