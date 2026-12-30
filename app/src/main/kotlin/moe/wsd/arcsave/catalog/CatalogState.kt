package moe.wsd.arcsave.catalog

import androidx.compose.runtime.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.games.GameState
import moe.wsd.arcsave.save.SaveDb
import moe.wsd.arcsave.save.SaveState

internal class CatalogState(
    private val games: GameState,
    private val saves: SaveState,
    private val catalog: GameCatalog,
) {
    val artwork = ArtworkCache()
    val emptyLabels = ChartLabels()
    var localIndex by mutableStateOf(Songlist())
    var retry by mutableIntStateOf(0)
    private var onlineResult by mutableStateOf<Pair<SaveDb.Data, OnlineCatalog.Selection>?>(null)
    val source
        get() =
            CatalogPolicy.source(
                games.hasVerifiedRoot,
                games.hasSelectedGame,
                games.rootCheckPending,
            )

    val useOnline
        get() = source == CatalogPolicy.Source.ONLINE

    val useLocal
        get() = source == CatalogPolicy.Source.LOCAL

    val onlineSelection
        get() = onlineResult?.takeIf { it.first === saves.working && useOnline }?.second

    val labels
        get() = if (useLocal) localIndex.labels else onlineSelection?.labels ?: emptyLabels

    val charts
        get() = if (useLocal) localIndex.charts else onlineSelection?.charts.orEmpty()

    @Composable
    fun ObserveCatalogSelection() {
        val data = saves.working
        val enabled = useOnline
        val resources by catalog.online.revision.collectAsState()
        LaunchedEffect(data, enabled, retry, resources) {
            if (!enabled || data == null) {
                onlineResult = null
            } else {
                val result = withContext(Dispatchers.IO) { catalog.online.select(data) }
                if (saves.working === data && useOnline) onlineResult = data to result
            }
        }
    }
}
