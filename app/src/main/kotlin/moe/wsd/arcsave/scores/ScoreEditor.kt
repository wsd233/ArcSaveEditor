package moe.wsd.arcsave.scores

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.save.cancelPendingRead
import moe.wsd.arcsave.ui.PageDropdown
import moe.wsd.arcsave.ui.debouncedClick
import moe.wsd.arcsave.ui.pageButton
import moe.wsd.arcsave.scores.SaveModel.ScoreInput.Field as ScoreField

private enum class ClearType(val code: Long, val label: String, val icon: Int) {
    LOST(0, "Track Lost", R.drawable.arc_clear_fail),
    EASY(4, "Easy Clear", R.drawable.arc_clear_easy),
    NORMAL(1, "Normal Clear", R.drawable.arc_clear_normal),
    HARD(5, "Hard Clear", R.drawable.arc_clear_hard),
    FULL_RECALL(2, "Full Recall", R.drawable.arc_clear_full),
    PURE_MEMORY(3, "Pure Memory", R.drawable.arc_clear_pure);

    companion object {
        fun fromCode(code: Long) = entries.firstOrNull { it.code == code }
    }
}

internal fun EditorSession.clearLabel(value: Long) =
    ClearType.fromCode(value)?.label ?: localized(R.string.unknown_clear, value)

internal fun EditorSession.draftError(draft: Draft): String? {
    if (!draft.dirty) return null
    val parsed = draft.input
    return when (parsed.issue) {
        SaveModel.ScoreInput.Issue.NUMBER ->
            when (parsed.invalidField) {
                ScoreField.SCORE -> localized(R.string.invalid_score)
                ScoreField.HEALTH -> localized(R.string.invalid_health)
                else ->
                    localized(
                        R.string.invalid_judgment,
                        when (parsed.invalidField) {
                            ScoreField.PURE -> localized(R.string.total_pure)
                            ScoreField.SHINY -> localized(R.string.shiny_pure)
                            ScoreField.FAR -> "Far"
                            else -> "Lost"
                        },
                    )
            }
        SaveModel.ScoreInput.Issue.SHINY -> localized(R.string.shiny_exceeds_total)
        SaveModel.ScoreInput.Issue.NOTES -> localized(R.string.enter_notes)
        SaveModel.ScoreInput.Issue.SCORE -> localized(R.string.score_mismatch, parsed.calculated)
        else ->
            if (ClearType.fromCode(draft.clear) == null && draft.clear != draft.initial.clearType)
                localized(R.string.invalid_clear_type)
            else null
    }
}

