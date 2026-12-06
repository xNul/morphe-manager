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
import androidx.compose.runtime.snapshotFlow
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
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.domain.discover.PlayResult
import app.morphe.manager.domain.discover.categoryFor
import app.morphe.manager.domain.discover.playResults
import app.morphe.manager.domain.discover.searchedFor
import app.morphe.manager.ui.screen.home.AppCardContent
import app.morphe.manager.ui.screen.home.AppCardLayout
import app.morphe.manager.ui.screen.home.AppCardLine
import app.morphe.manager.ui.screen.home.AppCardTag
import app.morphe.manager.ui.screen.home.AppLoadingCard
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.viewmodel.CATEGORY_COLLECTION_PREFIX
import app.morphe.manager.ui.viewmodel.DiscoverState
import app.morphe.manager.ui.viewmodel.DiscoverViewModel
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*
import kotlinx.coroutines.flow.drop
import org.koin.androidx.compose.koinViewModel

/** Cards shown while the sources are read, enough to fill a phone's screen. */
private const val LOADING_CARD_COUNT = 5

/** Cards shown while Google Play is searched, under the apps found already. */
private const val PLAY_LOADING_CARD_COUNT = 2

/**
 * The Discover page of the main screen, where the apps the sources patch are found, installed or
 * not. With Google Play, rows of them by category and Play's own rows lead the page, each opening
 * as a collection, and searching finds any app on Play too.
 *
 * @param bottomBarHeight Height of the navigation floating over the page's lower edge, left clear at
 *   the end of its scroll.
 * @param onAppClick Opens the page about the app by this package.
 * @param onHeaderHeightChange Told the header's height, for what floats over the page below it.
 */
