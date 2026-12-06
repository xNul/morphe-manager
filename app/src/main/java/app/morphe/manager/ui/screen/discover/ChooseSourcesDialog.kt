/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.morphe.manager.R
import app.morphe.manager.domain.bundles.PatchBundleSource
import app.morphe.manager.domain.bundles.RemotePatchBundle
import app.morphe.manager.domain.discover.CommunitySource
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.STALE_SOURCE_AGE_MS
import app.morphe.manager.domain.discover.isStaleSource
import app.morphe.manager.domain.discover.SetupSource
import app.morphe.manager.domain.discover.SourceSetup
import app.morphe.manager.domain.discover.SourceSetupOptions
import app.morphe.manager.ui.screen.home.VersionPanel
import app.morphe.manager.ui.screen.home.VersionRow
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.theme.ThemeTraitsDefaults
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import app.morphe.manager.util.SourceUrl
import app.morphe.manager.util.getRelativeTimeString
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*

/** Rows of the picker are pressed on this shape, as the version rows of the APK dialog are. */
private val SourceRowShape = RoundedCornerShape(Defaults.CornerLarge)

/**
 * Discover's picker of the version to patch [app] at and the source to patch it from, which opens
 * on the recommended setup. One source per run, as simple mode patches; Expert mode's patch
 * selection can still bring others in.
 *
 * The community sources the user has not added follow the added ones. The index names only the
 * apps they patch, not the versions, so they are offered apart: picking one adds it, and it is
 * picked among the others once its patches are in.
 *
 * @param options The versions and sources to pick from, null while they are read.
 * @param adding The community source being added, until its patches are in or adding it fails.
 * @param onContinue Starts the run with the setup picked.
 * @param onShowSourcePatches Lists the patches one source has for the app.
 * @param onAddSource Adds a community source for the app.
 */
