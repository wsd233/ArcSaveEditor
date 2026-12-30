package moe.wsd.arcsave.scores

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Locale
import moe.wsd.arcsave.EditorException
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.CatalogPolicy
import moe.wsd.arcsave.catalog.Jacket
import moe.wsd.arcsave.catalog.hasJacket
import moe.wsd.arcsave.home.logException
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.save.SaveDb
import moe.wsd.arcsave.save.writeWorking
import moe.wsd.arcsave.ui.*

private fun EditorSession.saveSong(song: String) {
    val old = saves.working ?: return
    val changed =
        scores.drafts.values.filter { SongDisplay.groupId(it.initial.song) == song && it.dirty }
    if (changed.isEmpty() || busy) return
    val replacements = LinkedHashMap<String, SaveModel.Row>()
    for (draft in changed) {
        draftError(draft)?.let {
            problem(it)
            return
        }
        try {
            replacements[draft.initial.key()] = draft.value(old)
        } catch (e: RuntimeException) {
            logException(R.string.log_score_invalid, e)
            problem(localized(R.string.invalid_input))
            return
        }
    }
    val data =
        SaveDb.Data(LinkedHashMap(old.rows).apply { putAll(replacements) }, old.schemaVersion)
    val additions = changed.filter { it.isNew }.map { it.initial }
    val selectedGame = gameState.target
    val source = catalogState.source
    val onlineCharts = catalogState.onlineSelection?.charts.orEmpty()
    job({
        if (additions.isNotEmpty()) {
            val allowed =
                when (source) {
                    CatalogPolicy.Source.LOCAL ->
                        if (gameState.canUseGames && selectedGame.key() == gameState.target.key())
                            catalog.index(selectedGame, true).charts
                        else emptyMap()
                    CatalogPolicy.Source.ONLINE -> onlineCharts
                    CatalogPolicy.Source.ID_ONLY -> emptyMap()
                }
            if (additions.any { it.difficulty !in allowed[it.song].orEmpty() })
                throw EditorException(R.string.chart_not_in_songlist)
        }
        try {
            writeWorking(data)
        } catch (e: Exception) {
            activity.runOnUiThread { logException(R.string.log_score_save_failed, e) }
            throw EditorException(R.string.save_file_failed)
        }
        data
    }) {
        saves.edit(it)
        scores.drafts.clear()
        notifyResult(localized(R.string.scores_saved))
    }
}

@Composable
internal fun EditorSession.SongPage(
    songId: String,
    played: List<SaveModel.Row>?,
    onBack: () -> Unit,
    active: Boolean,
) {
    val drafts = scores.drafts.values.filter { SongDisplay.groupId(it.initial.song) == songId }
    val rows =
        remember(saves.working, songId, played, catalogState.charts, drafts) {
            val data = saves.working ?: return@remember emptyList()
            // 恢复页面或刚保存时，后台分组可能尚未完成
            val existing =
                played ?: data.rows.values.filter { SongDisplay.groupId(it.song) == songId }
            SongDisplay.charts(songId, existing, catalogState.charts, drafts.map { it.initial })
        }
    val songLabels = catalogState.labels
    val title =
        SongDisplay.groupTitle(
            songId,
            songLabels.titles[songId],
            rows.firstOrNull()?.let { displayTitle(it, songLabels.titles) } ?: songId,
        )
    val edits = drafts.filter { it.dirty }
    val dirty = edits.isNotEmpty()
    val valid = dirty && edits.all { draftError(it) == null }
    var expandedKey by rememberSaveable(songId) { mutableStateOf<String?>(null) }
    val expandedRow = rows.firstOrNull { it.key() == expandedKey }
    val pageTitle = expandedRow?.let { displayTitle(it, songLabels.titles) } ?: title
    val artist =
        (expandedRow?.let { songLabels.artist(it.song, it.difficulty) }
                ?: songLabels.artist(songId)
                ?: rows.firstOrNull()?.let { songLabels.artist(it.song) }).orEmpty()
    val windowWidth = LocalWindowInfo.current.containerSize.width
    val compact = with(LocalDensity.current) { windowWidth.toDp() < 360.dp || fontScale > 1.15f }
    BackHandler(enabled = active && !dialogs.modalVisible && (dirty || busy)) { onBack() }
    val listState = rememberLazyListState()
    CouiPageScaffold(
        title = pageTitle,
        subtitle = artist,
        onBack = onBack,
        wide = isWideWindow(),
        listState = listState,
        actions = {
            ToolbarTextButton(
                text = localized(R.string.save),
                enabled = valid && !busy,
                onClick = debouncedClick { saveSong(songId) },
                backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
            )
        },
        overlays = { PageOverlays(active) },
    ) { scope ->
        CouiPageList(scope, state = listState) {
            for (row in rows) {
                item(row.key()) {
                    val key = remember(row) { row.key() }
                    val existing = saves.working?.rows?.get(key)
                    val draft = scores.drafts[key]
                    val unplayed = existing == null && draft?.dirty != true
                    val expanded = expandedKey == key
                    val error = draft?.let { draftError(it) }
                    val previewScore =
                        when {
                            unplayed || error != null -> null
                            draft?.dirty == true -> draft.input.score
                            else -> row.score
                        }
                    val summary =
                        remember(previewScore) {
                            previewScore?.let { String.format(Locale.US, "%,d", it) }
                        }
                    val grade =
                        remember(row, previewScore) {
                            previewScore?.let { row.copy().apply { score = it }.grade() }
                        }
                    var width by remember { mutableIntStateOf(0) }
                    ScoreCard(
                        cardModifier.onSizeChanged { width = it.width },
                        songLabels.displayClass(row),
                    ) { accent ->
                        CardListGroup {
                            item {
                                BasicComponent(
                                    title = songLabels.difficultyName(row),
                                    titleColor = BasicComponentDefaults.titleColor(color = accent),
                                    summary = if (error != null && !expanded) error else summary,
                                    startAction =
                                        if (hasJacket(row, false)) {
                                            { Jacket(row, if (compact) 44 else 50) }
                                        } else null,
                                    endActions = {
                                        if (unplayed) {
                                            Text(
                                                localized(R.string.unplayed),
                                                style = COUITheme.textStyles.bodyS,
                                                color = COUITheme.colorScheme.labelSecondary,
                                            )
                                        } else if (grade != null) {
                                            ScoreBadges(
                                                grade,
                                                draft?.clear ?: row.clearType,
                                                compact,
                                            )
                                        }
                                        ExpandableGroupArrow(
                                            expanded = expanded,
                                            size = if (compact) 18.dp else 22.dp,
                                        )
                                    },
                                    modifier =
                                        Modifier.pageTap(enabled = !busy) {
                                            expandedKey = if (expanded) null else key
                                        },
                                    onClick = null,
                                )
                            }
                        }
                        ExpandableGroupContent(expanded = expanded) {
                            val editor = draft ?: remember(row, existing) {
                                Draft(existing ?: row, isNew = existing == null)
                            }
                            ScoreEditor(editor, key, error, width)
                        }
                    }
                }
            }
        }
    }
}

internal fun displayTitle(row: SaveModel.Row, titles: Map<String, String>) =
    titles["${row.song}:${row.difficulty}"]
        ?: SongDisplay.variant(row)?.let { "Last | $it" }
        ?: titles[row.song]
        ?: row.song
