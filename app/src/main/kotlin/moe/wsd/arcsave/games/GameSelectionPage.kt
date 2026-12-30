package moe.wsd.arcsave.games

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.basic.Check
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.errorMessage
import moe.wsd.arcsave.save.cancelPendingRead
import moe.wsd.arcsave.ui.*
import moe.wsd.arcsave.ui.navigation.couiFade

@Composable
internal fun EditorSession.GameSelectionPage(
    onSelect: (RootAccess.Target) -> Unit,
    onAdd: () -> Unit,
    onBack: () -> Unit,
    active: Boolean,
) {
    val games = gameState.registered
    val state = rememberLazyListState()
    var selection by rememberSaveable { mutableStateOf<List<String>?>(null) }
    val editing = selection != null
    val gameKeys = remember(games) { games.mapTo(linkedSetOf()) { it.key() } }
    val selectedKeys = remember(selection, gameKeys) { selection.orEmpty().intersect(gameKeys) }
    fun exit() {
        selection = null
    }
    fun toggle(key: String) {
        if (busy) return
        val keys = selection ?: return
        selection = if (key in keys) keys - key else keys + key
    }
    fun enter(key: String? = null) {
        if (busy) return
        cancelPendingRead()
        val keys = selection.orEmpty()
        selection = if (key == null || key in keys) keys else keys + key
    }
    val allSelected = gameKeys.isNotEmpty() && selectedKeys.size == gameKeys.size
    BackHandler(enabled = active && editing && !dialogs.modalVisible) { if (!busy) exit() }
    val title =
        if (!editing) localized(R.string.select_game)
        else if (selectedKeys.isEmpty()) localized(R.string.select_items)
        else quantity(R.plurals.selected_items, selectedKeys.size)
    CouiPageScaffold(
        title = title,
        onBack =
            if (editing) {
                null
            } else onBack,
        wide = isWideWindow(),
        listState = state,
        floatingBar = true,
        overlays = { PageOverlays(active) },
        navigationOverride =
            if (editing) {
                {
                    ToolbarTextButton(
                        text = localized(R.string.done),
                        onClick = debouncedClick { exit() },
                        backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
                    )
                }
            } else null,
        actions = {
            if (editing) {
                ToolbarTextButton(
                    text =
                        localized(if (allSelected) R.string.deselect_all else R.string.select_all),
                    enabled = games.isNotEmpty() && !busy,
                    onClick =
                        debouncedClick {
                            selection = if (allSelected) emptyList() else gameKeys.toList()
                        },
                    backgroundColor = COUITheme.colorScheme.bar.copy(alpha = 1f),
                )
            } else {
                MoreMenu(
                    listOf(
                        localized(R.string.add_game) to { if (!busy) onAdd() },
                        localized(R.string.edit_mode) to { enter() },
                    )
                )
            }
        },
        bottomBar = {
            FloatingEditToolbar(visible = editing, materialEffect = LocalCouiBlurEnabled.current) {
                FloatingEditToolbarItem(
                    onClick = debouncedClick { removeGames(selectedKeys) { exit() } },
                    icon = COUIIcons.Delete,
                    label = localized(R.string.delete),
                    enabled = editing && selectedKeys.isNotEmpty() && !busy,
                )
            }
        },
    ) { scope ->
        CouiPageList(scope, state = state) {
            if (games.isEmpty())
                item("empty") {
                    Card(cardModifier) {
                        CardListGroup {
                            item {
                                PageArrow(
                                    title = localized(R.string.add_game),
                                    enabled = !busy,
                                    onClick = onAdd,
                                )
                            }
                        }
                    }
                }
            else
                items(games, key = { it.key() }) { game ->
                    val gameKey = game.key()
                    val current = gameState.hasSelectedGame && gameKey == gameState.target.key()
                    val selectable = gameState.canUseGames && !busy
                    Card(cardModifier) {
                        CardListGroup {
                            item {
                                BasicComponent(
                                    title = gameLabel(game),
                                    summary = gameSubtitle(game),
                                    selected = current && !editing,
                                    startAction = { GameIcon(game) },
                                    endActions = {
                                        AnimatedContent(
                                            targetState = editing,
                                            transitionSpec = {
                                                (fadeIn(couiFade) togetherWith fadeOut(couiFade))
                                                    .using(null)
                                            },
                                            label = "game_selection",
                                        ) {
                                            if (it)
                                                Checkbox(
                                                    state =
                                                        if (gameKey in selectedKeys)
                                                            ToggleableState.On
                                                        else ToggleableState.Off,
                                                    onClick = null,
                                                    enabled = !busy,
                                                )
                                            else if (saves.readingGameKey == gameKey)
                                                RotatingProgressIndicator()
                                            else if (current)
                                                Icon(
                                                    COUIIcons.Basic.Check,
                                                    contentDescription =
                                                        localized(R.string.active_game),
                                                    tint = COUITheme.colorScheme.primaryText,
                                                )
                                        }
                                    },
                                    enabled = selectable,
                                    onClick = null,
                                    modifier =
                                        Modifier.pageTap(
                                            enabled = selectable,
                                            allowRapidTaps = !editing,
                                            onLongClick = { enter(gameKey) },
                                            onClick = {
                                                if (editing) toggle(gameKey) else onSelect(game)
                                            },
                                        ),
                                )
                            }
                        }
                    }
                }
        }
    }
}

