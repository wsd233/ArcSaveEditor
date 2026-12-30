package moe.wsd.arcsave.save

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Download
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.R
import moe.wsd.arcsave.ui.*

@Composable
private fun backupSourceLabel(source: String?): String =
    when (source) {
        null -> stringResource(R.string.backup_all)
        SaveFiles.IMPORT -> stringResource(R.string.backup_import)
        SaveFiles.MERGE -> stringResource(R.string.backup_merge)
        else -> source
    }

@Composable
internal fun BackupsPage(
    directory: File,
    active: Boolean,
    busy: Boolean,
    modalVisible: Boolean,
    canCreate: Boolean,
    onBack: () -> Unit,
    onCreate: (() -> Unit) -> Unit,
    onRestore: (String) -> Unit,
    onExport: (List<String>, Uri) -> Unit,
    onPickerUnavailable: () -> Unit,
    onDelete: (List<String>, () -> Unit) -> Unit,
    overlays: @Composable () -> Unit,
) {
    var entries by remember { mutableStateOf<List<SaveFiles.Backup>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf<String?>(null) }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<Set<String>?>(null) }
    var pendingExport by rememberSaveable { mutableStateOf<List<String>?>(null) }
    var destination by rememberSaveable { mutableStateOf<Uri?>(null) }
    fun picked(uri: Uri?) {
        if (uri == null) pendingExport = null
        destination = uri
    }
    val single =
        rememberLauncherForActivityResult(
            remember { ActivityResultContracts.CreateDocument("application/octet-stream") },
            ::picked,
        )
    val archive =
        rememberLauncherForActivityResult(
            remember { ActivityResultContracts.CreateDocument("application/zip") },
            ::picked,
        )
    fun export(names: List<String>) {
        if (pendingExport != null || names.isEmpty()) return
        pendingExport = ArrayList(names)
        val launched =
            if (names.size == 1) single.launchPicker(names.single())
            else archive.launchPicker("ArcSaveEditor-backups.zip")
        if (!launched) {
            pendingExport = null
            onPickerUnavailable()
        }
    }
    LaunchedEffect(destination, busy, active) {
        val uri = destination ?: return@LaunchedEffect
        val names = pendingExport ?: return@LaunchedEffect
        if (active && !busy) {
            destination = null
            pendingExport = null
            selection = null
            onExport(names, uri)
        }
    }
    val state = rememberLazyListState()
    LaunchedEffect(active, revision) {
        if (!active) return@LaunchedEffect
        val files =
            withContext(Dispatchers.IO) { runCatching { SaveFiles.backups(directory) }.getOrNull() }
        failed = files == null
        entries = files.orEmpty()
        if (files != null && files.none { it.source == filter }) filter = null
    }
    val sources =
        remember(entries) {
            listOf<String?>(null) + entries.orEmpty().map { it.source }.distinct().sorted()
        }
    val visible =
        remember(entries, filter) {
            entries.orEmpty().filter { filter == null || it.source == filter }
        }
    val enabled = active && !busy && pendingExport == null
    val locale = LocalConfiguration.current.locales[0]
    val date =
        remember(locale) {
            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM, locale)
        }
    val card = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)
    val editing = selection != null
    val chosen = selection.orEmpty()
    val all = visible.isNotEmpty() && visible.all { it.name in chosen }
    fun exit() {
        selection = null
    }
    fun manage(name: String? = null) {
        expanded = null
        selection = if (name == null) emptySet() else setOf(name)
    }
    fun remove(names: List<String>) {
        onDelete(names) {
            exit()
            expanded = null
            revision++
        }
    }
    BackHandler(enabled = active && editing && !modalVisible) { if (!busy) exit() }
    val bar = COUITheme.colorScheme.bar.copy(alpha = 1f)
    CouiPageScaffold(
        title =
            when {
                !editing -> stringResource(R.string.backup_and_restore)
                chosen.isEmpty() -> stringResource(R.string.select_items)
                else -> pluralStringResource(R.plurals.selected_items, chosen.size, chosen.size)
            },
        subtitle =
            if (editing || entries == null || failed) ""
            else pluralStringResource(R.plurals.backup_count, visible.size, visible.size),
        wide = isWideWindow(),
        listState = state,
        onBack = if (editing) null else onBack,
        overlays = overlays,
        navigationOverride =
            if (editing) {
                {
                    ToolbarTextButton(
                        text = stringResource(R.string.done),
                        enabled = enabled,
                        onClick = debouncedClick { exit() },
                        backgroundColor = bar,
                    )
                }
            } else null,
        actions = {
            if (editing) {
                ToolbarTextButton(
                    text = stringResource(if (all) R.string.deselect_all else R.string.select_all),
                    enabled = enabled,
                    backgroundColor = bar,
                    onClick =
                        debouncedClick {
                            selection =
                                if (all) emptySet() else visible.mapTo(linkedSetOf()) { it.name }
                        },
                )
            } else {
                val create: () -> Unit = {
                    onCreate {
                        filter = null
                        expanded = null
                        revision++
                        state.requestScrollToItem(0)
                    }
                }
                MoreMenu(
                    options =
                        listOf(
                            stringResource(R.string.backup_new) to create.takeIf { canCreate },
                            stringResource(R.string.edit_mode) to
                                if (visible.isEmpty()) null else ({ manage() }),
                        ),
                    enabled = enabled,
                )
            }
        },
        floatingBar = true,
        bottomBar = {
            val actionable = enabled && chosen.isNotEmpty()
            FloatingEditToolbar(visible = editing, materialEffect = LocalCouiBlurEnabled.current) {
                FloatingEditToolbarItem(
                    icon = COUIIcons.Download,
                    label = stringResource(R.string.backup_export),
                    enabled = actionable,
                    onClick = debouncedClick { export(chosen.toList()) },
                )
                FloatingEditToolbarItem(
                    icon = COUIIcons.Delete,
                    label = stringResource(R.string.delete),
                    enabled = actionable,
                    onClick = debouncedClick { remove(chosen.toList()) },
                )
            }
        },
    ) { scope ->
        CouiPageList(scope, state = state) {
            if (entries.isNullOrEmpty()) {
                if (entries != null)
                    item("empty") {
                        Card(card) {
                            BasicComponent(
                                title =
                                    stringResource(
                                        if (failed) R.string.backup_read_failed
                                        else R.string.backup_empty
                                    )
                            )
                        }
                    }
            } else {
                item("source") {
                    Card(card) {
                        CardListGroup {
                            item {
                                PageDropdown(
                                    title = stringResource(R.string.backup_source),
                                    items = sources.map { backupSourceLabel(it) },
                                    selectedIndex = sources.indexOf(filter).coerceAtLeast(0),
                                    enabled = enabled && !editing,
                                    onSelectedIndexChange = {
                                        filter = sources[it]
                                        expanded = null
                                    },
                                )
                            }
                        }
                    }
                }
                items(visible, key = { it.name }) { entry ->
                    val open = expanded == entry.name
                    Card(card) {
                        CardListGroup {
                            item {
                                val size =
                                    Formatter.formatShortFileSize(LocalContext.current, entry.size)
                                BasicComponent(
                                    title = date.format(Date(entry.modified)),
                                    summary = "${backupSourceLabel(entry.source)} $size",
                                    endActions = {
                                        if (editing)
                                            Checkbox(
                                                state =
                                                    if (entry.name in chosen) ToggleableState.On
                                                    else ToggleableState.Off,
                                                enabled = enabled,
                                                onClick = null,
                                            )
                                        else ExpandableGroupArrow(expanded = open, size = 22.dp)
                                    },
                                    modifier =
                                        Modifier.pageTap(
                                            enabled,
                                            onLongClick =
                                                if (editing) null
                                                else {
                                                    { manage(entry.name) }
                                                },
                                        ) {
                                            if (editing)
                                                selection =
                                                    if (entry.name in chosen) chosen - entry.name
                                                    else chosen + entry.name
                                            else expanded = if (open) null else entry.name
                                        },
                                )
                            }
                        }
                        ExpandableGroupContent(expanded = open) {
                            BackupActions(
                                entry.name,
                                enabled && !editing,
                                restore = { onRestore(entry.name) },
                                export = { export(listOf(entry.name)) },
                                delete = { remove(listOf(entry.name)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupActions(
    name: String,
    enabled: Boolean,
    restore: () -> Unit,
    export: () -> Unit,
    delete: () -> Unit,
) {
    val colors = COUITheme.colorScheme
    Column(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(name, style = COUITheme.textStyles.bodyS, color = colors.labelSecondary)
        @Composable
        fun buttons(modifier: Modifier) {
            val button = modifier.pageButton(enabled)
            TextButton(
                text = stringResource(R.string.backup_restore),
                enabled = enabled,
                onClick = debouncedClick(restore),
                modifier = button,
                minWidth = 0.dp,
                insideMargin = PaddingValues(4.dp),
                colors = ButtonDefaults.textButtonColorsPrimary(),
                material = ButtonMaterial.Primary,
            )
            TextButton(
                text = stringResource(R.string.backup_export),
                enabled = enabled,
                onClick = debouncedClick(export),
                modifier = button,
                minWidth = 0.dp,
                insideMargin = PaddingValues(4.dp),
                material = ButtonMaterial.Secondary,
            )
            TextButton(
                text = stringResource(R.string.delete),
                enabled = enabled,
                onClick = debouncedClick(delete),
                modifier = button,
                minWidth = 0.dp,
                insideMargin = PaddingValues(4.dp),
                colors =
                    ButtonDefaults.textButtonColors(
                        textColor = colors.error,
                        disabledTextColor = colors.errorDisabled,
                    ),
                material = ButtonMaterial.Secondary,
            )
        }
        val fontScale = LocalDensity.current.fontScale
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth < (245 * fontScale).dp)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    buttons(Modifier.fillMaxWidth())
                }
            else
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    buttons(Modifier.weight(1f))
                }
        }
    }
}
