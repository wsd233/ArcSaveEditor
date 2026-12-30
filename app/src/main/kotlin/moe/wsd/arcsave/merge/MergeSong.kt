package moe.wsd.arcsave.merge

import java.util.Locale
import moe.wsd.arcsave.catalog.ChartLabels
import moe.wsd.arcsave.scores.SaveModel
import moe.wsd.arcsave.scores.SongDisplay
import moe.wsd.arcsave.scores.displayTitle

internal class MergeSong(
    val id: String,
    val title: String,
    val artist: String?,
    val changes: List<SaveModel.Difference>,
    private val terms: Set<String>,
) {
    fun matches(query: String) = terms.any { it.contains(query, ignoreCase = true) }
}

internal fun mergeSongs(
    changes: List<SaveModel.Difference>,
    first: ChartLabels,
    second: ChartLabels,
): List<MergeSong> =
    changes
        .groupBy { SongDisplay.groupId(it.representative().song) }
        .map { (id, charts) ->
            val terms = buildSet {
                add(id)
                for (source in listOf(first, second)) {
                    source.titles[id]?.let(::add)
                    source.artist(id)?.let(::add)
                    for (chart in charts) {
                        val row = chart.representative()
                        add(row.song)
                        add(displayTitle(row, source.titles))
                        source.artist(row.song, row.difficulty)?.let(::add)
                    }
                }
            }
            MergeSong(
                id,
                SongDisplay.groupTitle(id, first.titles[id] ?: second.titles[id], id),
                first.artist(id) ?: second.artist(id),
                charts.sortedWith(compareBy(SongDisplay.ORDER) { it.representative() }),
                terms,
            )
        }
        .sortedWith(compareBy({ it.title.lowercase(Locale.ROOT) }, { it.id }))
