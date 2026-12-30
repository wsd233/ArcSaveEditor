package moe.wsd.arcsave.merge

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.MarkPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.GameIcon
import moe.wsd.arcsave.games.gameLabel
import moe.wsd.arcsave.games.gameSubtitle
import moe.wsd.arcsave.scores.SaveModel
import moe.wsd.arcsave.ui.*

@Composable
private fun MergeCard(content: CardListGroupScope.() -> Unit) {
    Card(cardModifier) { CardListGroup(content = content) }
}

@Composable
internal fun EditorSession.MergeSourcePage(isFirst: Boolean, onBack: () -> Unit, active: Boolean) {
    val games = gameState.registered
    CouiPage(
        title = localized(if (isFirst) R.string.merge_pick_a else R.string.merge_pick_b),
        onBack = onBack,
        wide = isWideWindow(),
        overlays = { PageOverlays(active) },
    ) {
        item("file") { MergeFileSourceCard(isFirst) }
        if (!gameState.hasVerifiedRoot) return@CouiPage

        items(games, key = { it.key() }) { game ->
            MergeCard {
                item {
                    PageArrow(
                        title = gameLabel(game),
                        summary = gameSubtitle(game),
                        startAction = { GameIcon(game) },
                        enabled = !busy,
                        onClick = { loadGameSource(game, isFirst) },
                    )
                }
            }
        }
        if (games.isEmpty()) {
            item("no_games") {
                MergeCard {
                    item { BasicComponent(title = localized(R.string.game_save_not_found)) }
                }
            }
        }
    }
}

@Composable
private fun EditorSession.MergeFileSourceCard(isFirst: Boolean) {
    val data = saves.working
    MergeCard {
        item {
            PageArrow(title = localized(R.string.import_save), enabled = !busy) {
                pickers.mergeSource(isFirst)
            }
        }
        if (data != null) {
            item {
                PageArrow(
                    title = localized(R.string.current_save),
                    summary = quantity(R.plurals.score_count, data.rows.size),
                    enabled = !busy,
                ) {
                    selectWorkingSource(isFirst, data)
                }
            }
        }
    }
}

internal class MergeSummary(val count: Int, val conflicts: List<SaveModel.Difference>)

@Composable
internal fun MergeState.rememberSummary(): MergeSummary? {
    val first = sourceA?.data ?: return null
    val second = sourceB?.data ?: return null
    return rememberComputed(first, second) {
        val count = first.rows.size + second.rows.keys.count { it !in first.rows }
        MergeSummary(count, SaveModel.conflicts(first.rows, second.rows))
    }
}

@Composable
internal fun EditorSession.MergePage(
    summary: MergeSummary?,
    onSource: (Boolean) -> Unit,
    onReview: (Boolean) -> Unit,
    onBack: () -> Unit,
    active: Boolean,
    onEditorResult: () -> Unit,
) {
    val first = mergeState.sourceA
    val second = mergeState.sourceB
    val showGames = gameState.hasVerifiedRoot && gameState.registered.isNotEmpty()
    LaunchedEffect(showGames, gameState.rootCheckPending, busy) {
        if (busy || gameState.rootCheckPending || showGames) return@LaunchedEffect
        clearGameDestination()
    }
    CouiPage(
        title = localized(R.string.merge_saves),
        onBack = onBack,
        wide = isWideWindow(),
        overlays = { PageOverlays(active) },
    ) {
        item("sources") { MergeSourcesCard(first, second, onSource) }
        if (first == null || second == null) return@CouiPage

        val compatible = first.data.schemaVersion == second.data.schemaVersion
        if (!compatible) {
            item("version") {
                MergeCard {
                    item { BasicComponent(title = localized(R.string.save_schema_mismatch)) }
                }
            }
        }
        if (summary == null) {
            item("loading") { BasicComponent(title = localized(R.string.loading_scores)) }
            return@CouiPage
        }
        if (summary.conflicts.isNotEmpty()) {
            item("policy") { MergePolicyCard(compatible, summary.conflicts.size, onReview) }
        }
        if (compatible) {
            item("destination") {
                MergeDestinationCard(showGames)
                MergeResultCard(summary.count, onEditorResult)
            }
        }
    }
}

