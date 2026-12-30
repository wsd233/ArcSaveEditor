package moe.wsd.arcsave.home

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.ui.CouiPageContentScope
import moe.wsd.arcsave.ui.CouiPageList
import moe.wsd.arcsave.ui.cardModifier
import moe.wsd.arcsave.ui.showMessage

internal fun EditorSession.log(message: String) {
    val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
    logs.add("[$time] $message")
    if (logs.size > 1000) logs.removeAt(0)
}

internal fun EditorSession.logException(message: Int, error: Throwable, detail: String = "") {
    val type = error.javaClass.simpleName.ifEmpty { error.javaClass.name }
    val suffix = if (detail.isEmpty()) "" else " $detail"
    log("${localized(message)} ($type)$suffix")
}

internal fun EditorSession.notifyResult(message: String) {
    log(message)
    showMessage(message)
}

@Composable
internal fun EditorSession.ConsoleCard(
    modifier: Modifier,
    text: AnnotatedString,
    scrollable: Boolean = false,
) {
    Card(modifier, insideMargin = PaddingValues(16.dp)) {
        SelectionContainer {
            Text(
                text = text,
                modifier =
                    if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier,
                style = COUITheme.textStyles.bodyS.copy(fontFamily = FontFamily.Monospace),
                color = COUITheme.colorScheme.labelPrimary,
            )
        }
    }
}

@Composable
internal fun EditorSession.LogContent(scope: CouiPageContentScope, state: LazyListState) {
    CouiPageList(scope, state = state) {
        item("console") {
            val lines = logs.toList()
            if (lines.isEmpty()) {
                ConsoleCard(cardModifier, AnnotatedString(localized(R.string.logs_empty)))
            } else {
                Card(cardModifier, insideMargin = PaddingValues(16.dp)) {
                    SelectionContainer {
                        Column {
                            // 从最早的日志开始分块，未达到上限时只需更新最新的一块
                            val blocks = remember(lines) { lines.chunked(32) }
                            for (index in blocks.indices.reversed()) {
                                key(index) { LogBlock(blocks[index]) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogBlock(lines: List<String>) {
    val muted = COUITheme.colorScheme.labelSecondary
    val content =
        remember(lines, muted) {
            buildAnnotatedString {
                lines.asReversed().forEachIndexed { index, line ->
                    if (index > 0) append("\n")
                    val end = line.indexOf(']')
                    if (line.startsWith("[") && end >= 0) {
                        withStyle(SpanStyle(color = muted)) { append(line.substring(0, end + 1)) }
                        append(line.substring(end + 1))
                    } else append(line)
                }
            }
        }
    Text(
        text = content,
        style = COUITheme.textStyles.bodyS.copy(fontFamily = FontFamily.Monospace),
        color = COUITheme.colorScheme.labelPrimary,
    )
}

internal fun EditorSession.writeLog(uri: Uri) {
    val snapshot = logs.joinToString("\n", postfix = "\n")
    job({
        val stream = activity.contentResolver.openOutputStream(uri, "wt") ?: throw IOException()
        stream.use { it.write(snapshot.toByteArray()) }
    }) {
        notifyResult(localized(R.string.logs_exported))
    }
}

internal fun EditorSession.exportLogs() {
    if (logs.isEmpty() || busy) return
    val time = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date())
    pickers.exportLog("ArcSaveEditor-$time.log")
}
