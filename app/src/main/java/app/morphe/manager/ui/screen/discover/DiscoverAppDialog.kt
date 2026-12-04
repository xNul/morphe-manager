/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.morphe.manager.R
import app.morphe.manager.data.room.apps.installed.InstalledApp
import app.morphe.manager.domain.discover.DeviceSupport
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.DiscoverAppDetails
import app.morphe.manager.ui.screen.home.PatchCardText
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.theme.ThemeTraitsDefaults
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import app.morphe.manager.util.withVersionPrefix
import app.morphe.patcher.patch.FormFactor
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*

/**
 * Discover's page about an app: what it is, the patches its sources have for it, and whether this
 * device can have them, with the way to patch it, or to open it in the Apps tab once it is.
 *
 * @param details What the page shows, null while it is read or once no source patches the app.
 * @param onPatch Starts patching the app.
 * @param onOpenInApps Opens the tracked install's information, as the Apps tab does.
 * @param onShowAllPatches Lists every patch the sources have for the app.
 */
@Composable
fun DialogHostScope.DiscoverAppDialog(
    details: DiscoverAppDetails?,
    onDismiss: () -> Unit,
    onPatch: () -> Unit,
    onOpenInApps: (InstalledApp) -> Unit,
    onShowAllPatches: () -> Unit
) {
    // The app's own color, read from every source as the installed app's details read it
    val accentColor = ThemeTraitsDefaults.accentColor(
        rememberAppColor(details?.app?.packageName) ?: AppCardColorDefaults.defaultDownloadColor
    )
    val installedApp = details?.app?.installedApp
    val supported = details?.support == DeviceSupport.Supported

    ListDialog(
        onDismissRequest = onDismiss,
        dismissOnClickOutside = true,
        accentColor = accentColor,
        header = details?.let { { DiscoverAppHeader(it.app) } },
        footer = {
            when {
                installedApp != null -> AppDialogButtonRow(
                    primaryText = stringResource(R.string.discover_open_in_apps),
                    onPrimaryClick = { onOpenInApps(installedApp) },
                    primaryIcon = MaterialSymbols.Rounded.Apps,
                    secondaryText = stringResource(R.string.close),
                    onSecondaryClick = onDismiss
                )

                details != null && supported -> AppDialogButtonRow(
                    primaryText = stringResource(R.string.discover_patch_and_install),
                    onPrimaryClick = onPatch,
                    primaryIcon = MaterialSymbols.Rounded.Auto_fix_high,
                    secondaryText = stringResource(R.string.close),
                    onSecondaryClick = onDismiss
                )

                else -> AppDialogOutlinedButton(
                    text = stringResource(R.string.close),
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    ) {
        if (details == null) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                PulsingLogoIndicator(delayed = true)
            }
            return@ListDialog
        }

        DialogLazyList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)
        ) {
            if (details.support != DeviceSupport.Supported) item(key = "unsupported") {
                Notice(
                    title = stringResource(R.string.discover_unsupported_title),
                    text = details.support.reason(),
                    tone = SemanticTone.Warning,
                    icon = MaterialSymbols.Rounded.Warning
                )
            }

            details.app.description?.let { description ->
                item(key = "about") {
                    LabeledSection(title = stringResource(R.string.discover_about), icon = MaterialSymbols.Rounded.Info) {
                        Text(
                            text = rememberTranslated(description),
                            style = MaterialTheme.typography.bodyMedium,
                            color = dialogTextColor(),
                            modifier = Modifier.padding(horizontal = Defaults.SpaceMedium)
                        )
                    }
                }
            }

            if (details.topPatches.isNotEmpty()) item(key = "patches") {
                LabeledSection(
                    title = stringResource(R.string.patches),
                    icon = MaterialSymbols.Rounded.Extension,
                    count = details.app.maxPatchCount
                ) {
                    details.topPatches.forEach { patch ->
                        PatchCardText(
                            name = patch.name,
                            description = patch.description,
                            modifier = Modifier.padding(horizontal = Defaults.SpaceMedium)
                        )
                    }
                    AppDialogOutlinedButton(
                        text = stringResource(R.string.discover_see_all_patches),
                        onClick = onShowAllPatches,
                        icon = MaterialSymbols.Rounded.List,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Defaults.SpaceMedium)
                    )
                }
            }

            item(key = "details") {
                DiscoverAppInfo(details)
            }
        }
    }
}

/** The app's icon, name, and how many patches it can get from how many sources. */
@Composable
private fun DiscoverAppHeader(app: DiscoverApp) {
    val installed = stringResource(R.string.installed)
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
        title = app.name,
        subtitle = app.detailsLine(),
        badges = if (app.installedApp == null) null else {
            { AppAccentBadge(text = installed, icon = MaterialSymbols.Rounded.Check_circle) }
        },
        alwaysShowBand = true
    )
}

/** Package, newest version this device can patch, and the sources, as the installed app's details list them. */
@Composable
private fun DiscoverAppInfo(details: DiscoverAppDetails) {
    LabeledSection(title = stringResource(R.string.discover_details), icon = MaterialSymbols.Rounded.Description) {
        InfoRow(
            icon = MaterialSymbols.Rounded.Inventory_2,
            label = stringResource(R.string.package_name),
            value = details.app.packageName,
            copyText = details.app.packageName
        )
        if (details.support == DeviceSupport.Supported) {
            SettingsDivider()
            InfoRow(
                icon = MaterialSymbols.Rounded.Update,
                label = stringResource(R.string.discover_newest_supported),
                value = details.newestVersion?.withVersionPrefix() ?: stringResource(R.string.discover_any_version)
            )
        }
        SettingsDivider()
        InfoRow(
            icon = MaterialSymbols.Rounded.Folder_code,
            label = pluralStringResource(R.plurals.discover_sources, details.app.sources.size),
            value = details.app.sources.joinToString { it.name }
        )
    }
}

/** Why the device cannot have the app's patches, for the notice that says so. */
@Composable
private fun DeviceSupport.reason(): String = when (this) {
    DeviceSupport.Supported -> ""
    is DeviceSupport.OtherFormFactor -> {
        val names = formFactors.map { stringResource(it.label) }
        stringResource(R.string.discover_unsupported_form_factor, names.joinToString())
    }
    is DeviceSupport.NeedsNewerAndroid -> stringResource(R.string.discover_unsupported_android, minSdk)
    is DeviceSupport.NoBuildForAbi -> stringResource(R.string.discover_unsupported_abi, deviceAbis.joinToString())
}

private val FormFactor.label: Int
    get() = when (this) {
        FormFactor.MOBILE -> R.string.form_factor_mobile
        FormFactor.TV -> R.string.form_factor_tv
        FormFactor.WEARABLE -> R.string.form_factor_wearable
        FormFactor.AUTOMOTIVE -> R.string.form_factor_automotive
    }

/** What the app's card says under its name: its patches, and its sources or the one source it has. */
@Composable
internal fun DiscoverApp.detailsLine(): String {
    val patches = maxPatchCount
    return when (val only = sources.singleOrNull()) {
        null -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.discover_up_to_patch_count, patches, patches.toString()),
            pluralStringResource(R.plurals.source_count, sources.size, sources.size.toString())
        )
        else -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.patch_count, patches, patches.toString()),
            only.name
        )
    }
}
