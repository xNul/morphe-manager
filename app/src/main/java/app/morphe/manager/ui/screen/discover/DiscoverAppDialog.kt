/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.morphe.manager.R
import app.morphe.manager.data.room.apps.installed.InstalledApp
import app.morphe.manager.domain.discover.CommunitySource
import app.morphe.manager.domain.discover.DeviceSupport
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.DiscoverAppDetails
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.ui.screen.home.PatchCardText
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.theme.ThemeTraitsDefaults
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import app.morphe.manager.ui.viewmodel.DiscoverAppPage
import app.morphe.manager.util.withVersionPrefix
import app.morphe.patcher.patch.FormFactor
import coil.compose.AsyncImage
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*

/**
 * Discover's page about an app: what it is, the patches its sources have for it, and whether this
 * device can have them, with the way to patch it, or to open it in the Apps tab once it is. An app
 * no source patches has its Google Play listing alone, and the way to ask for patches for it.
 *
 * @param page What the page shows besides the listing.
 * @param playListing The app's Google Play listing, which adds screenshots, a fuller description
 *   and Play's own details, null until it is read or where there is none.
 * @param onPatch Starts patching the app.
 * @param onOpenInApps Opens the tracked install's information, as the Apps tab does.
 * @param onShowAllPatches Lists every patch the sources have for the app.
 * @param onRequestPatches Asks the community for patches for an app no source patches.
 * @param onAddSource Adds a community source, for an app only community sources patch.
 */
@Composable
fun DialogHostScope.DiscoverAppDialog(
    packageName: String,
    page: DiscoverAppPage,
    playListing: PlayListing?,
    onDismiss: () -> Unit,
    onPatch: () -> Unit,
    onOpenInApps: (InstalledApp) -> Unit,
    onShowAllPatches: () -> Unit,
    onRequestPatches: () -> Unit,
    onAddSource: (CommunitySource) -> Unit
) {
    // The app's own color, read from every source as the installed app's details read it
    val accentColor = ThemeTraitsDefaults.accentColor(
        rememberAppColor(packageName) ?: AppCardColorDefaults.defaultDownloadColor
    )
    val details = (page as? DiscoverAppPage.Patched)?.details
    val installedApp = details?.app?.installedApp
    // The source with the most patches, when no added source patches the app
    val communityOnly = details?.app?.takeIf { it.sources.isEmpty() }?.communitySources?.firstOrNull()
    val supported = details?.support == DeviceSupport.Supported

    ListDialog(
        onDismissRequest = onDismiss,
        dismissOnClickOutside = true,
        accentColor = accentColor,
        header = when {
            details != null -> { { DiscoverAppHeader(details.app) } }
            page == DiscoverAppPage.NotPatched -> { { PlayAppHeader(packageName, playListing) } }
            else -> null
        },
        footer = {
            when {
                installedApp != null -> AppDialogButtonRow(
                    primaryText = stringResource(R.string.discover_open_in_apps),
                    onPrimaryClick = { onOpenInApps(installedApp) },
                    primaryIcon = MaterialSymbols.Rounded.Apps,
                    secondaryText = stringResource(R.string.close),
                    onSecondaryClick = onDismiss
                )

                communityOnly != null -> AppDialogButtonRow(
                    primaryText = stringResource(R.string.discover_add_source),
                    onPrimaryClick = { onAddSource(communityOnly) },
                    primaryIcon = MaterialSymbols.Rounded.Add,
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

                page == DiscoverAppPage.NotPatched -> AppDialogButtonRow(
                    primaryText = stringResource(R.string.discover_request_patches),
                    onPrimaryClick = onRequestPatches,
                    primaryIcon = MaterialSymbols.Rounded.Open_in_new.autoMirrored,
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
        if (page == DiscoverAppPage.Loading) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                PulsingLogoIndicator(delayed = true)
            }
            return@ListDialog
        }

        // The listing comes in after the page opens and adds rows above the patches, which a list keeps
        // in view; one the user has not scrolled goes back up so the page reads from its top
        val listState = rememberLazyListState()
        var scrolled by remember { mutableStateOf(false) }
        LaunchedEffect(listState) {
            snapshotFlow { listState.isScrollInProgress }.collect { if (it) scrolled = true }
        }
        LaunchedEffect(playListing != null) {
            if (playListing != null && !scrolled) listState.scrollToItem(0)
        }

        DialogLazyList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)
        ) {
            if (details == null) item(key = "not_patched") {
                Notice(
                    title = stringResource(R.string.discover_not_patched_title),
                    text = stringResource(R.string.discover_not_patched),
                    icon = MaterialSymbols.Rounded.Extension_off
                )
            }

            if (details != null && details.support != DeviceSupport.Supported) item(key = "unsupported") {
                Notice(
                    title = stringResource(R.string.discover_unsupported_title),
                    text = details.support.reason(),
                    tone = SemanticTone.Warning,
                    icon = MaterialSymbols.Rounded.Warning
                )
            }

            if (!playListing?.screenshots.isNullOrEmpty()) item(key = "screenshots") {
                Screenshots(playListing.screenshots)
            }

            // Play's description is fuller and already in the device's language; a source's is the fallback
            val playDescription = playListing?.description?.takeIf { it.isNotBlank() }
            val sourceDescription = details?.app?.description
            if (playDescription != null || sourceDescription != null) item(key = "about") {
                LabeledSection(title = stringResource(R.string.discover_about), icon = MaterialSymbols.Rounded.Info) {
                    ExpandableText(
                        text = playDescription ?: rememberTranslated(sourceDescription!!),
                        modifier = Modifier.padding(horizontal = Defaults.SpaceMedium)
                    )
                }
            }

            if (details != null && details.topPatches.isNotEmpty()) item(key = "patches") {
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
                    if (details.app.sources.isNotEmpty()) AppDialogOutlinedButton(
                        text = stringResource(R.string.discover_see_all_patches),
                        onClick = onShowAllPatches,
                        icon = MaterialSymbols.Rounded.List,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = Defaults.SpaceMedium)
                    )
                }
            }

            playListing?.let { listing ->
                item(key = "play") {
                    PlayListingInfo(listing)
                }
            }

            item(key = "details") {
                DiscoverAppInfo(packageName, details)
            }
        }
    }
}