@Composable
fun DiscoverPage(
    bottomBarHeight: Dp,
    onAppClick: (packageName: String) -> Unit,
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
    // A search, each change of it and its end start from the top: what was in view is gone, and
    // the home's rows would come back above where the list was left
    LaunchedEffect(search) {
        snapshotFlow { search.isFiltering to search.query.trim() }.drop(1).collect { listState.scrollToItem(0) }
    }
    LaunchedEffect(search.query, search.isFiltering) {
        viewModel.searchPlay(if (search.isFiltering) search.query else "")
    }

    var showCommunityNotice by rememberSaveable { mutableStateOf(false) }
    val requestUrl = remember(search.query) { communityRequestUrl(search.query) }
    val openRequest = rememberOpenCommunityPatches(url = requestUrl, onNoticeNeeded = { showCommunityNotice = true })
    DialogHost(visible = showCommunityNotice) {
        CommunityPatchesNoticeDialog(url = requestUrl, onDismiss = { showCommunityNotice = false })
    }

    // Kept as its parts to be saveable
    var collectionId by rememberSaveable { mutableStateOf<String?>(null) }
    var collectionTitle by rememberSaveable { mutableStateOf<String?>(null) }
    fun openCollection(id: String, title: String?) {
        collectionId = id
        collectionTitle = title
    }

    val homeRows by viewModel.home.collectAsStateWithLifecycle()
    val playCategories by viewModel.playCategories.collectAsStateWithLifecycle()

    val ready = state as? DiscoverState.Ready
    val shownApps = remember(ready, search.query, sort) { ready?.apps?.searchedFor(search.query, sort) }

    // Google Play is searched once typing pauses; until it answers for what is typed now, it is looking
    val playEnabled by viewModel.playEnabled.collectAsStateWithLifecycle()
    val playSearch by viewModel.playSearch.collectAsStateWithLifecycle()
    val searchingPlay = search.isFiltering && playEnabled
    val playAnswer = playSearch?.takeIf { searchingPlay && it.query == search.query.trim() }
    val playLooking = searchingPlay && playAnswer == null
    // An answer of nothing, as when Play cannot be reached, leaves the apps found here alone
    val playFound = remember(playAnswer, shownApps, ready) {
        playAnswer?.apps?.let { playResults(it, shownApps.orEmpty(), ready?.apps.orEmpty()) }.orEmpty()
    }
    val playShown = playLooking || playFound.isNotEmpty()
    val category = remember(search.query, playCategories) {
        categoryFor(search.query, playCategories).takeIf { search.isFiltering }
    }

    collectionId?.let { id ->
        DiscoverCollectionPage(
            collection = OpenCollection(id, collectionTitle),
            bottomBarHeight = bottomBarHeight,
            onAppClick = onAppClick,
            onBack = { collectionId = null },
            modifier = modifier,
            onHeaderHeightChange = onHeaderHeightChange,
            viewModel = viewModel
        )
        return
    }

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
            if (search.isFiltering) {
                // A category of Google Play the search names, opened as a collection
                category?.let { (id, name) ->
                    item(key = "category") {
                        SettingsItem(
                            onClick = { openCollection("$CATEGORY_COLLECTION_PREFIX$id", name) },
                            title = stringResource(R.string.discover_category, name),
                            icon = MaterialSymbols.Rounded.Category,
                            showBorder = true,
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            } else if (ready != null && ready.apps.isNotEmpty()) {
                homeRows(
                    rows = homeRows,
                    onAppClick = onAppClick,
                    onSeeAll = { openCollection(it.id, it.title) }
                )
            }

            when (val shown = state) {
                DiscoverState.Loading -> items(LOADING_CARD_COUNT) {
                    AppLoadingCard(gradientColors = AppCardColorDefaults.defaultGradientColors)
                }

                // With no sources, a search still finds apps on Google Play
                is DiscoverState.Ready -> if (shown.apps.isEmpty() && !searchingPlay) {
                    item(key = "empty") {
                        EmptyState(
                            message = stringResource(R.string.discover_empty),
                            subtitle = stringResource(R.string.discover_empty_description),
                            icon = MaterialSymbols.Rounded.Explore,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    // A search only Google Play finds apps for starts with them
                    if (!shownApps.isNullOrEmpty() || !playShown) item(key = "all_apps") {
                        AllAppsHeader(
                            sort = sort,
                            // While searching, how many apps it finds, as the search field covers the title
                            resultCount = shownApps?.size?.takeIf { search.isFiltering },
                            onSortChange = viewModel::setSort
                        )
                    }
                    // Still offered over what Google Play finds, as none of that can be patched yet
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
                            onClick = { onAppClick(app.packageName) },
                            modifier = Modifier.animateItem()
                        )
                    }

                    if (playShown) item(key = "play_header") {
                        SectionHeading(
                            text = stringResource(R.string.discover_on_google_play),
                            modifier = Modifier.animateItem()
                        )
                    }
                    if (playLooking) items(PLAY_LOADING_CARD_COUNT, key = { "play_loading_$it" }) {
                        AppLoadingCard(gradientColors = AppCardColorDefaults.defaultGradientColors)
                    }
                    items(playFound, key = { "play_${it.listing.packageName}" }) { result ->
                        PlayResultCard(
                            result = result,
                            onClick = { onAppClick(result.listing.packageName) },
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

/** An app Google Play found, on the card of an app the sources patch when they do, as it shows its patches. */
@Composable
internal fun PlayResultCard(result: PlayResult, onClick: () -> Unit, modifier: Modifier = Modifier) {
    result.app?.let { DiscoverAppCard(app = it, onClick = onClick, modifier = modifier) }
        ?: PlayAppCard(listing = result.listing, onClick = onClick, modifier = modifier)
}

/** An app only Google Play lists, on the same card as the others: who makes it and its rating. */
@Composable
private fun PlayAppCard(listing: PlayListing, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AppCardLayout(
        modifier = modifier,
        gradientColors = AppCardColorDefaults.defaultGradientColors,
        onClick = onClick
    ) {
        AppCardContent(
            packageName = listing.packageName,
            packageInfo = null,
            displayName = listing.name,
            subtitle = AppCardLine(
                listOfNotNull(
                    listing.developer.ifBlank { null },
                    listing.rating.ifBlank { null }?.let { stringResource(R.string.discover_rating_stars, it) }
                ).joinToString(" · ")
            ),
            preferredSource = AppDataSource.INSTALLED
        )
    }
}

private val DiscoverSort.labelRes: Int
    get() = when (this) {
        DiscoverSort.BEST_MATCH -> R.string.discover_sort_best_match
        DiscoverSort.POPULAR -> R.string.discover_sort_popular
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
