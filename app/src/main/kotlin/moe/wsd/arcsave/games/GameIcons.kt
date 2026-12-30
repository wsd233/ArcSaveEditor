package moe.wsd.arcsave.games

import android.content.Context
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class GameIcons(private val context: Context) {
    private val cache = LruCache<String, Bitmap>(64)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)

    private fun file(game: RootAccess.Target) =
        File(context.filesDir, "game-icons/${game.user}-${game.pkg}.png")

    private fun bitmap(game: RootAccess.Target, archive: ApplicationInfo?): Bitmap? {
        cache.get(game.key())?.let {
            return it
        }
        val manager = context.packageManager
        val icon =
            runCatching {
                    val drawable =
                        if (archive != null) manager.getApplicationIcon(archive)
                        else manager.getApplicationIcon(game.pkg)
                    drawable.toBitmap(96, 96)
                }
                .getOrNull()
                ?: runCatching { BitmapFactory.decodeFile(file(game).path) }.getOrNull()
        if (icon != null) cache.put(game.key(), icon)
        return icon
    }

    suspend fun load(game: RootAccess.Target, archive: ApplicationInfo?) =
        cache.get(game.key()) ?: withContext(dispatcher) { bitmap(game, archive) }

    suspend fun save(game: RootAccess.Target, archive: ApplicationInfo?) {
        withContext(dispatcher) {
            val icon = bitmap(game, archive) ?: return@withContext
            runCatching {
                val output = file(game)
                output.parentFile?.mkdirs()
                output.outputStream().use { icon.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    suspend fun remove(games: List<RootAccess.Target>) {
        withContext(dispatcher) {
            games.forEach { game ->
                cache.remove(game.key())
                file(game).delete()
            }
        }
    }

    fun clear() = cache.evictAll()
}
