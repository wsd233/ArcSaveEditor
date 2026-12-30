package moe.wsd.arcsave.catalog

import moe.wsd.arcsave.scores.SaveModel
import org.json.JSONArray
import org.json.JSONObject

internal data class ChartInfo(val level: String, val inscribed: Boolean, val artist: String?)

internal data class ChartLabels(
    val titles: Map<String, String> = emptyMap(),
    val info: Map<String, ChartInfo> = emptyMap(),
    val artists: Map<String, String> = emptyMap(),
) {
    fun artist(song: String, difficulty: Long? = null): String? =
        difficulty?.let { info["$song:$it"]?.artist } ?: artists[song]

    private fun chart(row: SaveModel.Row) = info["${row.song}:${row.difficulty}"]

    // INS 与 BYD 共用 ratingClass 3
    fun displayClass(row: SaveModel.Row): Long =
        when {
            chart(row)?.inscribed == true -> 5L
            SaveModel.isChartDifficulty(row.difficulty) -> row.difficulty
            else -> -1L
        }

    fun difficultyName(row: SaveModel.Row): String {
        val chart = chart(row)
        val name = if (chart?.inscribed == true) "Inscribed" else row.difficultyName()
        return if (chart == null) name else "$name ${chart.level}"
    }
}

internal class Songlist(
    val labels: ChartLabels = ChartLabels(),
    val charts: Map<String, Set<Long>> = emptyMap(),
    val jackets: Map<String, Jackets> = emptyMap(),
) {
    class Jackets(val overrides: Set<Int>, val variants: Set<String>)

    companion object {
        private val languages = listOf("en", "zh-Hans", "zh_CN", "zh-CN", "zh", "ja", "jp", "ko")

        fun parse(doc: JSONObject, online: Boolean): Songlist =
            Parser(online).read(doc.getJSONArray("songs"))
    }

    // 本地允许跳过损坏的条目，在线更新必须整份通过校验。
    private class Parser(private val online: Boolean) {
        private val titles = mutableMapOf<String, String>()
        private val artists = mutableMapOf<String, String>()
        private val info = mutableMapOf<String, ChartInfo>()
        private val charts = mutableMapOf<String, Set<Long>>()
        private val jackets = mutableMapOf<String, Jackets>()

        fun read(songs: JSONArray): Songlist {
            for (i in 0 until songs.length()) {
                val song = songs.entry(i) ?: continue
                val id = song.optString("id", "")
                if (!CatalogPolicy.validSongId(id)) {
                    require(!online)
                    continue
                }
                val deleted = song.optBoolean("deleted")
                val title = song.localizedTitle()
                val difficulties = song.optJSONArray("difficulties")
                if (online) {
                    require(id !in titles)
                    require(deleted || (title != null && (difficulties?.length() ?: 0) > 0))
                }
                titles[id] = title ?: if (online) id else song.optString("title").ifBlank { id }
                song.artistName()?.let { artists[id] = it }
                val overrides = readCharts(id, deleted, difficulties)
                // 下架歌曲也保留一条记录，供在线存档识别和曲绘数量校验使用。
                if (online) jackets[id] = song.jackets(deleted, overrides)
            }
            return Songlist(ChartLabels(titles, info, artists), charts, jackets)
        }

        private fun readCharts(id: String, deleted: Boolean, list: JSONArray?): Set<Int> {
            if (list == null) return emptySet()
            val available = linkedSetOf<Long>()
            val overrides = mutableSetOf<Int>()
            for (i in 0 until list.length()) {
                val chart = list.entry(i) ?: continue
                val diff = chart.optInt("ratingClass", -1)
                if (!CatalogPolicy.shouldIndexChart(diff, chart.optString("hidden_until"))) continue
                val rating = chart.optInt("rating", -1)
                if (rating < 0 && !online) continue
                val key = "$id:$diff"
                chart.localizedTitle()?.let { titles[key] = it }
                if (online && chart.optBoolean("jacketOverride")) overrides += diff
                if (rating < 0) continue
                val level =
                    when {
                        rating == 0 -> "?"
                        chart.optBoolean("ratingPlus") -> "$rating+"
                        else -> rating.toString()
                    }
                val inscribed = diff == 3 && chart.optInt("ratingClassAlias") == 1
                info[key] = ChartInfo(level, inscribed, chart.artistName())
                if (CatalogPolicy.canOfferChart(deleted, diff, rating)) available.add(diff.toLong())
            }
            if (available.isNotEmpty()) charts[id] = available
            return overrides
        }

        private fun JSONArray.entry(index: Int) =
            if (online) getJSONObject(index) else optJSONObject(index)

        private fun JSONObject.localizedTitle(): String? {
            val names = optJSONObject("title_localized") ?: return null
            return languages.firstNotNullOfOrNull {
                names.optString(it, "").takeIf(String::isNotBlank)
            }
        }

        private fun JSONObject.artistName() =
            (opt("artist") as? String)?.trim()?.takeIf { it.isNotEmpty() }

        private fun JSONObject.jackets(deleted: Boolean, overrides: Set<Int>): Jackets {
            val list = optJSONArray("jackets")
            val variants =
                when {
                    list != null ->
                        buildSet { for (i in 0 until list.length()) add(list.getString(i)) }
                    deleted -> emptySet()
                    else -> overrides.mapTo(mutableSetOf("base")) { it.toString() }
                }
            return Jackets(overrides, variants)
        }
    }
}
