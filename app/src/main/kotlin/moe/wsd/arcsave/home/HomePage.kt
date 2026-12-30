package moe.wsd.arcsave.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Locale
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.*
import moe.wsd.arcsave.save.readGame
import moe.wsd.arcsave.save.requestSaveExport
import moe.wsd.arcsave.save.writeCurrentGame
import moe.wsd.arcsave.ui.*
import moe.wsd.arcsave.ui.navigation.MainTab

@Composable
internal fun EditorSession.HomeContent(
    scope: CouiPageContentScope,
    state: LazyListState,
    playedSongs: Int?,
    onOpen: (MainTab) -> Unit,
    onGames: () -> Unit,
    onMerge: () -> Unit,
    onBackups: () -> Unit,
) {
    val data = saves.working
    CouiPageList(scope, state = state) {
        item("home_top") {
            Column {
                if (gameState.hasVerifiedRoot) {
                    val target = gameState.target
                    Card(cardModifier) {
                        CardListGroup {
                            item {
                                PageArrow(
                                    title = localized(R.string.active_game),
                                    summary =
                                        if (gameState.hasSelectedGame)
                                            gameLabel(target) + "\n" + gameSubtitle(target)
                                        else localized(R.string.no_game_selected),
                                    enabled = !busy,
                                    startAction = {
                                        if (gameState.hasSelectedGame) GameIcon(target)
                                    },
                                    onClick = onGames,
                                )
                            }
                            if (gameState.hasSelectedGame) {
                                item {
                                    PageArrow(
                                        title = localized(R.string.save_diagnostics),
                                        enabled = !busy,
                                        onClick = { diagnosePath() },
                                    )
                                }
                            }
                        }
                    }
                }
                Card(
                    cardModifier.pageTap(!busy && data != null) { onOpen(MainTab.SCORES) },
                    insideMargin = PaddingValues(20.dp),
                ) {
                    Text(
                        localized(R.string.save_overview),
                        style = COUITheme.textStyles.headlineS,
                    )
                    Spacer(Modifier.height(16.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        OverviewMetric(
                        playedSongs,
                            localized(R.string.overview_songs),
                            Modifier.weight(1f),
                        )
                        OverviewMetric(
                            data?.rows?.size,
                            localized(R.string.overview_scores),
                            Modifier.weight(1f),
                        )
                    }
                }
            }
        }
        item("load") {
            Card(cardModifier) {
                CardListGroup {
                    if (gameState.hasVerifiedRoot && gameState.hasSelectedGame)
                        item {
                            PageArrow(
                                title = localized(R.string.refresh_save),
                                enabled = !busy,
                                onClick = { readGame() },
                            )
                        }
                    item {
                        PageArrow(
                            title = localized(R.string.import_save),
                            enabled = !busy,
                            onClick = { pickers.importSave() },
                        )
                    }
                }
            }
        }
        item("actions") {
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageArrow(
                            title = localized(R.string.merge_saves),
                            enabled = !busy,
                            onClick = onMerge,
                        )
                    }
                    item {
                        PageArrow(
                            title = localized(R.string.export_save),
                            enabled = data != null && !busy,
                            onClick = { data?.let(::requestSaveExport) },
                        )
                    }
                    item {
                        PageArrow(
                            title = localized(R.string.backup_and_restore),
                            enabled = !busy,
                            onClick = onBackups,
                        )
                    }
                    if (gameState.hasVerifiedRoot && gameState.hasSelectedGame) {
                        item {
                            // 恢复前台复核权限时只暂停点击
                            val checkingRoot = gameState.pendingRequest == RootRequest.RESUME
                            PageArrow(
                                title = localized(R.string.write_to_game),
                                enabled = if (checkingRoot) workingSaveReady else canWriteWorking,
                                tapEnabled = !checkingRoot,
                                onClick = { writeCurrentGame() },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSession.OverviewMetric(
    value: Int?,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Text(
            value?.let { String.format(Locale.getDefault(), "%,d", it) } ?: "—",
            style = COUITheme.textStyles.headlineM,
            color = COUITheme.colorScheme.primaryText,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            label,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelSecondary,
        )
    }
}