@Composable
fun DialogHostScope.ChooseSourcesDialog(
    app: DiscoverApp,
    options: SourceSetupOptions?,
    adding: CommunitySource?,
    onDismiss: () -> Unit,
    onContinue: (SourceSetup) -> Unit,
    onShowSourcePatches: (Int) -> Unit,
    onAddSource: (CommunitySource) -> Unit
) {
    // The pick by hand, kept apart from the recommended setup it starts as, which may still change
    // while the sources load. A null version is a real pick, of a source taking any version
    var picked by rememberSaveable { mutableStateOf(false) }
    var pickedVersion by rememberSaveable { mutableStateOf<String?>(null) }
    var pickedSource by rememberSaveable { mutableIntStateOf(-1) }
    val setup = if (picked) SourceSetup(pickedVersion, pickedSource) else options?.recommended
    fun pick(next: SourceSetup) {
        picked = true
        pickedVersion = next.version
        pickedSource = next.sourceUid
    }

    // The community source added from here is picked once it is offered, at its newest version
    val bundles = rememberSourcesByUid()
    var awaited by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(adding) { adding?.let { awaited = it.repositoryUrl } }
    LaunchedEffect(options, awaited) {
        val url = awaited ?: return@LaunchedEffect
        options?.versions?.firstNotNullOfOrNull { offered ->
            offered.sources.firstOrNull { bundles[it.uid]?.repositoryUrl.equals(url, ignoreCase = true) }
                ?.let { SourceSetup(offered.version, it.uid) }
        }?.let {
            pick(it)
            awaited = null
        }
    }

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
                title = stringResource(R.string.discover_choose_sources),
                subtitle = app.name,
                alwaysShowBand = true
            )
        },
        footer = {
            AppDialogButtonRow(
                primaryText = stringResource(R.string.continue_),
                onPrimaryClick = { setup?.let(onContinue) },
                primaryEnabled = setup != null,
                primaryIcon = MaterialSymbols.Rounded.Arrow_forward.autoMirrored,
                secondaryText = stringResource(R.string.back),
                onSecondaryClick = onDismiss
            )
        }
    ) {
        if (options == null || setup == null) {
            Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                PulsingLogoIndicator(delayed = true)
            }
            return@ListDialog
        }

        val anyVersion = stringResource(R.string.discover_any_version)
        val unsupported = options.unsupportedAt(setup.version)

        DialogLazyList(
            modifier = Modifier.fillMaxWidth().weight(1f),
            verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)
        ) {
            if (!options.isRecommended(setup)) item(key = "custom") {
                Notice(
                    text = stringResource(R.string.discover_custom_setup),
                    icon = MaterialSymbols.Rounded.Tune,
                    action = NoticeAction(stringResource(R.string.discover_use_recommended)) {
                        options.recommended?.let(::pick)
                    }
                )
            }

            item(key = "versions") {
                VersionPanel(
                    modifier = Modifier.selectableGroup(),
                    header = { CardHeader(title = stringResource(R.string.discover_pick_version), icon = MaterialSymbols.Rounded.Update) }
                ) {
                    options.versions.forEachIndexed { index, offered ->
                        val details = listOfNotNull(
                            stringResource(R.string.discover_latest).takeIf { index == 0 && offered.version != null },
                            pluralStringResource(R.plurals.source_count, offered.sources.size, offered.sources.size.toString()),
                            pluralStringResource(R.plurals.discover_up_to_patch_count, offered.maxPatchCount, offered.maxPatchCount.toString())
                        ).joinToString(" · ")
                        VersionRow(
                            version = offered.version ?: anyVersion,
                            tags = versionTagsOf(isRecommended = offered.version == options.recommended?.version),
                            description = details,
                            selected = offered.version == setup.version,
                            onClick = { pick(options.withVersion(setup, offered.version)) }
                        )
                        if (index < options.versions.lastIndex) SettingsDivider()
                    }
                }
            }

            item(key = "sources") {
                val sources = options.version(setup.version)?.sources.orEmpty()
                VersionPanel(
                    modifier = Modifier.selectableGroup(),
                    header = { CardHeader(title = stringResource(R.string.discover_pick_source), icon = MaterialSymbols.Rounded.Folder_code) }
                ) {
                    sources.forEachIndexed { index, source ->
                        SourceRow(
                            source = source,
                            selected = source.uid == setup.sourceUid,
                            recommended = options.isRecommended(SourceSetup(setup.version, source.uid)),
                            onClick = { pick(options.withSource(setup, source.uid)) },
                            onShowPatches = { onShowSourcePatches(source.uid) }
                        )
                        if (index < sources.lastIndex) SettingsDivider()
                    }
                }
            }

            if (unsupported.isNotEmpty()) item(key = "unsupported") {
                Footnote(
                    text = pluralStringResource(
                        R.plurals.discover_sources_skip_version,
                        unsupported.size,
                        unsupported.joinToString { it.name },
                        setup.version ?: anyVersion
                    )
                )
            }

            // The one being added stays in view while it loads, which takes it out of the community's
            val community = app.communitySources.filter { it.repositoryUrl != adding?.repositoryUrl }
                .let { if (adding != null) listOf(adding) + it else it }
            if (community.isNotEmpty()) item(key = "community") {
                VersionPanel(
                    header = {
                        CardHeader(
                            title = pluralStringResource(R.plurals.discover_community_sources, community.size),
                            icon = MaterialSymbols.Rounded.Groups
                        )
                    }
                ) {
                    community.forEachIndexed { index, source ->
                        CommunitySourceRow(
                            source = source,
                            adding = source == adding,
                            enabled = adding == null,
                            onClick = { onAddSource(source) }
                        )
                        if (index < community.lastIndex) SettingsDivider()
                    }
                }
            }
            if (community.isNotEmpty()) item(key = "community_note") {
                Footnote(text = stringResource(R.string.discover_community_sources_note))
            }
        }
    }
}

