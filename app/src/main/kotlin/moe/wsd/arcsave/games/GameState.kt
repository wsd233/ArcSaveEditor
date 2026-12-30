package moe.wsd.arcsave.games

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.*
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Job

internal class GameState(context: Context, private val prefs: SharedPreferences) {
    private val packageName = context.packageName
    val metadata = ConcurrentHashMap<String, InstalledChoice>()
    val icons = GameIcons(context.applicationContext)
    var target by mutableStateOf(RootAccess.DEFAULT)
        private set
    var registered by mutableStateOf<List<RootAccess.Target>>(emptyList())
        private set

    var uid by mutableIntStateOf(-1)
        private set
    var pendingRequest by mutableStateOf<RootRequest?>(null)
    var rootCheck: Job? = null
    val rootCheckPending
        get() = pendingRequest != null

    // 恢复前台时保留上次授权状态
    val hasVerifiedRoot
        get() = RootAccess.hasVerifiedRoot(uid)

    val canUseGames
        get() = RootAccess.canUseGames(uid, rootCheckPending)

    val hasSelectedGame
        get() = contains(target) && prefs.contains("targetPackage")

    fun contains(game: RootAccess.Target) = registered.any { it.key() == game.key() }

    fun setRoot(granted: Boolean) {
        uid = if (granted) 0 else -1
        if (!granted) {
            icons.clear()
            metadata.clear()
        }
        prefs.edit().putBoolean("rootWasGranted", granted).apply()
    }

    private fun parseTargetKey(key: String): RootAccess.Target? =
        runCatching {
                val parts = key.split(":", limit = 2)
                require(parts.size == 2 && parts[1] != packageName)
                RootAccess.Target(parts[1], parts[0].toInt())
            }
            .getOrNull()

    fun restore() {
        try {
            target =
                RootAccess.Target(
                    prefs.getString("targetPackage", null) ?: GamePackage.DEFAULT,
                    prefs.getInt("targetUser", 0),
                )
        } catch (_: Exception) {
            target = RootAccess.DEFAULT
            clearSavedSelection()
        }
        registered =
            prefs.getStringSet("registeredGames", null).orEmpty()
                .mapNotNull { parseTargetKey(it) }
                .sortedBy { it.key() }
    }

    fun register(game: RootAccess.Target, label: String) {
        registered = registered + game
        prefs
            .edit()
            .putString("gameLabel:${game.key()}", label)
            .putString("gameVersion:${game.key()}", metadata[game.key()]?.version)
            .apply()
        persistRegisteredGames()
    }

    fun remove(keys: Set<String>) {
        registered = registered.filterNot { it.key() in keys }
        persistRegisteredGames()
    }

    private fun persistRegisteredGames() {
        prefs.edit().putStringSet("registeredGames", registered.map { it.key() }.toSet()).apply()
    }

    fun select(game: RootAccess.Target) {
        target = game
        prefs.edit().putString("targetPackage", game.pkg).putInt("targetUser", game.user).apply()
    }

    fun clearSavedSelection() {
        prefs.edit().remove("targetPackage").remove("targetUser").apply()
    }
}
