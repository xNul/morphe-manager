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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import app.morphe.manager.domain.discover.searchedFor
import app.morphe.manager.ui.screen.home.AppCardContent
import app.morphe.manager.ui.screen.home.AppCardLayout
import app.morphe.manager.ui.screen.home.AppCardLine
import app.morphe.manager.ui.screen.home.AppCardTag
import app.morphe.manager.ui.screen.home.AppLoadingCard
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.viewmodel.DiscoverState
import app.morphe.manager.ui.viewmodel.DiscoverViewModel
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*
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
    val search = rememberSearchFieldState()
    // Registered inside the page so it outranks the main screen's own back handling
    SearchFieldBackHandler(search)
    LaunchedEffect(search.isFiltering) { viewModel.setSearching(search.isFiltering) }

    var showCommunityNotice by rememberSaveable { mutableStateOf(false) }
    val requestUrl = remember(search.query) { communityRequestUrl(search.query) }
    val openRequest = rememberOpenCommunityPatches(url = requestUrl, onNoticeNeeded = { showCommunityNotice = true })
    DialogHost(visible = showCommunityNotice) {
        CommunityPatchesNoticeDialog(url = requestUrl, onDismiss = { showCommunityNotice = false })
    }

    val ready = state as? DiscoverState.Ready
    val shownApps = remember(ready, search.query, sort) { ready?.apps?.searchedFor(search.query, sort) }

    PinnedHeaderPage(
        header = {
            PageHeader(
                title = stringResource(R.string.discover),
                search = search,
                searchLabel = stringResource(R.string.discover_search),
                searchEnabled = ready != null
            )
        },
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
                        AllAppsHeader(
                            sort = sort,
                            // While searching, how many apps it finds, as the search field covers the title
                            resultCount = shownApps?.size?.takeIf { search.isFiltering },
                            onSortChange = viewModel::setSort
                        )
                    }
                    if (shownApps.isNullOrEmpty()) item(key = "no_results") {
                        EmptyState(
                            message = stringResource(R.string.discover_no_results, search.query),
                            subtitle = stringResource(R.string.discover_no_results_description),
                            icon = MaterialSymbols.Rounded.Search_off,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            action = CardAction(
                                icon = MaterialSymbols.Rounded.Open_in_new.autoMirrored,
                                label = stringResource(R.string.discover_request_patches),
                                onClick = openRequest
                            )
                        )
                    }
                    items(shownApps.orEmpty(), key = { it.packageName }) { app ->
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

/**
 * The heading over the list of apps, with the orders it can be put in: every app, or the
 * [resultCount] apps a search finds, which best match can order too.
 */
@Composable
private fun AllAppsHeader(sort: DiscoverSort, resultCount: Int?, onSortChange: (DiscoverSort) -> Unit) {
    val searching = resultCount != null
    Column(verticalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)) {
        Text(
            text = resultCount?.let { pluralStringResource(R.plurals.discover_result_count, it, it.toString()) }
                ?: stringResource(R.string.discover_all_apps),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)) {
            DiscoverSort.entries.filter { searching || it != DiscoverSort.BEST_MATCH }.forEach { option ->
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
        DiscoverSort.BEST_MATCH -> R.string.discover_sort_best_match
        DiscoverSort.PATCHES -> R.string.discover_sort_patches
        DiscoverSort.NAME -> R.string.discover_sort_name
    }

/**
 * An app as Discover lists it, on the card the Apps tab draws its apps on: how many patches it can
 * get and from where, and whether it is installed.
 */
@Composable
private fun DiscoverAppCard(app: DiscoverApp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppCardLayout(
        modifier = modifier,
        gradientColors = app.gradientColors ?: AppCardColorDefaults.defaultGradientColors,
        onClick = onClick
    ) {
        AppCardContent(
            packageName = app.packageName,
            packageInfo = null,
            displayName = app.name,
            subtitle = AppCardLine(app.detailsLine()),
            // The app as it is on the device, or as the Play Store shows it when it is not
            preferredSource = AppDataSource.INSTALLED,
            tags = {
                if (app.installedApp != null) AppCardTag(text = stringResource(R.string.installed))
            }
        )
    }
}
