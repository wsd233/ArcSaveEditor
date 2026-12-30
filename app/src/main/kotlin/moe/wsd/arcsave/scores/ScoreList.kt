package moe.wsd.arcsave.scores

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.state.ToggleableState
import io.github.suqi8.coui.kmp.basic.*
import java.util.Locale
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.Jacket
import moe.wsd.arcsave.catalog.hasJacket
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.save.SaveDb
import moe.wsd.arcsave.save.backup
import moe.wsd.arcsave.save.cancelPendingRead
import moe.wsd.arcsave.save.writeWorking
import moe.wsd.arcsave.ui.*
import moe.wsd.arcsave.ui.navigation.couiFade

internal class ScoreState(val drafts: MutableMap<String, Draft>) {
    var showUnplayed by mutableStateOf(false)
    var lastSongClick = 0L
    var batchMode by mutableStateOf(false)
    val selectedKeys = mutableStateMapOf<String, Boolean>()

    fun reconcileDrafts(data: SaveDb.Data) {
        drafts.entries.removeAll { (key, draft) ->
            val saved = data.rows[key]
            if (draft.isNew) saved != null else !draft.initial.same(saved)
        }
    }
}

internal fun EditorSession.enterBatch(keys: List<String> = emptyList()) {
    if (busy) return
    cancelPendingRead()
    if (!scores.batchMode) scores.selectedKeys.clear()
    scores.batchMode = true
    keys.forEach { scores.selectedKeys[it] = true }
}

internal fun EditorSession.exitBatch() {
    scores.batchMode = false
    scores.selectedKeys.clear()
}

internal fun EditorSession.toggleSelection(keys: List<String>) {
    if (keys.isEmpty()) return
    val all = keys.all { scores.selectedKeys[it] == true }
    keys.forEach { if (all) scores.selectedKeys.remove(it) else scores.selectedKeys[it] = true }
}

internal fun EditorSession.deleteWorkingScores(keys: Set<String>, after: () -> Unit = {}) {
    val old = saves.working ?: return
    val real = keys.filter { old.rows.containsKey(it) }.toSet()
    if (busy || real.isEmpty()) return
    cancelPendingRead()
    confirm(localized(R.string.delete_scores), quantity(R.plurals.delete_confirm, real.size)) {
        if (saves.working !== old) return@confirm
        job({
            backup(old)
            val remaining = LinkedHashMap(old.rows).apply { real.forEach { remove(it) } }
            val result = SaveDb.Data(remaining, old.schemaVersion)
            writeWorking(result)
            result
        }) {
            saves.edit(it)
            real.forEach { key ->
                scores.drafts.remove(key)
                scores.selectedKeys.remove(key)
            }
            notifyResult(quantity(R.plurals.deleted_scores, real.size))
            after()
        }
    }
}

@Composable
internal fun EditorSession.ScoreContent(
    scope: CouiPageContentScope,
    state: LazyListState,
    resultsState: LazyListState,
    searchState: TopAppBarSearchState,
    entries: List<SongGroup>?,
    results: List<SongGroup>?,
    onSong: (String) -> Unit,
) {
    val hasData = saves.working != null
    // 可见曲目共用一次淡入淡出，平时不创建每行的选择动画
    val selection = updateTransition(scores.batchMode, label = "selection")
    val alpha = selection.animateFloat({ couiFade }, label = "alpha") { if (it) 1f else 0f }
    val checkboxAlpha = if (selection.currentState || selection.targetState) alpha else null
    Box(Modifier.fillMaxSize()) {
        if (searchState.isContentVisible)
            CouiPageList(scope, Modifier.topAppBarSearchContent(searchState), state = state) {
                songItems(this, entries, onSong, hasData, checkboxAlpha)
            }
        if (searchState.isResultsVisible)
            CouiPageList(
                scope,
                Modifier.topAppBarSearchResults(searchState),
                state = resultsState,
            ) {
                songItems(this, results, onSong, hasData, checkboxAlpha)
            }
    }
}

internal data class SongGroup(
    val id: String,
    val title: String,
    val rows: List<SaveModel.Row>,
    val charts: List<SaveModel.Row>,
) {
    val sortTitle = title.lowercase(Locale.ROOT)
    val keys = rows.map { it.key() }
}

internal typealias PlayedSongs = Map<String, List<SaveModel.Row>>