/**
 * A source to patch from at the version picked: its icon and name, how many patches it has at the
 * version and when it last released, picked like a version is, with the way to its patches.
 */
@Composable
private fun SourceRow(
    source: SetupSource,
    selected: Boolean,
    recommended: Boolean,
    onClick: () -> Unit,
    onShowPatches: () -> Unit
) {
    val bundle = rememberSourcesByUid()[source.uid]

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .shapedSelectable(SourceRowShape, selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(start = Defaults.SpaceLarge, top = Defaults.SpaceSmall, bottom = Defaults.SpaceSmall, end = Defaults.SpaceSmall),
        horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SelectionCheckIndicator(state = ToggleableState(selected))
        bundle?.let { BundleIcon(bundle = it, modifier = Modifier.size(32.dp)) }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Defaults.SpaceExtraSmall)) {
            Text(
                text = source.name,
                style = MaterialTheme.typography.bodyLarge,
                color = dialogTextColor(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // The badge goes under the name rather than beside it, where it would cut a long name short
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall),
                verticalArrangement = Arrangement.spacedBy(Defaults.SpaceExtraSmall),
                itemVerticalAlignment = Alignment.CenterVertically
            ) {
                SourceDetails(patchCount = source.patchCount, releasedAt = bundle?.releasedAt)
                if (recommended) versionTagsOf(isRecommended = true).forEach { VersionTagBadge(it) }
            }
        }
        TitleAction(
            icon = MaterialSymbols.Rounded.List,
            contentDescription = stringResource(R.string.discover_see_source_patches, source.name),
            onClick = onShowPatches,
            style = TitleActionStyle.Neutral
        )
    }
}

/**
 * A community source the user has not added: its name, its patches for the app and when it last
 * released. Picking it adds it, which it shows while it is added.
 */
@Composable
private fun CommunitySourceRow(source: CommunitySource, adding: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(SourceRowShape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = Defaults.SpaceLarge, top = Defaults.SpaceMedium, bottom = Defaults.SpaceMedium, end = Defaults.SpaceLarge),
        horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Defaults.SpaceExtraSmall)) {
            Text(
                text = source.name,
                style = MaterialTheme.typography.bodyLarge,
                color = dialogTextColor(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            SourceDetails(patchCount = source.patches.size, releasedAt = source.updatedAt)
        }
        if (adding) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        } else {
            Icon(
                imageVector = MaterialSymbols.Rounded.Add,
                contentDescription = stringResource(R.string.discover_add_source),
                tint = dialogSecondaryTextColor()
            )
        }
    }
}

/**
 * A source's patches for the app and when it last released, which turns amber with a clock once
 * the source has gone [STALE_SOURCE_AGE_MS] without a release.
 */
@Composable
private fun SourceDetails(patchCount: Int, releasedAt: Long?) {
    val stale = releasedAt?.let(::isStaleSource) == true
    val releasedColor = if (stale) SemanticTone.Warning.accent else dialogSecondaryTextColor()
    Row(
        horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceExtraSmall),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = pluralStringResource(R.plurals.patch_count, patchCount, patchCount.toString()) +
                    if (releasedAt != null) " ·" else "",
            style = MaterialTheme.typography.bodySmall,
            color = dialogSecondaryTextColor()
        )
        if (releasedAt == null) return@Row
        if (stale) Icon(
            imageVector = MaterialSymbols.Rounded.Schedule,
            contentDescription = null,
            tint = releasedColor,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = if (stale) stringResource(R.string.discover_source_stale, getRelativeTimeString(releasedAt))
            else getRelativeTimeString(releasedAt),
            style = MaterialTheme.typography.bodySmall,
            color = releasedColor
        )
    }
}

/** The repository page the source was added from, null for one not added from a code host. */
private val PatchBundleSource.repositoryUrl: String?
    get() = (this as? RemotePatchBundle)?.endpoint?.let(SourceUrl::parse)?.repositoryUrl
