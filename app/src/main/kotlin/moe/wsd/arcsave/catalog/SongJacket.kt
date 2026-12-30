package moe.wsd.arcsave.catalog

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.RootAccess
import moe.wsd.arcsave.scores.SaveModel

internal class ArtworkCache {
    var catalogRevision by mutableIntStateOf(0)
        private set

    fun invalidate() {
        catalogRevision++
        covers.evictAll()
        noCover.clear()
    }

    val coverDispatcher = Dispatchers.IO.limitedParallelism(2)
    val covers =
        object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap) = value.byteCount
        }
    val noCover = Collections.synchronizedSet(HashSet<String>())
}

internal fun EditorSession.hasJacket(row: SaveModel.Row, detail: Boolean) =
    catalogState.useLocal ||
        catalogState.onlineSelection?.artwork(row.song, row.difficulty.toInt(), detail) != null

@Composable
internal fun EditorSession.Jacket(
    r: SaveModel.Row,
    size: Int = 58,
    game: RootAccess.Target? = gameState.target.takeIf { catalogState.useLocal },
    selection: OnlineCatalog.Selection? = catalogState.onlineSelection,
) {
    val path = selection?.artwork(r.song, r.difficulty.toInt(), detail = size > 64)
    val artworkCache = catalogState.artwork
    val cacheKey =
        when {
            game != null ->
                "${game.key()}:${artworkCache.catalogRevision}:${r.song}:${r.difficulty}"
            path != null -> "online:${selection.revision}:$path"
            else -> return
        }
    val bitmap by
        key(cacheKey) {
            produceState<Bitmap?>(artworkCache.covers.get(cacheKey)) {
                if (value != null) return@produceState
                value =
                    withContext(artworkCache.coverDispatcher) {
                        artworkCache.covers.get(cacheKey)
                            ?: if (artworkCache.noCover.contains(cacheKey)) null
                            else {
                                val result =
                                    if (path != null) catalog.onlineJacket(path, selection.revision)
                                    else
                                        catalog.jacket(
                                            requireNotNull(game),
                                            true,
                                            r.song,
                                            r.difficulty.toInt(),
                                        )
                                if (result != null) artworkCache.covers.put(cacheKey, result)
                                else if (path == null) artworkCache.noCover.add(cacheKey)
                                result
                            }
                    }
            }
        }
    val jacketModifier = Modifier.size(size.dp).clip(RoundedCornerShape(12.dp))
    val image = bitmap
    if (image != null)
        Image(
            image.asImageBitmap(),
            contentDescription = localized(R.string.song_jacket),
            modifier = jacketModifier,
            contentScale = ContentScale.Crop,
        )
    else
        Box(
            jacketModifier.background(COUITheme.colorScheme.primary.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "♪",
                style = COUITheme.textStyles.headlineM,
                color = COUITheme.colorScheme.primaryText,
            )
        }
}
