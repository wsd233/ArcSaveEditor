package moe.wsd.arcsave.scores

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.theme.COUITheme

private enum class ScoreTone(val ink: Color, val highlight: Color) {
    Past(Color(0xFF006F7D), Color(0xFF66DFEA)),
    Present(Color(0xFF396D22), Color(0xFF9BDC77)),
    Future(Color(0xFF832864), Color(0xFFD85DB1)),
    Beyond(Color(0xFFA60622), Color(0xFFFF4052)),
    Eternal(Color(0xFF685284), Color(0xFFCBB0EA)),
    Inscribed(Color(0xFF3C449B), Color(0xFF7885F3)),
}

@Composable
internal fun difficultyColor(displayClass: Long): Color {
    val scheme = COUITheme.colorScheme
    val tone = ScoreTone.entries.getOrNull(displayClass.toInt())
    val dark = scheme.isDark
    return when {
        tone == null -> scheme.labelPrimary
        dark -> tone.highlight
        else -> tone.ink
    }
}

@Composable
internal fun ScoreCard(
    modifier: Modifier,
    displayClass: Long,
    content: @Composable ColumnScope.(Color) -> Unit,
) {
    Card(modifier) { content(difficultyColor(displayClass)) }
}
