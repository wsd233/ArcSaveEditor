package moe.wsd.arcsave.games

import android.content.pm.ApplicationInfo
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.catalog.Songlist
import moe.wsd.arcsave.home.log
import moe.wsd.arcsave.ui.confirm

internal data class InstalledChoice(
    val target: RootAccess.Target,
    val label: String,
    val version: String?,
    val archive: ApplicationInfo?,
)

internal fun EditorSession.gameLabel(game: RootAccess.Target): String =
    if (!gameState.hasVerifiedRoot) game.pkg
    else
        gameState.metadata[game.key()]?.label
            ?: prefs.getString("gameLabel:${game.key()}", null)
            ?: runCatching {
                    activity.packageManager
                        .getApplicationLabel(
                            activity.packageManager.getApplicationInfo(game.pkg, 0)
                        )
                        .toString()
                        .takeIf { it.isNotBlank() }
                }
                .getOrNull()
            ?: game.pkg

internal fun EditorSession.gameSubtitle(
    game: RootAccess.Target,
    version: String? =
        if (!gameState.hasVerifiedRoot) null
        else
            gameState.metadata[game.key()]?.version
                ?: catalog.version(game)
                ?: prefs.getString("gameVersion:${game.key()}", null),
): String {
    val meta = version?.takeIf { it.isNotBlank() }?.let { "${game.pkg} ($it)" } ?: game.pkg
    return "$meta\n" + localized(R.string.android_user, game.user)
}

internal suspend fun EditorSession.installedChoices(): List<InstalledChoice> {
    if (!gameState.canUseGames) return emptyList()
    val installed = RootGameDiscovery.listLaunchers(gameState.uid, gameState.rootCheckPending)
    val collator = java.text.Collator.getInstance()
    val result = LinkedHashMap<String, InstalledChoice>()
    for (item in installed) {
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (!gameState.canUseGames) return emptyList()
        val game = item.target
        if (game.pkg == activity.packageName || game.key() in result) continue
        val installedInfo =
            runCatching { activity.packageManager.getPackageInfo(game.pkg, 0) }.getOrNull()
        val info =
            installedInfo
                ?: item.apkPath?.let { path ->
                    runCatching {
                            activity.packageManager.getPackageArchiveInfo(path, 0)?.also {
                                it.applicationInfo?.apply {
                                    sourceDir = path
                                    publicSourceDir = path
                                }
                            }
                        }
                        .getOrNull()
                }
        val app = info?.applicationInfo
        val label =
            app?.let {
                    runCatching { activity.packageManager.getApplicationLabel(it).toString() }
                        .getOrNull()
                }
                ?.takeIf { it.isNotBlank() } ?: game.pkg
        result[game.key()] =
            InstalledChoice(
                game,
                label,
                info?.versionName,
                if (installedInfo == null) app else null,
            )
        catalog.rememberVersion(game, info?.versionName)
    }
    if (!gameState.canUseGames) return emptyList()
    gameState.metadata.putAll(result)
    return result.values.sortedWith { first, second ->
        val labelOrder = collator.compare(first.label, second.label)
        if (labelOrder != 0) labelOrder else first.target.user.compareTo(second.target.user)
    }
}

internal fun EditorSession.registerGame(game: RootAccess.Target, label: String) {
    if (!gameState.canUseGames || gameState.contains(game) || game.pkg == activity.packageName)
        return
    gameState.register(game, label)
    activity.lifecycleScope.launch {
        gameState.icons.save(game, gameState.metadata[game.key()]?.archive)
    }
    log(localized(R.string.game_added, label))
}

internal fun EditorSession.removeGames(keys: Set<String>, after: () -> Unit) {
    val removedGames = gameState.registered.filter { it.key() in keys }
    if (!gameState.canUseGames || removedGames.isEmpty() || busy) return
    confirm(
        localized(R.string.remove_game),
        quantity(R.plurals.remove_games_summary, removedGames.size),
        requiresRoot = true,
    ) {
        val wasSelected =
            gameState.hasSelectedGame && removedGames.any { it.key() == gameState.target.key() }
        gameState.remove(keys)
        activity.lifecycleScope.launch { gameState.icons.remove(removedGames) }
        if (wasSelected) {
            saves.cancelRead()
            catalogState.localIndex = Songlist()
            catalogState.artwork.invalidate()
            gameState.clearSavedSelection()
        } else saves.invalidateWrite()
        after()
    }
}

internal fun EditorSession.adoptTarget(game: RootAccess.Target, index: Songlist) {
    gameState.select(game)
    catalogState.localIndex = index
    catalogState.artwork.invalidate()
}
