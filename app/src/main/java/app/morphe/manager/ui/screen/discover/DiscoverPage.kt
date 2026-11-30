/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.morphe.manager.R
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.DiscoverSort
import app.morphe.manager.ui.screen.home.AppCardContent
import app.morphe.manager.ui.screen.home.AppCardLayout
import app.morphe.manager.ui.screen.home.AppCardLine
import app.morphe.manager.ui.screen.home.AppCardTag
import app.morphe.manager.ui.screen.home.AppLoadingCard
import app.morphe.manager.ui.screen.shared.AppFilterChip
import app.morphe.manager.ui.screen.shared.Defaults
import app.morphe.manager.ui.screen.shared.EmptyState
import app.morphe.manager.ui.screen.shared.PageHeader
import app.morphe.manager.ui.screen.shared.PinnedHeaderPage
import app.morphe.manager.ui.screen.shared.verticalScrollFade
import app.morphe.manager.ui.viewmodel.DiscoverState
import app.morphe.manager.ui.viewmodel.DiscoverViewModel
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.Explore
import org.koin.androidx.compose.koinViewModel

/** Cards shown while the sources are read, enough to fill a phone's screen. */
private const val LOADING_CARD_COUNT = 5

/**
 * The Discover page of the main screen, where the apps the sources patch are found, installed or not.
 *
 * @param bottomBarHeight Height of the navigation floating over the page's lower edge, left clear at
 *   the end of its scroll.
 * @param onAppClick Opens an app, as tapping it on the Apps tab does.
 * @param onHeaderHeightChange Told the header's height, for what floats over the page below it.
 */
@Composable
fun DiscoverPage(
    bottomBarHeight: Dp,
    onAppClick: (DiscoverApp) -> Unit,
    modifier: Modifier = Modifier,
    onHeaderHeightChange: (Dp) -> Unit = {},
    viewModel: DiscoverViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val sort by viewModel.sort.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()

    PinnedHeaderPage(
        header = { PageHeader(title = stringResource(R.string.discover)) },
        scrollState = listState,
        modifier = modifier,
        onHeaderHeightChange = onHeaderHeightChange
    ) { insets ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .verticalScrollFade(listState),
            verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium),
            contentPadding = PaddingValues(
                start = insets.horizontal,
                top = insets.top + Defaults.SpaceMedium,
                end = insets.horizontal,
                bottom = bottomBarHeight + Defaults.SpaceLarge
            )
        ) {
            when (val shown = state) {
                DiscoverState.Loading -> items(LOADING_CARD_COUNT) {
                    AppLoadingCard(gradientColors = AppCardColorDefaults.defaultGradientColors)
                }

                is DiscoverState.Ready -> if (shown.apps.isEmpty()) {
                    item(key = "empty") {
                        EmptyState(
                            message = stringResource(R.string.discover_empty),
                            subtitle = stringResource(R.string.discover_empty_description),
                            icon = MaterialSymbols.Rounded.Explore,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    item(key = "all_apps") {
                        AllAppsHeader(sort = sort, onSortChange = viewModel::setSort)
                    }
                    items(shown.apps, key = { it.packageName }) { app ->
                        DiscoverAppCard(
                            app = app,
                            onClick = { onAppClick(app) },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

/** The heading over the list of every app, with the orders it can be put in. */
@Composable
private fun AllAppsHeader(sort: DiscoverSort, onSortChange: (DiscoverSort) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)) {
        Text(
            text = stringResource(R.string.discover_all_apps),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)) {
            DiscoverSort.entries.forEach { option ->
                AppFilterChip(
                    selected = sort == option,
                    onClick = { onSortChange(option) },
                    label = stringResource(option.labelRes)
                )
            }
        }
    }
}

private val DiscoverSort.labelRes: Int
    get() = when (this) {
        DiscoverSort.PATCHES -> R.string.discover_sort_patches
        DiscoverSort.NAME -> R.string.discover_sort_name
    }

/**
 * An app as Discover lists it, on the card the Apps tab draws its apps on: how many patches it can
 * get and from where, and whether it is installed.
 */
@Composable
private fun DiscoverAppCard(app: DiscoverApp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val patches = app.maxPatchCount
    val details = when (val only = app.sources.singleOrNull()) {
        null -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.discover_up_to_patch_count, patches, patches.toString()),
            pluralStringResource(R.plurals.source_count, app.sources.size, app.sources.size.toString())
        )
        else -> stringResource(
            R.string.discover_app_details,
            pluralStringResource(R.plurals.patch_count, patches, patches.toString()),
            only.name
        )
    }

    AppCardLayout(
        modifier = modifier,
        gradientColors = app.gradientColors ?: AppCardColorDefaults.defaultGradientColors,
        onClick = onClick
    ) {
        AppCardContent(
            packageName = app.packageName,
            packageInfo = null,
            displayName = app.name,
            subtitle = AppCardLine(details),
            // The app as it is on the device, or as the Play Store shows it when it is not
            preferredSource = AppDataSource.INSTALLED,
            tags = {
                if (app.installedApp != null) AppCardTag(text = stringResource(R.string.installed))
            }
        )
    }
}
