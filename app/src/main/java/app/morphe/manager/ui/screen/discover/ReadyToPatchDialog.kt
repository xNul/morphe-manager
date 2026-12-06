/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import app.morphe.manager.domain.apk.ApkOffer
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.morphe.manager.R
import app.morphe.manager.domain.apk.SavedApkInfo
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.SetupSource
import app.morphe.manager.domain.discover.SourceSetup
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.theme.ThemeTraitsDefaults
import app.morphe.manager.ui.viewmodel.LOW_DISK_SPACE_THRESHOLD_BYTES
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import app.morphe.manager.util.formatGigabytes
import app.morphe.manager.util.withVersionPrefix
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*

/**
 * Discover's last look at a run before it starts: the version, the source, the patches and the
 * APK it starts from, each changeable, with a warning when storage runs low.
 *
 * @param source The source picked, with its patches at the version picked.
 * @param canChange Whether there is anything to change the version or source to, which an app
 *   only one source patches leaves nothing of.
 * @param expertMode Whether the patches are picked next by hand, as they are in expert mode.
 * @param savedApk An APK of the app the user saved before, which a run at its version starts from.
 * @param storeOffer The APK a store can hand over, which a run at that version downloads.
 * @param lookingForApk Whether the stores are still being asked, after which no [storeOffer]
 *   means the user finds the APK, which is called out unless [savedApk] is at the version.
 * @param freeBytes Free storage where patching works, warned about below Morphe's threshold.
 * @param onChange Goes back to the picker of the version and source.
 * @param onPatch Starts the run: with the recommended set in simple mode, or [customize] to pick
 *   the patches by hand, which expert mode always does. [storageAcknowledged] says the user went
 *   on past the storage warning.
 */
@Composable
fun DialogHostScope.ReadyToPatchDialog(
    app: DiscoverApp,
    setup: SourceSetup,
    source: SetupSource?,
    canChange: Boolean,
    expertMode: Boolean,
    savedApk: SavedApkInfo?,
    storeOffer: ApkOffer?,
    lookingForApk: Boolean,
    freeBytes: Long,
    onDismiss: () -> Unit,
    onChange: () -> Unit,
    onPatch: (customize: Boolean, storageAcknowledged: Boolean) -> Unit
) {
    val context = LocalContext.current
    val lowOnStorage = freeBytes < LOW_DISK_SPACE_THRESHOLD_BYTES
    val change = stringResource(R.string.discover_change)
    val anyVersion = stringResource(R.string.discover_any_version)
    val savedCopy = savedApk?.takeIf { it.version == setup.version }
    val offer = storeOffer?.takeIf { setup.version == null || it.version == setup.version }

    ListDialog(
        onDismissRequest = onDismiss,
        accentColor = ThemeTraitsDefaults.accentColor(
            rememberAppColor(app.packageName) ?: AppCardColorDefaults.defaultDownloadColor
        ),
        header = {
            ListDialogHeader(
                icon = { modifier ->
                    AppIcon(
                        packageName = app.packageName,
                        contentDescription = null,
                        preferredSource = AppDataSource.INSTALLED,
                        placeholderGradientColors = app.gradientColors ?: AppCardColorDefaults.defaultGradientColors,
                        modifier = modifier.clip(RoundedCornerShape(DialogHeaderDefaults.IconCornerRadius))
                    )
                },
                title = stringResource(R.string.discover_ready_to_patch),
                subtitle = app.name,
                alwaysShowBand = true
            )
        },
        footer = {
            AppDialogButtonRow(
                primaryText = stringResource(if (expertMode) R.string.discover_choose_patches else R.string.discover_patch_and_install),
                onPrimaryClick = { onPatch(false, lowOnStorage) },
                primaryIcon = if (expertMode) MaterialSymbols.Rounded.Checklist else MaterialSymbols.Rounded.Auto_fix_high,
                secondaryText = stringResource(R.string.back),
                onSecondaryClick = onDismiss
            )
        }
    ) {
        DialogLazyList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)
        ) {
            if (lowOnStorage) item(key = "storage") {
                Notice(
                    title = stringResource(R.string.home_low_disk_space_dialog_title),
                    text = stringResource(
                        R.string.home_low_disk_space_dialog_message,
                        formatGigabytes(freeBytes),
                        formatGigabytes(LOW_DISK_SPACE_THRESHOLD_BYTES)
                    ),
                    tone = SemanticTone.Warning,
                    icon = MaterialSymbols.Rounded.Warning,
                    action = NoticeAction(stringResource(R.string.discover_open_storage_settings)) {
                        context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                    }
                )
            }

            if (savedCopy == null && offer == null && !lookingForApk) item(key = "apk") {
                Notice(
                    title = stringResource(R.string.discover_apk_not_found_title),
                    text = stringResource(R.string.discover_apk_not_found, setup.version?.withVersionPrefix() ?: anyVersion),
                    tone = SemanticTone.Warning,
                    icon = MaterialSymbols.Rounded.Warning
                )
            }

            item(key = "setup") {
                LabeledSection {
                    InfoRow(
                        icon = MaterialSymbols.Rounded.Update,
                        label = stringResource(R.string.discover_pick_version),
                        value = setup.version?.withVersionPrefix() ?: anyVersion,
                        trailing = changeAction(canChange, change, onChange)
                    )
                    SettingsDivider()
                    InfoRow(
                        icon = MaterialSymbols.Rounded.Folder_code,
                        label = stringResource(R.string.discover_pick_source),
                        value = source?.name.orEmpty(),
                        trailing = changeAction(canChange, change, onChange)
                    )
                    SettingsDivider()
                    InfoRow(
                        icon = MaterialSymbols.Rounded.Extension,
                        label = stringResource(R.string.patches),
                        value = when {
                            expertMode -> stringResource(R.string.discover_patches_picked_next)
                            source == null -> ""
                            else -> pluralStringResource(
                                R.plurals.discover_recommended_set,
                                source.recommendedCount,
                                source.recommendedCount.toString()
                            )
                        },
                        // Expert mode picks them next anyway, so only simple mode is offered the choice
                        trailing = if (expertMode) null else {
                            {
                                ActionPillButton(
                                    onClick = { onPatch(true, lowOnStorage) },
                                    icon = MaterialSymbols.Rounded.Tune,
                                    contentDescription = stringResource(R.string.discover_customize),
                                    label = stringResource(R.string.discover_customize)
                                )
                            }
                        }
                    )
                    SettingsDivider()
                    InfoRow(
                        icon = MaterialSymbols.Rounded.Android,
                        label = stringResource(R.string.discover_original_apk),
                        value = when {
                            savedCopy != null -> stringResource(R.string.discover_apk_saved_copy, savedCopy.version.withVersionPrefix())
                            offer != null && offer.size > 0 -> stringResource(
                                R.string.discover_apk_from,
                                offer.store.displayName,
                                Formatter.formatShortFileSize(context, offer.size)
                            )
                            offer != null -> stringResource(R.string.discover_apk_from_store, offer.store.displayName)
                            lookingForApk -> stringResource(R.string.discover_apk_looking)
                            else -> stringResource(R.string.discover_apk_found_next)
                        }
                    )
                }
            }
        }
    }
}

/** The Change of a row, which goes back to the picker, or nothing where there is nothing to change to. */
private fun changeAction(canChange: Boolean, label: String, onChange: () -> Unit): (@Composable () -> Unit)? =
    if (!canChange) null else {
        {
            ActionPillButton(
                onClick = onChange,
                icon = MaterialSymbols.Rounded.Edit,
                contentDescription = label,
                label = label
            )
        }
    }
