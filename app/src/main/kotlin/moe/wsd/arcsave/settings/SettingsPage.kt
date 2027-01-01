package moe.wsd.arcsave.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import io.github.suqi8.coui.kmp.basic.*
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import moe.wsd.arcsave.BuildConfig
import moe.wsd.arcsave.EditorSession
import moe.wsd.arcsave.R
import moe.wsd.arcsave.games.requestPermission
import moe.wsd.arcsave.games.setRootGranted
import moe.wsd.arcsave.home.notifyResult
import moe.wsd.arcsave.save.editBackupLimit
import moe.wsd.arcsave.ui.*
import moe.wsd.arcsave.ui.theme.AccentMode
import moe.wsd.arcsave.ui.theme.AccentPicker

private fun EditorSession.chooseAccent() {
    var picked = appearance.customAccent
    openModal(
        localized(R.string.custom_color),
        panel = { AccentPicker(appearance.customAccent) { picked = it } },
    ) { id ->
        DialogButtons(localized(R.string.cancel), localized(R.string.ok), { close(id) {} }) {
            close(id) { appearance.saveAccent(AccentMode.CUSTOM, picked) }
        }
    }
}

private fun EditorSession.openRepository() {
    try {
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdates.REPOSITORY_URL)))
    } catch (_: android.content.ActivityNotFoundException) {
        showMessage(R.string.browser_unavailable)
    } catch (_: SecurityException) {
        showMessage(R.string.browser_unavailable)
    }
}