/** How many lines of the description show before it is expanded. */
private const val COLLAPSED_LINES = 6

/** [text] cut to a few lines, with a way to read the rest when there is more. */
@Composable
private fun ExpandableText(text: String, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = dialogTextColor(),
        maxLines = if (expanded) Int.MAX_VALUE else COLLAPSED_LINES,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) cut = it.hasVisualOverflow },
        modifier = modifier
    )
    if (cut || expanded) {
        val label = stringResource(if (expanded) R.string.collapse else R.string.expand)
        ActionPillButton(
            onClick = { expanded = !expanded },
            icon = if (expanded) MaterialSymbols.Rounded.Expand_less else MaterialSymbols.Rounded.Expand_more,
            contentDescription = label,
            label = label,
            modifier = modifier
        )
    }
}

/** The app's screenshots from Google Play, side by side. */
@Composable
private fun Screenshots(urls: List<String>) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall),
        contentPadding = PaddingValues(horizontal = Defaults.SpaceMedium)
    ) {
        items(urls, key = { it }) { url ->
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.FillHeight,
                modifier = Modifier
                    .height(ScreenshotHeight)
                    .clip(RoundedCornerShape(Defaults.SpaceMedium))
            )
        }
    }
}

private val ScreenshotHeight = 220.dp

/** What Google Play says about the app beyond its description, and the way to its listing there. */
@Composable
private fun PlayListingInfo(listing: PlayListing) {
    val uriHandler = LocalUriHandler.current
    LabeledSection(title = stringResource(R.string.discover_google_play), icon = MaterialSymbols.Rounded.Shop) {
        val rows = listOfNotNull(
            listing.developer.ifBlank { null }?.let { Triple(MaterialSymbols.Rounded.Person, R.string.discover_developer, it) },
            listing.rating.ifBlank { null }?.let { Triple(MaterialSymbols.Rounded.Star, R.string.discover_rating, it) },
            listing.downloads.ifBlank { null }?.let { Triple(MaterialSymbols.Rounded.Download, R.string.discover_downloads, it) },
            listing.updated.ifBlank { null }?.let { Triple(MaterialSymbols.Rounded.Update, R.string.discover_updated, it) },
            listing.contentRating.ifBlank { null }?.let { Triple(MaterialSymbols.Rounded.Group, R.string.discover_content_rating, it) }
        )
        rows.forEachIndexed { index, (icon, label, value) ->
            if (index > 0) SettingsDivider()
            InfoRow(icon = icon, label = stringResource(label), value = value)
        }
        AppDialogOutlinedButton(
            text = stringResource(R.string.discover_view_on_google_play),
            onClick = { uriHandler.openUri(listing.playUrl) },
            icon = MaterialSymbols.Rounded.Open_in_new,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Defaults.SpaceMedium)
        )
    }
}

