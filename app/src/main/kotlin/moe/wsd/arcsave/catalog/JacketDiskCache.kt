package moe.wsd.arcsave.catalog

import java.io.File

// 本地和在线曲绘共用一个目录。页面重建后仍使用同一把锁和容量统计。
internal object JacketDiskCache {
    private const val LIMIT = 48L * 1024 * 1024
    private const val TRIM_TO = 44L * 1024 * 1024
    private var directory: File? = null
    private var bytes = 0L

    @Synchronized
    fun invalidate(dir: File, prefix: String) {
        directory = null
        dir.listFiles()?.forEach {
            if (it.name.startsWith(prefix) && it.name.endsWith(".jpg")) it.delete()
        }
    }

    @Synchronized
    fun publish(temp: File, dest: File) {
        val dir = requireNotNull(dest.parentFile)
        val size = temp.length()
        if (size == 0L) return
        val previous = dest.length()
        if (!temp.renameTo(dest)) return
        if (dir == directory) {
            bytes += size - previous
            if (bytes in 0..LIMIT) return
        }

        // 首次写入或超限时重新统计，批量腾出空间，避免满缓存后每次写入都扫描。
        directory = null
        val files = dir.listFiles { _, name -> name.endsWith(".jpg") } ?: return
        bytes = files.sumOf { it.length() }
        if (bytes > LIMIT) {
            val oldest = files.map { it to it.lastModified() }.sortedBy { it.second }
            for ((file, _) in oldest) {
                if (bytes <= TRIM_TO) break
                if (file == dest) continue
                val length = file.length()
                if (file.delete()) bytes -= length
            }
        }
        directory = dir
    }
}