@Composable
private fun EditorSession.MergeSourcesCard(
    first: MergeSource?,
    second: MergeSource?,
    onSource: (Boolean) -> Unit,
) {
    fun summary(source: MergeSource?) =
        source?.let { quantity(R.plurals.merge_source_summary, it.data.rows.size, it.label) }

    MergeCard {
        item {
            PageArrow(
                title = localized(R.string.merge_pick_a),
                summary = summary(first),
                enabled = !busy,
                onClick = { onSource(true) },
            )
        }
        item {
            PageArrow(
                title = localized(R.string.merge_pick_b),
                summary = summary(second),
                enabled = !busy,
                onClick = { onSource(false) },
            )
        }
    }
}

@Composable
private fun EditorSession.MergePolicyCard(
    compatible: Boolean,
    conflicts: Int,
    onReview: (Boolean) -> Unit,
) {
    val manual = compatible && mergeState.mode == MergeMode.MANUAL
    val title = if (manual) R.string.merge_manual else R.string.merge_conflicts
    MergeCard {
        if (compatible) {
            item {
                PageDropdown(
                    title = localized(R.string.merge_policy_choice),
                    items = MergeMode.entries.map { localized(it.label) },
                    selectedIndex = mergeState.mode.ordinal,
                    onSelectedIndexChange = {
                        saves.invalidateWrite()
                        mergeState.mode = MergeMode.entries[it]
                    },
                    enabled = !busy,
                )
            }
        }
        item {
            PageArrow(
                title = localized(title),
                enabled = !busy,
                endActions = {
                    Text(
                        quantity(R.plurals.score_count, conflicts),
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondary,
                    )
                },
                onClick = { onReview(manual) },
            )
        }
    }
}

@Composable
private fun EditorSession.MergeDestinationCard(showGames: Boolean) {
    MergeCard {
        for (destination in MergeDestination.entries) {
            if (destination == MergeDestination.GAME && !showGames) continue
            item {
                val checked = mergeState.destination == destination
                MarkPreference(
                    title = localized(destination.label),
                    checked = checked,
                    modifier = Modifier.semantics { selected = checked },
                    enabled = !busy,
                    onClick = debouncedClick {
                        saves.invalidateWrite()
                        mergeState.destination = destination
                    },
                )
            }
        }
        if (showGames && mergeState.destination == MergeDestination.GAME) {
            item {
                val selectedGame = saves.mergeGame
                PageArrow(
                    title =
                        selectedGame?.let { gameLabel(it) }
                            ?: localized(R.string.merge_choose_game),
                    summary = selectedGame?.let { gameSubtitle(it) },
                    startAction = { if (selectedGame != null) GameIcon(selectedGame) },
                    enabled = canWriteWorking,
                    onClick = { chooseMergeTarget() },
                )
            }
        }
    }
}

private fun EditorSession.canSubmitMerge(): Boolean {
    if (busy) return false
    if (mergeState.destination != MergeDestination.GAME) return true
    val game = saves.mergeGame ?: return false
    return canWriteWorking && gameState.contains(game)
}

@Composable
private fun EditorSession.MergeResultCard(count: Int, onEditorResult: () -> Unit) {
    val enabled = canSubmitMerge()
    Card(cardModifier, insideMargin = PaddingValues(16.dp)) {
        Text(
            quantity(R.plurals.merge_result_count, count),
            style = COUITheme.textStyles.headlineS,
        )
        Spacer(Modifier.height(8.dp))
        TextButton(
            text = localized(mergeState.destination.action),
            enabled = enabled,
            onClick = debouncedClick { performMerge(onEditorResult) },
            modifier = Modifier.fillMaxWidth().pageButton(enabled),
            colors = ButtonDefaults.textButtonColorsPrimary(),
            material = ButtonMaterial.Primary,
        )
    }
}