@Composable
internal fun EditorSession.ScoreEditor(
    draft: Draft,
    key: String,
    error: String?,
    width: Int,
) {
    fun change(action: () -> Unit) {
        if (busy) return
        cancelPendingRead()
        action()
        scores.drafts[key] = draft
    }
    val fields = remember(key) { ScoreField.entries.map { FocusRequester() } }
    val focus = LocalFocusManager.current
    val fontScale = LocalDensity.current.fontScale
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles

    @Composable
    fun scoreField(
        field: ScoreField,
        label: String,
        value: String,
        modifier: Modifier,
        update: (String) -> Unit,
    ) {
        val health = field == ScoreField.HEALTH
        TextField(
            value = value,
            onValueChange = { text -> change { update(text) } },
            modifier =
                modifier.focusRequester(fields[field.ordinal]).semantics {
                    contentDescription = label
                },
            backgroundMode = TextFieldMode.Rectangle,
            insideMargin = DpSize(12.dp, 8.dp),
            minHeight = if (health) 44.dp else 52.dp,
            label = if (health) "" else label,
            useLabelAsPlaceholder = false,
            enabled = !busy,
            singleLine = true,
            textStyle = if (field == ScoreField.SCORE) styles.headlineS else styles.headlineXS,
            keyboardOptions =
                KeyboardOptions(
                    keyboardType = if (health) KeyboardType.Text else KeyboardType.Number,
                    imeAction = if (health) ImeAction.Done else ImeAction.Next,
                ),
            keyboardActions =
                KeyboardActions(
                    onNext = { fields.getOrNull(field.ordinal + 1)?.requestFocus() },
                    onDone = { focus.clearFocus() },
                ),
        )
    }

    @Composable
    fun calculateButton(modifier: Modifier = Modifier) {
        val enabled = !busy && draft.input.calculated >= 0
        TextButton(
            text = localized(R.string.calculate_score),
            modifier = modifier.pageButton(enabled),
            enabled = enabled,
            colors = ButtonDefaults.textButtonColorsPrimary(),
            material = ButtonMaterial.Primary,
            onClick =
                debouncedClick {
                    val score = draft.input.calculated
                    if (score >= 0) change { draft.score = score.toString() }
                },
        )
    }

    val input = draft.input
    // 复用卡片已测量的宽度，展开时无需再进行子组合
    val padding = 16.dp
    val available = with(LocalDensity.current) { width.toDp() } - padding * 2
    val stacked = available < (220 * fontScale).dp
    val scoreWidth = available - ButtonDefaults.MinWidth - 12.dp
    Column(
        Modifier.fillMaxWidth().padding(horizontal = padding, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (stacked || scoreWidth < (120 * fontScale).dp) {
            scoreField(
                ScoreField.SCORE,
                localized(R.string.score),
                draft.score,
                Modifier.fillMaxWidth(),
            ) {
                draft.score = it
            }
            calculateButton(Modifier.fillMaxWidth())
        } else {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                scoreField(
                    ScoreField.SCORE,
                    localized(R.string.score),
                    draft.score,
                    Modifier.weight(1f),
                ) {
                    draft.score = it
                }
                calculateButton()
            }
        }
        val errorAtScore =
            input.invalidField == ScoreField.SCORE ||
                input.issue == SaveModel.ScoreInput.Issue.SCORE
        if (errorAtScore && error != null)
            Text(error, style = styles.bodyS, color = colors.error)
        @Composable
        fun judgmentRow(content: @Composable (Modifier) -> Unit) {
            if (stacked) content(Modifier.fillMaxWidth())
            else
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    content(Modifier.weight(1f))
                }
        }
        judgmentRow { modifier ->
            scoreField(ScoreField.PURE, localized(R.string.total_pure), draft.pure, modifier) {
                draft.pure = it
            }
            scoreField(
                ScoreField.SHINY,
                localized(R.string.shiny_pure),
                draft.shiny,
                modifier,
            ) {
                draft.shiny = it
            }
        }
        judgmentRow { modifier ->
            scoreField(ScoreField.FAR, "Far", draft.far, modifier) { draft.far = it }
            scoreField(ScoreField.LOST, "Lost", draft.lost, modifier) { draft.lost = it }
        }
        if (!errorAtScore && error != null)
            Text(error, style = styles.bodyS, color = colors.error)
    }
    CardListGroup {
        item {
            val health = localized(R.string.recollection_rate)
            BasicComponent(
                title = health,
                endActions = {
                    scoreField(ScoreField.HEALTH, health, draft.health, Modifier.width(92.dp)) {
                        draft.health = it
                    }
                },
                onClick = null,
            )
        }
        item { ClearDropdown(draft.clear) { value -> change { draft.clear = value } } }
        if (!draft.isNew)
            item {
                TextButton(
                    text = localized(R.string.delete_score),
                    modifier =
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .pageButton(!busy),
                    colors =
                        ButtonDefaults.textButtonColors(
                            textColor = colors.error,
                            disabledTextColor = colors.errorDisabled,
                        ),
                    material = ButtonMaterial.Secondary,
                    enabled = !busy,
                    onClick = debouncedClick { deleteWorkingScores(setOf(key)) },
                )
            }
    }
}

@Composable
internal fun EditorSession.ScoreBadges(grade: String, clear: Long, compact: Boolean) {
    val gradeIcon =
        when (grade) {
            "EX+" -> R.drawable.arc_grade_ex_plus
            "EX" -> R.drawable.arc_grade_ex
            "AA" -> R.drawable.arc_grade_aa
            "A" -> R.drawable.arc_grade_a
            "B" -> R.drawable.arc_grade_b
            "C" -> R.drawable.arc_grade_c
            "D" -> R.drawable.arc_grade_d
            else -> null
        }
    val clearIcon = ClearType.fromCode(clear)?.icon
    val side = if (compact) 33.dp else 40.dp
    Row(
        horizontalArrangement = Arrangement.spacedBy((-4).dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (gradeIcon != null)
            Image(
                painterResource(gradeIcon),
                contentDescription = grade,
                modifier = Modifier.size(side),
                contentScale = ContentScale.Fit,
            )
        else Text(grade, style = COUITheme.textStyles.bodyM)
        if (clearIcon != null)
            Image(
                painterResource(clearIcon),
                contentDescription = clearLabel(clear),
                modifier = Modifier.size(side),
                contentScale = ContentScale.Fit,
            )
        else Text(clearLabel(clear), style = COUITheme.textStyles.bodyS)
    }
}

private val clearTypeOrder = ClearType.entries.map { it.code }

@Composable
private fun EditorSession.ClearDropdown(value: Long, onChange: (Long) -> Unit) {
    val options = if (value in clearTypeOrder) clearTypeOrder else clearTypeOrder + value
    PageDropdown(
        title = localized(R.string.clear_type),
        items = options.map(::clearLabel),
        selectedIndex = options.indexOf(value),
        onSelectedIndexChange = { index -> clearTypeOrder.getOrNull(index)?.let(onChange) },
        enabled = !busy,
    )
}
