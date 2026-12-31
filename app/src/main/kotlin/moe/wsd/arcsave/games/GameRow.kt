package moe.wsd.arcsave.games

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.ArrowRight
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.ui.pageTap

@Composable
internal fun EditorSession.GameRow(
    game: RootAccess.Target?,
    title: String,
    modifier: Modifier = Modifier,
    summary: String? = game?.let { gameSubtitle(it) },
    enabled: Boolean = true,
    selected: Boolean = false,
    endActions: (@Composable RowScope.() -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    val colors = COUITheme.colorScheme
    // apk 图标按整行居中
    BasicComponent(
        modifier = if (onClick == null) modifier else modifier.pageTap(enabled, onClick = onClick),
        enabled = enabled,
        selected = selected,
        startAction = { if (game != null) GameIcon(game) },
        endActions = {
            endActions?.invoke(this)
            if (onClick != null)
                Icon(
                    COUIIcons.Basic.ArrowRight,
                    contentDescription = null,
                    modifier = Modifier.padding(start = 4.dp).size(width = 12.dp, height = 24.dp),
                    tint = if (enabled) colors.labelTertiary else colors.labelQuaternary,
                )
        },
    ) {
        Text(
            title,
            style = COUITheme.textStyles.headlineXS,
            color = if (enabled) colors.labelPrimary else colors.disabledNeutral,
        )
        if (summary != null)
            Text(
                summary,
                style = COUITheme.textStyles.bodyS,
                color = if (enabled) colors.labelSecondary else colors.disabledNeutral,
            )
    }
}

@Composable
private fun EditorSession.GameIcon(game: RootAccess.Target) {
    if (!gameState.hasVerifiedRoot) return
    val archive = gameState.metadata[game.key()]?.archive
    val bitmap =
        key(game.key(), archive) {
            produceState<ImageBitmap?>(null) {
                    value = gameState.icons.load(game, archive)?.asImageBitmap()
                }
                .value
        }
    if (bitmap != null)
        Image(
            bitmap,
            contentDescription = null,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)),
        )
    else
        Icon(
            COUIIcons.GridView,
            contentDescription = null,
            modifier = Modifier.size(48.dp),
            tint = COUITheme.colorScheme.labelSecondary,
        )
}