@Composable
internal fun EditorSession.SettingsContent(scope: CouiPageContentScope, state: LazyListState) {
    CouiPageList(scope, state = state) {
        item("permissions") {
            PreferenceCategory(title = localized(R.string.permissions))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageSwitch(
                            title = localized(R.string.root_access),
                            summary =
                                localized(
                                    when {
                                        gameState.hasVerifiedRoot -> R.string.root_authorized
                                        gameState.rootCheckPending -> R.string.root_check_access
                                        else -> R.string.root_not_authorized
                                    }
                                ),
                            checked = gameState.hasVerifiedRoot || gameState.rootCheckPending,
                            enabled = !busy || gameState.rootCheckPending,
                        ) { enabled ->
                            if (enabled) requestPermission()
                            else {
                                setRootGranted(false)
                                notifyResult(localized(R.string.root_disabled))
                            }
                        }
                    }
                }
            }
        }
        item("appearance") {
            PreferenceCategory(title = localized(R.string.appearance_and_language))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageDropdown(
                            title = localized(R.string.display_mode),
                            items = ThemeMode.entries.map { localized(it.label) },
                            selectedIndex = appearance.themeMode.ordinal,
                            applyAfterDismiss = true,
                            onSelectedIndexChange = {
                                appearance.selectTheme(ThemeMode.entries[it])
                            },
                        )
                    }
                    item {
                        PageDropdown(
                            title = localized(R.string.theme_color),
                            items =
                                listOf(
                                    localized(R.string.follow_system),
                                    localized(R.string.custom),
                                ),
                            applyAfterDismiss = true,
                            selectedIndex = appearance.accentMode.ordinal,
                            onSelectedIndexChange = { index ->
                                val mode = AccentMode.entries[index]
                                if (mode == AccentMode.CUSTOM) chooseAccent()
                                else appearance.saveAccent(mode)
                            },
                        )
                    }
                    if (appearance.accentMode == AccentMode.CUSTOM)
                        item {
                            PageArrow(
                                title = localized(R.string.custom_color),
                                startAction = {
                                    Box(
                                        Modifier.size(24.dp)
                                            .background(Color(appearance.customAccent), CircleShape)
                                    )
                                },
                                onClick = ::chooseAccent,
                            )
                        }
                    item {
                        PageDropdown(
                            title = localized(R.string.language),
                            enabled = !busy && appearance.languageAvailable,
                            items =
                                AppLanguage.entries.map {
                                    it.label ?: localized(R.string.follow_system)
                                },
                            selectedIndex = appearance.language.ordinal,
                            applyAfterDismiss = true,
                            onSelectedIndexChange = { index ->
                                val selected = AppLanguage.entries[index]
                                if (
                                    selected != appearance.language &&
                                        !appearance.selectLanguage(selected)
                                )
                                    showMessage(R.string.language_unavailable)
                            },
                        )
                    }
                }
            }
        }
        item("backups") {
            PreferenceCategory(title = localized(R.string.backup_and_export))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageArrow(
                            title = localized(R.string.export_folder),
                            summary = saves.exportFolder?.let { saves.exporter.location(it) },
                            enabled = !busy,
                            onClick = { pickers.chooseFolder() },
                        )
                    }
                    if (saves.exportFolder != null)
                        item {
                            PageArrow(title = localized(R.string.export_forget), enabled = !busy) {
                                saves.exporter.forget()
                                saves.exportFolder = null
                            }
                        }
                    item {
                        PageArrow(
                            title = localized(R.string.backup_limit),
                            enabled = !busy,
                            endActions = {
                                Text(
                                    if (saves.backupLimit == 0) localized(R.string.backup_unlimited)
                                    else saves.backupLimit.toString(),
                                    style = COUITheme.textStyles.bodyS,
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                            },
                            onClick = ::editBackupLimit,
                        )
                    }
                }
            }
        }
        item("updates") {
            PreferenceCategory(title = localized(R.string.updates))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        PageDropdown(
                            title = localized(R.string.update_channel),
                            items = listOf(localized(R.string.update_release), "CI"),
                            selectedIndex = updates.updateChannel.ordinal,
                            enabled = !busy,
                            onSelectedIndexChange = { index ->
                                cancelUpdateCheck()
                                updates.updateChannel = UpdateChannel.entries[index]
                                prefs
                                    .edit()
                                    .putString("updateChannel", updates.updateChannel.name)
                                    .apply()
                            },
                        )
                    }
                    item {
                        PageSwitch(
                            title = localized(R.string.update_auto),
                            checked = updates.autoCheck,
                        ) { enabled ->
                            updates.autoCheck = enabled
                            if (!enabled) cancelUpdateCheck()
                            prefs.edit().putBoolean("autoCheckUpdates", enabled).apply()
                        }
                    }
                    item {
                        PageArrow(
                            title =
                                localized(
                                    when {
                                        updates.download != null -> R.string.update_downloading
                                        updates.updateCheck != null -> R.string.update_checking
                                        else -> R.string.update_check
                                    }
                                ),
                            enabled =
                                !busy &&
                                    updates.updateCheck == null &&
                                    updates.availableUpdate == null,
                            onClick = { checkUpdate(manual = true) },
                        )
                    }
                }
            }
        }
        item("resources") {
            PreferenceCategory(title = localized(R.string.resources_category))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        val installed by catalog.online.revision.collectAsState()
                        BasicComponent(
                            title = localized(R.string.resources_version),
                            onClick = null,
                            endActions = {
                                Text(
                                    installed?.version ?: localized(R.string.resources_missing),
                                    style = COUITheme.textStyles.bodyS,
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                            },
                        )
                    }
                    item {
                        PageSwitch(
                            title = localized(R.string.resources_auto),
                            checked = updates.autoResources,
                        ) { enabled ->
                            updates.autoResources = enabled
                            catalog.online.autoUpdate = enabled
                            prefs.edit().putBoolean("autoResourceUpdates", enabled).apply()
                            if (enabled)
                                activity.lifecycleScope.launch(Dispatchers.IO) {
                                    catalog.online.initialize(force = true)
                                }
                        }
                    }
                    item {
                        PageArrow(
                            title = localized(updates.resourceAction.label),
                            enabled =
                                updates.resourceAction == ResourceAction.IDLE &&
                                    updates.resourceOffer == null,
                            onClick = ::checkResources,
                        )
                    }
                }
            }
        }
        item("about") {
            PreferenceCategory(title = localized(R.string.about))
            Card(cardModifier) {
                CardListGroup {
                    item {
                        BasicComponent(
                            title = localized(R.string.app_version),
                            onClick = null,
                            endActions = {
                                Text(
                                    BuildConfig.VERSION_NAME,
                                    style = COUITheme.textStyles.bodyS,
                                    color = COUITheme.colorScheme.labelSecondary,
                                )
                            },
                        )
                    }
                    item {
                        PageArrow(
                            title = localized(R.string.repository),
                            summary = AppUpdates.REPOSITORY_URL,
                            onClick = ::openRepository,
                        )
                    }
                }
            }
        }
    }
}
