package moe.wsd.arcsave.ui.theme

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Build
import android.provider.Settings
import android.util.TypedValue
import android.util.Xml
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.suqi8.coui.kmp.theme.*
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.R
import org.xmlpull.v1.XmlPullParser

private const val SETTINGS = "com.android.settings"

@Composable
internal fun systemAccent(dark: Boolean): Colors {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val configuration = LocalConfiguration.current
    val colors by
        produceState<Colors?>(null, context, lifecycle, configuration, dark) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                value = withContext(Dispatchers.IO) { resolveAccent(context, dark) }
            }
        }
    return colors?.takeIf { it.isDark == dark }
        ?: if (dark) darkColorScheme() else lightColorScheme()
}

private fun resolveAccent(context: Context, dark: Boolean): Colors {
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val vendor = runCatching { colorOsPalette(context, base) }.getOrNull()
    if (vendor != null) return vendor

    val id = if (dark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
    val accent = runCatching { context.getColor(id) }.getOrNull() ?: return base
    if (accent ushr 24 != 255) return base
    return base.withThemeColor(COUIThemeColor.fromColor(Color(accent)))
}

private fun hasColorOsTheme() =
    listOf("OPPO", "OnePlus", "realme", "OPlus").any {
        it.equals(Build.MANUFACTURER, ignoreCase = true) ||
            it.equals(Build.BRAND, ignoreCase = true)
    }

private fun colorOsPalette(context: Context, base: Colors): Colors? {
    val dark = base.isDark
    val config =
        Configuration(context.resources.configuration).apply {
            uiMode =
                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
    val material =
        runCatching {
                Settings.System.getString(context.contentResolver, "material_color_value")
                    ?.toLongOrNull()
            }
            .getOrNull()
    val systemUi =
        runCatching {
                ColorOsAccent.parse(
                    Settings.Secure.getString(context.contentResolver, "sysui_type_accent_color")
                )
            }
            .getOrDefault(0)
    if (material == null && systemUi == 0 && !hasColorOsTheme()) return null
    val settings =
        runCatching {
                context
                    .createPackageContext(SETTINGS, 0)
                    .createConfigurationContext(config)
                    .resources
            }
            .getOrNull()
    val custom = material != null && ColorOsAccent.custom(material)
    if (custom || material == null) {
        val local =
            runCatching {
                    context
                        .createConfigurationContext(config)
                        .getColor(R.color.couiSingleFirstNormal)
                }
                .getOrDefault(0)
        val resolved =
            if (custom && settings != null)
                runCatching {
                        val id = settings.getIdentifier("couiSingleFirstNormal", "color", SETTINGS)
                        if (id != 0) settings.getColor(id, null) else 0
                    }
                    .getOrDefault(0)
            else 0
        val override = if (custom && local == 0) readCustomColor(context, dark) else local
        val accent =
            ColorOsAccent.choose(
                override,
                resolved,
                COUIThemeColors.SingleFirst.tokens(dark).primary.toArgb(),
                systemUi,
            )
        if (accent != 0) return base.withThemeColor(COUIThemeColor.fromColor(Color(accent)))
        if (custom) return null
    }
    val native =
        settings?.let { runCatching { SettingsPalette(it).read(base, material) }.getOrNull() }
    if (native != null) return native
    if (systemUi != 0) return base.withThemeColor(COUIThemeColor.fromColor(Color(systemUi)))
    return null
}

private fun readCustomColor(context: Context, dark: Boolean): Int {
    val user = context.applicationInfo.uid / 100000
    val directory = File("/data/oplus/uxres/uxcolor", if (user == 0) "" else user.toString())
    fun read(name: String): Int =
        runCatching {
                File(directory, name).inputStream().buffered().use { input ->
                    val xml = Xml.newPullParser()
                    xml.setInput(input, null)
                    while (xml.next() != XmlPullParser.END_DOCUMENT) {
                        if (
                            xml.eventType == XmlPullParser.START_TAG &&
                                xml.name == "color" &&
                                xml.getAttributeValue(null, "name") == "couiSingleFirstNormal"
                        ) {
                            return@use ColorOsAccent.parse(xml.nextText())
                        }
                    }
                    0
                }
            }
            .getOrDefault(0)
    if (dark)
        read("ux_custom_color_night.xml")
            .takeIf { it != 0 }
            ?.let {
                return it
            }
    return read("ux_custom_color.xml")
}

private fun Resources.Theme.color(id: Int): Color? {
    if (id == 0) return null
    val value = TypedValue()
    if (!resolveAttribute(id, value, true)) return null
    if (value.resourceId != 0) {
        runCatching { Color(resources.getColorStateList(value.resourceId, this).defaultColor) }
            .getOrNull()
            ?.let {
                return it
            }
    }
    return if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT)
        Color(value.data)
    else null
}

// 配色数组和索引位对应 ColorOS 的 COUIThemeOverlay
private class SettingsPalette(private val resources: Resources) {
    private val theme = resources.newTheme()

    private fun id(type: String, name: String) = resources.getIdentifier(name, type, SETTINGS)

    private fun color(name: String) = theme.color(id("attr", name))

    private fun entry(array: Int, index: Int): Int {
        if (array == 0 || index < 0) return 0
        val items = resources.obtainTypedArray(array)
        return try {
            if (index < items.length()) items.getResourceId(index, 0) else 0
        } finally {
            items.recycle()
        }
    }

    private fun overlay(material: Long): Int {
        val kind = (material ushr 16).toInt() and 0xff
        val index = material.toInt() and 0xffff
        val identity = TypedValue()
        val attr = id("attr", "couiThemeIdentifier")
        val slot =
            if (attr != 0 && theme.resolveAttribute(attr, identity, true)) identity.data - 1 else 0
        return when (kind) {
            1 -> {
                val onePlus = Build.MANUFACTURER.equals("OnePlus", ignoreCase = true)
                val patched =
                    if (onePlus) entry(id("array", "coui_theme_arrays_single_patch_p"), index)
                    else 0
                if (patched != 0) patched else entry(id("array", "coui_theme_arrays_single"), index)
            }
            4 -> entry(id("array", "coui_theme_arrays_default_patch"), slot)
            0,
            16 -> entry(entry(id("array", "coui_theme_arrays_ids"), index - 1), slot)
            else -> 0
        }
    }

    fun read(base: Colors, material: Long?): Colors? {
        val style = id("style", if (base.isDark) "AppBaseDarkTheme" else "AppBaseTheme")
        if (style == 0 || id("attr", "couiColorPrimary") == 0) return null
        theme.applyStyle(style, true)
        val overlay = material?.let(::overlay) ?: 0
        if (overlay != 0) theme.applyStyle(overlay, true)
        else if (material != null && material != 0L) return null
        val primary = color("couiColorPrimary") ?: return null
        val palette = base.withThemeColor(COUIThemeColor.fromColor(primary))
        val label = color("couiColorLabelTheme") ?: primary
        val ink = color("couiColorLabelOnColor") ?: palette.labelOnColor
        return palette.copy(
            primaryText = color("couiColorPrimaryText") ?: label,
            primaryTextOnPopup = color("couiColorPrimaryTextOnPopup") ?: label,
            labelTheme = label,
            link = label,
            labelOnColor = ink,
            onPrimary = ink,
            secondary = color("couiColorSecondary") ?: palette.secondary,
            containerTheme = color("couiColorContainerTheme") ?: palette.containerTheme,
            containerThemeHalftone =
                color("couiColorContainerThemeHalftone") ?: palette.containerThemeHalftone,
            disable = color("couiColorDisable") ?: palette.disable,
            focus = color("couiColorFocus") ?: palette.focus,
            focusOutline = color("couiColorFocusOutline") ?: palette.focusOutline,
        )
    }
}