@Composable
internal fun EditorSession.rememberPlayedSongs(): PlayedSongs? {
    val data = saves.working ?: return null
    return rememberComputed(data) { data.rows.values.groupBy { SongDisplay.groupId(it.song) } }
}

@Composable
internal fun EditorSession.rememberSongs(played: PlayedSongs?): List<SongGroup>? {
    if (saves.working == null) return emptyList()
    if (played == null) return null
    val titles = catalogState.labels.titles
    val charts = catalogState.charts
    val includeUnplayed = scores.showUnplayed
    return rememberComputed(played, titles, charts, includeUnplayed) {
        groupSongs(played, titles, charts, includeUnplayed)
    }
}

internal fun filterSongs(
    entries: List<SongGroup>,
    titles: Map<String, String>,
    search: String,
): List<SongGroup> {
    val query = search.lowercase(Locale.ROOT).trim()
    if (query.isEmpty()) return entries
    return entries.filter { song ->
        song.id.lowercase(Locale.ROOT).contains(query) ||
            song.sortTitle.contains(query) ||
            song.charts.any { row ->
                row.song.contains(query, ignoreCase = true) ||
                    displayTitle(row, titles).contains(query, ignoreCase = true)
            }
    }
}

private fun groupSongs(
    played: PlayedSongs,
    titles: Map<String, String>,
    charts: Map<String, Set<Long>>,
    includeUnplayed: Boolean,
): List<SongGroup> {
    val ids =
        if (includeUnplayed) played.keys + charts.keys.map { SongDisplay.groupId(it) }
        else played.keys

    val groups =
        ids.mapNotNull { id ->
            val rows = played[id].orEmpty().sortedWith(SongDisplay.ORDER)
            val visible =
                if (includeUnplayed) SongDisplay.charts(id, rows, charts, emptyList()) else rows
            if (visible.isEmpty()) return@mapNotNull null
            val name = SongDisplay.groupTitle(id, titles[id], displayTitle(visible.first(), titles))
            SongGroup(id, name, rows, visible)
        }
    val byName = compareBy<SongGroup>({ it.sortTitle }, { it.id })
    return groups.sortedWith(byName)
}

private fun EditorSession.songItems(
    list: LazyListScope,
    groups: List<SongGroup>?,
    onSong: (String) -> Unit,
    hasData: Boolean,
    checkboxAlpha: State<Float>?,
) =
    with(list) {
        if (groups.isNullOrEmpty())
            item("empty") {
                Card(cardModifier) {
                    CardListGroup {
                        item {
                            BasicComponent(
                                title =
                                    if (groups == null) localized(R.string.loading_scores)
                                    else if (hasData) localized(R.string.no_matching_songs)
                                    else localized(R.string.no_scores)
                            )
                        }
                    }
                }
            }
        items(groups.orEmpty(), key = { it.id }) { song ->
            Card(cardModifier) {
                CardListGroup {
                    item {
                        val jacket = song.rows.firstOrNull() ?: song.charts.first()
                        val keys = song.keys
                        val enabled = !busy && (!scores.batchMode || keys.isNotEmpty())
                        val tap =
                            Modifier.pageTap(
                                enabled = enabled,
                                onLongClick =
                                    if (keys.isNotEmpty()) {
                                        { enterBatch(keys) }
                                    } else null,
                                onClick = {
                                    if (scores.batchMode) toggleSelection(keys) else onSong(song.id)
                                },
                            )
                        BasicComponent(
                            modifier = tap,
                            title = song.title,
                            summary =
                                catalogState.labels.artist(song.id)
                                    ?: catalogState.labels.artist(jacket.song),
                            startAction =
                                if (hasJacket(jacket, false)) {
                                    { Jacket(jacket, 54) }
                                } else null,
                            endActions = {
                                if (checkboxAlpha != null) {
                                    val count = keys.count { scores.selectedKeys[it] == true }
                                    Checkbox(
                                        modifier =
                                            Modifier.graphicsLayer { alpha = checkboxAlpha.value },
                                        state =
                                            if (count == 0) ToggleableState.Off
                                            else if (count == keys.size) ToggleableState.On
                                            else ToggleableState.Indeterminate,
                                        onClick = null,
                                        enabled = enabled,
                                    )
                                }
                            },
                            enabled = enabled,
                            onClick = null,
                        )
                    }
                }
            }
        }
    }
