package moe.wsd.arcsave.catalog

import java.io.ByteArrayOutputStream
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import moe.wsd.arcsave.BuildConfig
import moe.wsd.arcsave.io.FileIO
import moe.wsd.arcsave.save.SaveDb
import org.json.JSONObject

internal class OnlineCatalog(
    private val directory: File,
    private val fetch: (String, Long) -> ByteArray = ::download,
) {
    class Selection(
        val match: CatalogPolicy.Match,
        private val songlist: Songlist = Songlist(),
        val revision: String = "",
    ) {
        val charts = songlist.charts
        val labels = songlist.labels

        fun artwork(id: String, difficulty: Int, detail: Boolean): String? {
            if (match != CatalogPolicy.Match.OFFICIAL) return null
            val song = songlist.jackets[id] ?: return null
            val override = difficulty in song.overrides && difficulty.toString() in song.variants
            if (!override && "base" !in song.variants) return null
            return CatalogPolicy.artworkPath(id, difficulty, override, detail)
        }
    }

    private val endpoints =
        listOf(
            "https://arc.wsd233.top/v1/",
            "https://cdn.jsdelivr.net/gh/wsd233/ArcAssets@main/public/v1/",
            "https://raw.githubusercontent.com/wsd233/ArcAssets/main/public/v1/",
        )
    private val blockedUntil = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // 同一来源失败后暂停请求
    private fun <T> request(
        path: String,
        limit: Long,
        backoff: Boolean = true,
        validate: (ByteArray) -> T,
    ): T? {
        for (base in endpoints) {
            if (backoff && (blockedUntil[base] ?: 0L) > System.currentTimeMillis()) continue
            try {
                val result = validate(fetch(base + path, limit))
                blockedUntil.remove(base)
                return result
            } catch (_: Exception) {
                if (backoff) blockedUntil[base] = System.currentTimeMillis() + 30_000L
            }
        }
        return null
    }

    data class Revision(val version: String, val songs: Int, val images: Int) {
        init {
            require(version.matches(Regex("""[0-9]{1,9}(?:[.][0-9]{1,9}){1,3}c?""")))
            require(songs >= MIN_SONGS && images > 0)
        }

        fun olderThan(other: Revision): Boolean {
            val parts = version.removeSuffix("c").split('.')
            val otherParts = other.version.removeSuffix("c").split('.')
            for (index in 0 until maxOf(parts.size, otherParts.size)) {
                val part = parts.getOrNull(index)?.toInt() ?: 0
                val otherPart = otherParts.getOrNull(index)?.toInt() ?: 0
                val diff = part - otherPart
                if (diff != 0) return diff < 0
            }
            return songs < other.songs
        }

        val key
            get() = "$version-$songs-$images"
    }

    private class Snapshot(songlist: Songlist, val time: Long, revision: String) {
        val ids = songlist.jackets.keys
        val official = Selection(CatalogPolicy.Match.OFFICIAL, songlist, revision)
    }

    private val file = File(directory, "intl.json")
    private val installed = MutableStateFlow<Revision?>(null)
    val revision = installed.asStateFlow()
    @Volatile var autoUpdate = true
    private var snapshot: Snapshot? = null
    private var lastAttempt = 0L

    fun select(data: SaveDb.Data): Selection {
        if (data.rows.isEmpty()) return Selection(CatalogPolicy.Match.UNKNOWN)
        val ids = data.rows.values.mapTo(hashSetOf()) { it.song }
        val index = load() ?: return Selection(CatalogPolicy.Match.UNKNOWN)
        val match = CatalogPolicy.classify(ids, index.ids, fresh(index.time))
        return if (match == CatalogPolicy.Match.OFFICIAL) index.official else Selection(match)
    }

    private fun cached(): Snapshot? {
        snapshot?.let {
            return it
        }
        if (!file.isFile) return null
        return runCatching {
                require(file.length() in 1..CatalogPaths.INDEX_LIMIT)
                val doc = JSONObject(file.readText())
                val songlist = parse(doc)
                val key = doc.optString("_revision", "")
                val saved =
                    runCatching { songlist.revision(key.substringBefore('-')) }
                        .getOrNull()
                        ?.takeIf { it.key == key }
                Snapshot(songlist, file.lastModified(), key).also {
                    snapshot = it
                    installed.value = saved
                }
            }
            .getOrNull()
    }

    private fun latest(): Revision? =
        request("version.json", 4096L, backoff = false) { raw ->
            val doc = JSONObject(raw.toString(Charsets.UTF_8))
            val result =
                Revision(doc.getString("version"), doc.getInt("songs"), doc.getInt("images"))
            // 镜像版本可能落后于本地 songlist
            installed.value?.let { require(!result.olderThan(it)) }
            result
        }

    @Synchronized
    fun checkForUpdate(): Revision? {
        cached()
        return latest()
    }

    @Synchronized
    fun install(update: Revision): Boolean {
        val current = cached()
        if (update == installed.value) return true
        if (installed.value?.let { update.olderThan(it) } == true) return false
        val result = downloadIndex(update, current, manual = true) ?: return false
        lastAttempt = result.time
        return true
    }

    fun initialize(force: Boolean = false) {
        load(force)
    }

    @Synchronized
    private fun load(force: Boolean = false): Snapshot? {
        val current = cached()
        val now = System.currentTimeMillis()
        if (!autoUpdate || (!force && now - lastAttempt in 0L until 60_000L)) return current
        lastAttempt = now
        val update = latest() ?: return current
        if (!autoUpdate || (current != null && fresh(current.time) && update == installed.value))
            return current
        return downloadIndex(update, current, manual = false) ?: current
    }

    private fun downloadIndex(update: Revision, current: Snapshot?, manual: Boolean): Snapshot? {
        val result =
            request("songlist.json", CatalogPaths.INDEX_LIMIT, backoff = !manual) { raw ->
                val doc = JSONObject(raw.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
                val songlist = parse(doc)
                require(songlist.revision(update.version) == update)
                require(current == null || songlist.jackets.keys.containsAll(current.ids))
                doc to songlist
            } ?: return null
        val (doc, songlist) = result
        if (!manual && !autoUpdate) return null
        return runCatching {
                directory.mkdirs()
                val tmp = File.createTempFile("index-", ".tmp", directory)
                try {
                    tmp.writeText(doc.put("_revision", update.key).toString())
                    require(tmp.length() <= CatalogPaths.INDEX_LIMIT)
                    if (!manual && !autoUpdate) return null
                    check(tmp.renameTo(file))
                } finally {
                    tmp.delete()
                }
                Snapshot(songlist, file.lastModified(), update.key).also {
                    snapshot = it
                    installed.value = update
                }
            }
            .getOrNull()
    }

    fun cover(path: String): ByteArray? {
        if (!artworkPath.matches(path)) return null
        return request("songs/$path", CatalogPaths.IMAGE_LIMIT) { raw ->
            require(
                raw.size >= 4 &&
                    raw[0] == 0xff.toByte() &&
                    raw[1] == 0xd8.toByte() &&
                    raw[raw.size - 2] == 0xff.toByte() &&
                    raw.last() == 0xd9.toByte()
            )
            raw
        }
    }

    companion object {
        private const val MIN_SONGS = 575
        private val artworkPath = Regex("[A-Za-z0-9_-]{1,128}/(base|[0-9]{1,2})_(256|512)[.]jpg")

        private fun fresh(time: Long) = System.currentTimeMillis() - time in 0L until 86_400_000L

        private fun parse(doc: JSONObject): Songlist {
            require(doc.getJSONArray("songs").length() >= MIN_SONGS)
            return Songlist.parse(doc, online = true)
        }

        private fun Songlist.revision(version: String) =
            Revision(version, jackets.size, jackets.values.sumOf { it.variants.size } * 2)

        private fun download(path: String, limit: Long): ByteArray {
            val connection = URL(path).openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 3000
                connection.readTimeout = 6000
                connection.setRequestProperty(
                    "User-Agent",
                    "ArcSaveEditor/" + BuildConfig.VERSION_NAME,
                )
                require(connection.responseCode == 200 && connection.contentLengthLong <= limit)
                return ByteArrayOutputStream().use { out ->
                    connection.inputStream.use { FileIO.copy(it, out, limit) }
                    out.toByteArray()
                }
            } finally {
                connection.disconnect()
            }
        }
    }
}
