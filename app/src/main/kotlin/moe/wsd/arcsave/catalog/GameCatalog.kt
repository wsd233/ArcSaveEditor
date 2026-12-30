package moe.wsd.arcsave.catalog

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile
import moe.wsd.arcsave.games.GamePackage
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.io.FileIO
import org.json.JSONObject

internal class GameCatalog(private val context: Context) {
    val online = OnlineCatalog(File(context.cacheDir, "official-songlist"))
    private val versions = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun rememberVersion(target: RootAccess.Target, version: String?) {
        if (!version.isNullOrBlank()) versions[target.key()] = version
    }

    fun version(target: RootAccess.Target): String? =
        try {
            context.packageManager.getPackageInfo(target.pkg, 0).versionName
        } catch (_: Exception) {
            versions[target.key()]
        }

    private fun cacheKey(target: RootAccess.Target): String =
        FileIO.sha256("catalog-v3:" + target.key() + ":" + (version(target) ?: "unknown"))

    private fun cacheDir() = File(context.cacheDir, "arcaea-catalog").apply { mkdirs() }

    private fun cachedTitles(target: RootAccess.Target): Map<String, String> =
        try {
            val file = File(cacheDir(), cacheKey(target) + ".json")
            if (file.length() !in 1..CatalogPaths.INDEX_LIMIT) emptyMap()
            else {
                val obj = JSONObject(file.readText())
                obj.keys()
                    .asSequence()
                    .associateWith { obj.optString(it) }
                    .filterValues { it.isNotBlank() }
            }
        } catch (_: Exception) {
            emptyMap()
        }

    private fun saveTitles(target: RootAccess.Target, titles: Map<String, String>) {
        try {
            val file = File(cacheDir(), cacheKey(target) + ".json")
            val tmp = File.createTempFile("title-", ".tmp", cacheDir())
            try {
                tmp.writeText(JSONObject(titles).toString())
                tmp.renameTo(file)
            } finally {
                tmp.delete()
            }
        } catch (_: Exception) {}
    }

    fun invalidateJackets(target: RootAccess.Target) =
        JacketDiskCache.invalidate(cacheDir(), cacheKey(target) + "-")

