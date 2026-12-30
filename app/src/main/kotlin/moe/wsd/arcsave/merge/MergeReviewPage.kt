package moe.wsd.arcsave.merge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.MarkPreference
import io.github.suqi8.coui.kmp.theme.COUIRoundCorner
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.ChartLabels
import moe.wsd.arcsave.catalog.Jacket
import moe.wsd.arcsave.catalog.OnlineCatalog
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.scores.SaveModel
import moe.wsd.arcsave.scores.SongDisplay
import moe.wsd.arcsave.scores.clearLabel
import moe.wsd.arcsave.scores.difficultyColor
import moe.wsd.arcsave.ui.*

private class MergeCatalog(
    val labels: ChartLabels,
    val game: RootAccess.Target? = null,
    val online: OnlineCatalog.Selection? = null,
)

@Composable
private fun EditorSession.mergeCatalog(source: MergeSource): MergeCatalog {
    if (gameState.rootCheckPending) return MergeCatalog(catalogState.emptyLabels)
    if (gameState.canUseGames) {
        if (source.labels != null) return MergeCatalog(source.labels, game = source.game)
        return if (catalogState.useLocal)
            MergeCatalog(catalogState.localIndex.labels, game = gameState.target)
        else MergeCatalog(catalogState.emptyLabels)
    }
    var selection by remember(source.data) { mutableStateOf<OnlineCatalog.Selection?>(null) }
    val resources by catalog.online.revision.collectAsState()
    LaunchedEffect(source.data, catalogState.retry, resources) {
        selection = withContext(Dispatchers.IO) { catalog.online.select(source.data) }
    }
    return MergeCatalog(selection?.labels ?: catalogState.emptyLabels, online = selection)
}

@Composable
internal fun EditorSession.MergeReviewPage(
    first: MergeSource,
    second: MergeSource,
    changes: List<SaveModel.Difference>?,
    manual: Boolean,
    onBack: () -> Unit,
    active: Boolean,
) {
    val left = mergeCatalog(first)
    val right = mergeCatalog(second)
    val songs =
        if (changes == null) null
        else
            rememberComputed(changes, left.labels, right.labels) {
                mergeSongs(changes, left.labels, right.labels)
            }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val filter = debouncedQuery(query).trim()
    val matches = rememberFiltered(songs, filter) { entries, query ->
        entries.filter { it.matches(query) }
    }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    val search = rememberTopAppBarSearchState(active = searching)
    val list = rememberLazyListState()
    val results = rememberLazyListState()
    LaunchedEffect(filter) { results.requestScrollToItem(0) }
    fun closeSearch() {
        searching = false
        query = ""
    }
    BackHandler(enabled = active && searching && !dialogs.modalVisible) { closeSearch() }

    fun LazyListScope.rows(entries: List<MergeSong>?) {
        if (entries.isNullOrEmpty())
            item("empty") {
                Card(cardModifier) {
                    CardListGroup {
                        item {
                            BasicComponent(
                                title =
                                    localized(
                                        if (entries == null) R.string.loading_scores
                                        else R.string.no_matching_songs
                                    )
                            )
                        }
                    }
                }
            }
        items(entries.orEmpty(), key = { "merge:" + it.id }) { song ->
            fun catalogFor(id: String) =
                if (id in left.labels.titles || id !in right.labels.titles) left
                else right
            val row = song.changes.first().representative()
            val cover = catalogFor(row.song)
            val hasArt =
                cover.game != null ||
                    cover.online?.artwork(row.song, row.difficulty.toInt(), false) != null
            val open = expanded == song.id
            Card(cardModifier) {
                CardListGroup {
                    item {
                        BasicComponent(
                            title = song.title,
                            summary = song.artist,
                            startAction =
                                if (hasArt) {
                                    { Jacket(row, 54, cover.game, cover.online) }
                                } else null,
                            endActions = { ExpandableGroupArrow(expanded = open) },
                            modifier =
                                Modifier.pageTap(enabled = !busy) {
                                    expanded = if (open) null else song.id
                                },
                            onClick = null,
                        )
                    }
                }
                ExpandableGroupContent(expanded = open) {
                    for (diff in song.changes) key(diff.representative().key()) {
                        Card(
                            modifier =
                                Modifier.fillMaxWidth()
                                    .padding(start = 10.dp, end = 10.dp, bottom = 10.dp),
                            cornerRadius = COUIRoundCorner.Normal.M,
                            colors =
                                CardDefaults.defaultColors(
                                    color = COUITheme.colorScheme.container4
                                ),
                        ) {
                            MergeChart(
                                diff,
                                catalogFor(diff.representative().song).labels,
                                manual,
                                first.data.schemaVersion == second.data.schemaVersion,
                            )
                        }
                    }
                }
            }
        }
    }

    CouiPageScaffold(
        title = localized(if (manual) R.string.merge_manual else R.string.merge_conflicts_title),
        onBack = { if (searching) closeSearch() else onBack() },
        wide = isWideWindow(),
        topBarSearchState = search,
        listState = if (search.isResultsVisible) results else list,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { if (it) searching = true else closeSearch() },
                cancelText = localized(R.string.cancel),
                label = localized(R.string.search_song),
            )
        },
        overlays = { PageOverlays(active) },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (search.isContentVisible)
                CouiPageList(scope, Modifier.topAppBarSearchContent(search), list) { rows(songs) }
            if (search.isResultsVisible)
                CouiPageList(scope, Modifier.topAppBarSearchResults(search), results) {
                    rows(matches)
                }
        }
    }
}

