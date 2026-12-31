package moe.wsd.arcsave.settings

import android.app.LocaleManager
import android.content.SharedPreferences
import android.os.LocaleList
import androidx.compose.runtime.*
import moe.wsd.arcsave.R
import moe.wsd.arcsave.ui.theme.AccentMode

internal enum class ThemeMode(val code: Int, val label: Int) {
    SYSTEM(0, R.string.follow_system),
    LIGHT(1, R.string.theme_light),
    DARK(2, R.string.theme_dark),
}

internal enum class AppLanguage(val tag: String, val label: String? = null) {
    SYSTEM(""),
    CHINESE("zh-CN", "简体中文"),
    ENGLISH("en", "English"),
}

internal class AppearanceState(
    private val prefs: SharedPreferences,
    private val localeManager: LocaleManager?,
) {
    private val storedTheme =
        prefs
            .getInt("themeMode", ThemeMode.SYSTEM.code)
            .coerceIn(ThemeMode.SYSTEM.code, ThemeMode.DARK.code)
    var themeMode by mutableStateOf(ThemeMode.entries.first { it.code == storedTheme })
        private set

    private val storedAccent = prefs.getString("accentMode", null)
    var accentMode by
        mutableStateOf(
            AccentMode.entries.firstOrNull { it.name == storedAccent } ?: AccentMode.SYSTEM
        )
        private set

    var customAccent by mutableIntStateOf(prefs.getInt("customAccent", 0xFF0080FF.toInt()))
        private set

    var language by mutableStateOf(AppLanguage.SYSTEM)
        private set

    var languageAvailable by mutableStateOf(false)
        private set

    init {
        if (storedAccent != null && storedAccent != accentMode.name)
            prefs.edit().remove("accentMode").apply()
        refreshLanguage()
    }

    fun selectTheme(mode: ThemeMode) {
        themeMode = mode
        prefs.edit().putInt("themeMode", mode.code).apply()
    }

    fun saveAccent(mode: AccentMode, color: Int = customAccent) {
        customAccent = color
        accentMode = mode
        prefs.edit().putString("accentMode", mode.name).putInt("customAccent", color).apply()
    }

    fun refreshLanguage() {
        val locales = runCatching { localeManager?.applicationLocales }.getOrNull()
        languageAvailable = locales != null
        val current = locales?.get(0)?.language
        language =
            AppLanguage.entries.firstOrNull { it.tag.substringBefore('-') == current }
                ?: AppLanguage.SYSTEM
    }

    fun selectLanguage(requested: AppLanguage): Boolean {
        val manager = localeManager ?: return false
        return runCatching {
                manager.applicationLocales = LocaleList.forLanguageTags(requested.tag)
            }
            .onSuccess { language = requested }
            .isSuccess
    }
}