@Composable
internal fun EditorSession.AddGamePage(
    onAdd: (RootAccess.Target, String) -> Unit,
    onBack: () -> Unit,
    active: Boolean,
) {
    var apps by remember { mutableStateOf<List<InstalledChoice>?>(null) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val state = rememberTopAppBarSearchState(active = searching)
    val listState = rememberLazyListState()
    val resultsState = rememberLazyListState()
    LaunchedEffect(active, gameState.canUseGames) {
        if (!active || !gameState.canUseGames || apps != null) return@LaunchedEffect
        try {
            val choices = withContext(Dispatchers.IO) { installedChoices() }
            if (gameState.canUseGames) apps = choices
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: RootAccess.Denied) {
            setRootGranted(false)
        } catch (e: Exception) {
            apps = emptyList()
            problem(errorMessage(e, R.string.game_list_failed))
        }
    }
    val all = apps.orEmpty()
    val debounced = debouncedQuery(query)
    val matches =
        remember(all, debounced) {
            if (all.isEmpty() || debounced.isBlank()) all
            else
                all.filter {
                    it.label.contains(debounced.trim(), ignoreCase = true) ||
                        it.target.pkg.contains(debounced.trim(), ignoreCase = true) ||
                        it.target.user.toString() == debounced.trim()
                }
        }
    BackHandler(enabled = active && searching) {
        searching = false
        query = ""
    }
    val statusBars = WindowInsets.statusBars
    val showingResults = state.isResultsVisible && all.isNotEmpty() && debounced.isNotBlank()
    CouiPageScaffold(
        title = localized(R.string.add_game),
        onBack = onBack,
        wide = isWideWindow(),
        topBarSearchState = state,
        listState = if (showingResults) resultsState else listState,
        topBarContainer = { bar ->
            Box(
                Modifier.drawWithContent {
                    if (state.progress > 0f)
                        clipRect(top = statusBars.getTop(this).toFloat()) {
                            this@drawWithContent.drawContent()
                        }
                    else drawContent()
                }
            ) {
                bar()
            }
        },
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = {
                    searching = it
                    if (!it) query = ""
                },
                cancelText = localized(R.string.cancel),
                label = localized(R.string.search_apps),
            )
        },
        overlays = { PageOverlays(active) },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (!showingResults) {
                CouiPageList(scope, state = listState) {
                    appChoices(this, all, apps == null, onAdd)
                }
            } else {
                if (state.isContentVisible)
                    CouiPageList(scope, Modifier.topAppBarSearchContent(state), listState) {
                        appChoices(this, all, false, onAdd)
                    }
                CouiPageList(scope, Modifier.topAppBarSearchResults(state), resultsState) {
                    appChoices(this, matches, false, onAdd)
                }
            }
        }
    }
}

private fun EditorSession.appChoices(
    list: LazyListScope,
    apps: List<InstalledChoice>,
    loading: Boolean,
    onAdd: (RootAccess.Target, String) -> Unit,
) =
    with(list) {
        if (loading || apps.isEmpty())
            item("empty") {
                Card(cardModifier) {
                    CardListGroup {
                        item {
                            BasicComponent(
                                title =
                                    localized(
                                        if (loading) R.string.loading_apps else R.string.no_apps
                                    )
                            )
                        }
                    }
                }
            }
        items(apps, key = { it.target.key() }) { app ->
            val added = gameState.contains(app.target)
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageArrow(
                            title = app.label,
                            summary = gameSubtitle(app.target, app.version),
                            selected = added,
                            enabled = !added && !busy,
                            startAction = { GameIcon(app.target) },
                            onClick = { onAdd(app.target, app.label) },
                            endActions = {
                                if (added)
                                    Icon(
                                        COUIIcons.Basic.Check,
                                        contentDescription = localized(R.string.game_already_added),
                                        tint = COUITheme.colorScheme.primaryText,
                                    )
                            },
                        )
                    }
                }
            }
        }
    }

@Composable
internal fun EditorSession.GameIcon(game: RootAccess.Target) {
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