@Composable
private fun EditorSession.MergeChart(
    diff: SaveModel.Difference,
    labels: ChartLabels,
    manual: Boolean,
    compatible: Boolean,
) {
    val row = diff.representative()
    val key = row.key()
    val chooseSecond =
        SaveModel.useIncoming(
            diff.first,
            diff.second,
            mergeState.mode.policy,
            if (manual) mergeState.choices[key] else null,
        )
    val chartTitle =
        labels.titles["${row.song}:${row.difficulty}"]?.takeUnless {
            it == labels.titles[row.song] || SongDisplay.variant(row) != null
        }
    CardListGroup {
        item {
            BasicComponent(
                title = labels.difficultyName(row),
                summary = chartTitle,
                titleColor =
                    BasicComponentDefaults.titleColor(
                        color = difficultyColor(labels.displayClass(row))
                    ),
            )
        }
        for (second in listOf(false, true)) item {
            val name = localized(if (second) R.string.merge_pick_b else R.string.merge_pick_a)
            val summary = scoreSummary(if (second) diff.second else diff.first)
            val checked = compatible && chooseSecond == second
            val selectable = manual && compatible && !busy
            MarkPreference(
                title = name,
                summary = summary,
                checked = checked,
                modifier = Modifier.semantics { selected = checked },
                enabled = selectable,
                titleColor =
                    BasicComponentDefaults.titleColor(
                        disabledColor = COUITheme.colorScheme.labelPrimary
                    ),
                summaryColor =
                    BasicComponentDefaults.summaryColor(
                        disabledColor = COUITheme.colorScheme.labelSecondary
                    ),
                onClick =
                    if (selectable)
                        debouncedClick {
                            saves.invalidateWrite()
                            mergeState.choices[key] = second
                        }
                    else null,
            )
        }
    }
}

private fun EditorSession.scoreSummary(r: SaveModel.Row?): String {
    if (r == null) return localized(R.string.unplayed)
    return localized(
        R.string.merge_score_summary,
        String.format(Locale.US, "%,d", r.score),
        r.grade(),
        clearLabel(r.clearType),
        r.pure,
        r.shiny,
        r.far,
        r.lost,
        r.health,
    )
}