    private fun saveJacket(dest: File, bitmap: Bitmap, jpeg: ByteArray? = null) {
        try {
            val tmp = File.createTempFile("cover-", ".tmp", dest.parentFile)
            try {
                if (jpeg != null) tmp.writeBytes(jpeg)
                else
                    tmp.outputStream().use {
                        if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it)) return
                    }
                JacketDiskCache.publish(tmp, dest)
            } finally {
                tmp.delete()
            }
        } catch (_: Exception) {
            // 缓存写入失败时仍可显示已解码的曲绘。
        }
    }

    private fun apkPaths(target: RootAccess.Target): List<String> =
        try {
            val info = context.packageManager.getApplicationInfo(target.pkg, 0)
            listOf(info.sourceDir) + (info.splitSourceDirs?.toList() ?: emptyList())
        } catch (_: Exception) {
            emptyList()
        }

    private fun privateResource(
        target: RootAccess.Target,
        song: String,
        difficulty: Int,
    ): ByteArray? =
        try {
            ByteArrayOutputStream().use { out ->
                RootCatalog.readPrivate(target, song, difficulty, out)
                out.toByteArray()
            }
        } catch (_: Exception) {
            null
        }

    private fun rootApkResource(
        target: RootAccess.Target,
        song: String,
        difficulty: Int,
    ): ByteArray? =
        try {
            ByteArrayOutputStream().use { out ->
                RootCatalog.readBundled(target, song, difficulty, out)
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } catch (_: Exception) {
            null
        }

    private fun apkResource(target: RootAccess.Target, song: String, difficulty: Int): ByteArray? {
        val entries =
            try {
                CatalogPaths.apkEntries(song, difficulty)
            } catch (_: Exception) {
                return null
            }
        val limit = if (song.isEmpty()) CatalogPaths.INDEX_LIMIT else CatalogPaths.IMAGE_LIMIT
        for (apk in apkPaths(target)) {
            try {
                ZipFile(apk).use { zip ->
                    for (path in entries) {
                        val entry = zip.getEntry(path) ?: continue
                        if (entry.isDirectory || entry.size !in 1..limit) continue
                        ByteArrayOutputStream().use { out ->
                            zip.getInputStream(entry).use { FileIO.copy(it, out, limit) }
                            return out.toByteArray()
                        }
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun parse(raw: ByteArray?): Songlist {
        if (raw == null) return Songlist()
        return try {
            val doc = JSONObject(raw.toString(Charsets.UTF_8).removePrefix("\uFEFF"))
            Songlist.parse(doc, online = false)
        } catch (_: Exception) {
            Songlist()
        }
    }

    fun index(target: RootAccess.Target, privileged: Boolean): Songlist {
        val directBundled = parse(apkResource(target, "", -1))
        val bundled =
            if (directBundled.labels.titles.isEmpty() && privileged)
                parse(rootApkResource(target, "", -1))
            else directBundled
        val local = if (privileged) parse(privateResource(target, "", -1)) else Songlist()
        val isC = GamePackage.isStandaloneC(target.pkg, version(target))
        val primary = if (isC) bundled else local
        val fallback = if (isC) local else bundled
        val fresh = fallback.labels.titles + primary.labels.titles
        val merged = cachedTitles(target) + fresh
        if (fresh.isNotEmpty()) saveTitles(target, merged)
        // 新增成绩的谱面校验使用本次读取的 songlist
        val labels =
            ChartLabels(
                merged,
                fallback.labels.info + primary.labels.info,
                fallback.labels.artists + primary.labels.artists,
            )
        return Songlist(labels, primary.charts.ifEmpty { fallback.charts })
    }

    private fun decode(raw: ByteArray?): Bitmap? {
        if (raw == null || raw.isEmpty()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
        if (bounds.outWidth !in 1..8192 || bounds.outHeight !in 1..8192) return null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 512) sample *= 2
        return BitmapFactory.decodeByteArray(
            raw,
            0,
            raw.size,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        )
    }

    fun onlineJacket(path: String, revision: String): Bitmap? =
        runCatching {
                val file = File(cacheDir(), "online-" + FileIO.sha256("$revision:$path") + ".jpg")
                if (file.length() in 1..CatalogPaths.IMAGE_LIMIT) {
                    decode(file.readBytes())?.let {
                        file.setLastModified(System.currentTimeMillis())
                        return it
                    }
                }
                val jpeg = online.cover(path) ?: return null
                decode(jpeg)?.also { saveJacket(file, it, jpeg) }
            }
            .getOrNull()

    fun jacket(
        target: RootAccess.Target,
        privileged: Boolean,
        song: String,
        difficulty: Int,
    ): Bitmap? {
        return try {
            val file =
                File(
                    cacheDir(),
                    cacheKey(target) + "-" + FileIO.sha256("$song:$difficulty") + ".jpg",
                )
            if (file.length() in 1..CatalogPaths.IMAGE_LIMIT) {
                decode(file.readBytes())?.let {
                    file.setLastModified(System.currentTimeMillis())
                    return it
                }
            }
            val image =
                if (GamePackage.isStandaloneC(target.pkg, version(target))) {
                    decode(apkResource(target, song, difficulty))
                        ?: if (privileged)
                            (decode(rootApkResource(target, song, difficulty))
                                ?: decode(privateResource(target, song, difficulty)))
                        else null
                } else {
                    (if (privileged) decode(privateResource(target, song, difficulty)) else null)
                        ?: decode(apkResource(target, song, difficulty))
                        ?: if (privileged) decode(rootApkResource(target, song, difficulty))
                        else null
                }
            if (image != null) saveJacket(file, image)
            image
        } catch (_: Exception) {
            null
        }
    }
}