/**
 * The icon, name and developer of an app no source patches, as its Google Play [listing] gives
 * them, the package standing in for the name until it is read.
 */
@Composable
private fun PlayAppHeader(packageName: String, listing: PlayListing?) {
    ListDialogHeader(
        icon = { modifier ->
            AppIcon(
                packageName = packageName,
                contentDescription = null,
                preferredSource = AppDataSource.INSTALLED,
                placeholderGradientColors = AppCardColorDefaults.defaultGradientColors,
                modifier = modifier.clip(RoundedCornerShape(DialogHeaderDefaults.IconCornerRadius))
            )
        },
        title = listing?.name?.ifBlank { null } ?: packageName,
        subtitle = listing?.developer.orEmpty(),
        subtitleLoading = listing == null,
        alwaysShowBand = true
    )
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

/**
 * Package, newest version this device can patch, and the sources, as the installed app's details
 * list them, the package alone for an app no source patches.
 */
@Composable
private fun DiscoverAppInfo(packageName: String, details: DiscoverAppDetails?) {
    LabeledSection(title = stringResource(R.string.discover_details), icon = MaterialSymbols.Rounded.Description) {
        InfoRow(
            icon = MaterialSymbols.Rounded.Inventory_2,
            label = stringResource(R.string.package_name),
            value = packageName,
            copyText = packageName
        )
        if (details == null) return@LabeledSection
        // The versions only added sources name, which an app only community sources patch has none of
        if (details.support == DeviceSupport.Supported && details.app.sources.isNotEmpty()) {
            SettingsDivider()
            InfoRow(
                icon = MaterialSymbols.Rounded.Update,
                label = stringResource(R.string.discover_newest_supported),
                value = details.newestVersion?.withVersionPrefix() ?: stringResource(R.string.discover_any_version)
            )
        }
        if (details.app.sources.isNotEmpty()) {
            SettingsDivider()
            InfoRow(
                icon = MaterialSymbols.Rounded.Folder_code,
                label = pluralStringResource(R.plurals.discover_sources, details.app.sources.size),
                value = details.app.sources.joinToString { it.name }
            )
        }
        if (details.app.communitySources.isNotEmpty()) {
            SettingsDivider()
            InfoRow(
                icon = MaterialSymbols.Rounded.Groups,
                label = pluralStringResource(R.plurals.discover_community_sources, details.app.communitySources.size),
                value = details.app.communitySources.joinToString { it.name }
            )
        }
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

/**
 * What the app's card says under its name: its patches, and its sources or the one source it has,
 * added or not.
 */
@Composable
internal fun DiscoverApp.detailsLine(): String {
    val patches = maxPatchCount
    val only = if (sourceCount == 1) sources.firstOrNull()?.name ?: communitySources.first().name else null
    return when (only) {
        null -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.discover_up_to_patch_count, patches, patches.toString()),
            pluralStringResource(R.plurals.source_count, sourceCount, sourceCount.toString())
        )
        else -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.patch_count, patches, patches.toString()),
            only
        )
    }
}
