package moe.wsd.arcsave.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.anim.couiSpring
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.layout.ProgressDialogDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.ui.PageColumn

private val commitHash = Regex("[0-9a-f]{40}")
private val heading = Regex("^#{1,6} +")
private val bullet = Regex("^[-*+] +")
private val link = Regex("""\[([^\]]+)]\([^)]+\)""")

@Composable
internal fun EditorSession.UpdateNotes(apk: UpdateApk?, progress: () -> Int?) {
    var height by remember { mutableIntStateOf(0) }
    // 退出时固定当前高度
    val size =
        if (dialogs.modalVisible || height == 0)
            Modifier.onSizeChanged { height = it.height }
                .animateContentSize(couiSpring(response = 0.32f))
        else Modifier.height(with(LocalDensity.current) { height.toDp() }).clipToBounds()
    Box(Modifier.fillMaxWidth().then(size)) {
        if (apk == null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                RotatingProgressIndicator()
            }
        } else {
            Column(Modifier.padding(horizontal = DialogDefaults.insideMargin.width)) {
                UpdateStatus(apk, progress())
                UpdateLog(apk)
            }
        }
    }
}

@Composable
private fun EditorSession.UpdateStatus(apk: UpdateApk, progress: Int?) {
    Text(
        when (progress) {
            null -> "ArcSaveEditor ${apk.label}"
            100 -> localized(R.string.update_verifying)
            else -> localized(R.string.update_progress, progress)
        },
        modifier = Modifier.padding(top = 8.dp),
        style = COUITheme.textStyles.bodyS,
        color = COUITheme.colorScheme.labelSecondary,
    )
    Box(Modifier.fillMaxWidth().height(12.dp), contentAlignment = Alignment.Center) {
        if (progress != null)
            LinearProgressIndicator(
                progress = progress / 100f,
                colors = ProgressDialogDefaults.progressColors(),
                height = ProgressDialogDefaults.ProgressHeight,
            )
    }
}

@Composable
private fun EditorSession.UpdateLog(apk: UpdateApk) {
    val notes =
        when {
            apk.notes.isBlank() -> localized(R.string.update_no_notes)
            apk.run > 0 && commitHash.matches(apk.notes) ->
                localized(R.string.update_commit, apk.notes.take(7))
            else -> apk.notes
        }
    val lines = remember(notes) { notes.lines().map { it.trim() }.filter { it.isNotEmpty() } }
    PageColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 8.dp)) {
        items(lines) { line -> UpdateNoteLine(line) }
    }
}

@Composable
private fun UpdateNoteLine(line: String) {
    if (line == "---" || line == "***") {
        HorizontalDivider(Modifier.padding(vertical = 12.dp))
        return
    }
    val title = heading.containsMatchIn(line)
    val text =
        remember(line) {
            line.replace(heading, "")
                .replace(bullet, "• ")
                .replace(link, "$1")
                .replace("**", "")
                .replace("`", "")
        }
    Text(
        text,
        modifier = Modifier.padding(top = if (title) 10.dp else 4.dp),
        style = if (title) COUITheme.textStyles.headlineXS else COUITheme.textStyles.bodyM,
    )
}
