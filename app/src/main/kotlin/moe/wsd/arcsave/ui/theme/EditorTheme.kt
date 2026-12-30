package moe.wsd.arcsave.ui.theme

import android.animation.ValueAnimator
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Window
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.HsvHueSlider
import io.github.suqi8.coui.kmp.basic.HsvSaturationSlider
import io.github.suqi8.coui.kmp.basic.HsvValueSlider
import io.github.suqi8.coui.kmp.layout.DialogButtonBarDefaults
import io.github.suqi8.coui.kmp.nav.transition.NavTransitions
import io.github.suqi8.coui.kmp.theme.*
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import moe.wsd.arcsave.settings.AppearanceState
import moe.wsd.arcsave.settings.ThemeMode
import moe.wsd.arcsave.ui.LocalCouiBlurEnabled
import moe.wsd.arcsave.ui.navigation.animationSpec

internal enum class AccentMode {
    SYSTEM,
    CUSTOM,
}

@Composable
private fun controllerFor(dark: Boolean, mode: AccentMode, custom: Int): ThemeController {
    if (mode == AccentMode.SYSTEM) {
        val colors = systemAccent(dark)
        return remember(dark, colors) {
            ThemeController(
                if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
                lightColors = colors,
                darkColors = colors,
            )
        }
    }
    val accent = Color(custom)
    return remember(dark, accent) {
        val family = COUIThemeColor.fromColor(accent)
        val ink = if (accent.luminance() > 0.179f) Color.Black else Color.White
        val base = if (dark) darkColorScheme(family) else lightColorScheme(family)
        val label =
            when {
                dark && accent.luminance() < 0.24f ->
                    androidx.compose.ui.graphics.lerp(accent, Color.White, 0.65f)
                !dark && accent.luminance() > 0.18f ->
                    androidx.compose.ui.graphics.lerp(accent, Color.Black, 0.45f)
                else -> accent
            }
        val colors =
            base.copy(
                onPrimary = ink,
                labelOnColor = ink,
                primaryText = label,
                primaryTextOnPopup = label,
                labelTheme = label,
                link = label,
            )
        ThemeController(
            if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light,
            lightColors = colors,
            darkColors = colors,
        )
    }
}

// 保持导航和文件操作只执行一次
private suspend fun Window.previousFrame(): ImageBitmap? {
    val width = decorView.width
    val height = decorView.height
    if (width <= 0 || height <= 0 || !decorView.isAttachedToWindow) return null
    val scale = minOf(1.0, kotlin.math.sqrt(3_000_000.0 / (width.toDouble() * height)))
    val bitmap =
        Bitmap.createBitmap(
            (width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888,
        )
    return suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(
                this,
                bitmap,
                { result ->
                    if (continuation.isActive) {
                        continuation.resume(
                            if (result == PixelCopy.SUCCESS) bitmap.asImageBitmap() else null
                        )
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        } catch (_: IllegalArgumentException) {
            continuation.resume(null)
        }
    }
}

@Composable
internal fun EditorTheme(
    window: Window,
    appearance: AppearanceState,
    content: @Composable () -> Unit,
) {
    val target =
        when (appearance.themeMode) {
            ThemeMode.LIGHT -> false
            ThemeMode.DARK -> true
            ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }
    val blurEnabled = LocalCouiBlurEnabled.current
    var dark by remember { mutableStateOf(target) }
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    val opacity = remember { Animatable(1f) }
    LaunchedEffect(target) {
        if (dark == target) return@LaunchedEffect
        val frame =
            if (blurEnabled && ValueAnimator.areAnimatorsEnabled() && window.decorView.isShown)
                withTimeoutOrNull(100L) { window.previousFrame() }
            else null
        opacity.snapTo(1f)
        previous = frame
        dark = target
        try {
            if (frame != null)
                opacity.animateTo(0f, NavTransitions.COUIPageMotion.programmatic.animationSpec())
        } finally {
            previous = null
        }
    }
    COUITheme(controller = controllerFor(dark, appearance.accentMode, appearance.customAccent)) {
        Box(
            Modifier.fillMaxSize().drawWithContent {
                drawContent()
                previous?.let {
                    drawImage(
                        it,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                        alpha = opacity.value,
                    )
                }
            }
        ) {
            content()
        }
    }
}

@Composable
internal fun AccentPicker(initial: Int, onChange: (Int) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(hsv[0]) }
    var saturation by remember { mutableFloatStateOf(hsv[1]) }
    var value by remember { mutableFloatStateOf(hsv[2]) }
    fun update() = onChange(Color.hsv(hue, saturation, value).toArgb())
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = DialogButtonBarDefaults.CellPaddingEdge, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.fillMaxWidth()
                .height(26.dp)
                .background(Color.hsv(hue, saturation, value), CircleShape)
        )
        HsvHueSlider(
            hue,
            {
                hue = it * 360f
                update()
            },
        )
        HsvSaturationSlider(
            hue,
            saturation,
            {
                saturation = it
                update()
            },
        )
        HsvValueSlider(
            hue,
            saturation,
            value,
            {
                value = it
                update()
            },
        )
    }
}
