/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.screen.discover

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.morphe.manager.R
import app.morphe.manager.domain.discover.DiscoverCollection
import app.morphe.manager.domain.discover.FEATURED_ROW
import app.morphe.manager.domain.discover.MOST_PATCHES_ROW
import app.morphe.manager.domain.discover.PlayResult
import app.morphe.manager.ui.screen.home.AppLoadingCard
import app.morphe.manager.ui.screen.shared.*
import app.morphe.manager.ui.viewmodel.DiscoverViewModel
import app.morphe.manager.util.AppCardColorDefaults
import app.morphe.manager.util.AppDataSource
import com.composables.icons.materialsymbols.MaterialSymbols
import com.composables.icons.materialsymbols.rounded.*

/** A collection the Discover page shows in place of its home: its id and, when it has one, its name. */
data class OpenCollection(val id: String, val title: String?)

/** How many apps a row on the home shows, See all showing the rest. */
private const val ROW_APP_COUNT = 12

/** Tiles drawn in the row standing in for the home's rows while they are read. */
private const val PLACEHOLDER_TILE_COUNT = 4

/**
 * The rows of Discover's home over its list of all apps: those of apps the sources patch, then
 * Google Play's, each under a heading of its own, or one row of placeholders while they are read.
 */
internal fun LazyListScope.homeRows(
    rows: List<DiscoverCollection>?,
    onAppClick: (packageName: String) -> Unit,
    onSeeAll: (DiscoverCollection) -> Unit
) {
    if (rows == null) {
        item(key = "rows_loading") { CollectionRowPlaceholder() }
        return
    }
    rows.groupBy { it.patched }.toSortedMap(reverseOrder()).forEach { (patched, group) ->
        item(key = if (patched) "rows_patched" else "rows_play") {
            SectionHeading(
                stringResource(if (patched) R.string.discover_with_patches else R.string.discover_on_google_play),
                modifier = Modifier.animateItem()
            )
        }
        items(group, key = { "row_${it.id}" }) { row ->
            CollectionRow(
                row = row,
                onAppClick = onAppClick,
                onSeeAll = { onSeeAll(row) },
                modifier = Modifier.animateItem()
            )
        }
    }
}

/** A heading over a group of the home's rows, or over a list of apps. */
@Composable
internal fun SectionHeading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.semantics { heading() }
    )
}

/** What the collection [id] is called, the rows with no [title] of their own named by their id. */
@Composable
internal fun collectionTitle(id: String, title: String?): String = title ?: stringResource(
    when (id) {
        FEATURED_ROW -> R.string.discover_featured
        MOST_PATCHES_ROW -> R.string.discover_most_patches
        else -> R.string.discover_top_free
    }
)

/** One row of the home: its name, the way to all its apps, and its first apps side by side. */
@Composable
private fun CollectionRow(
    row: DiscoverCollection,
    onAppClick: (packageName: String) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = collectionTitle(row.id, row.title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            val seeAll = stringResource(R.string.discover_see_all)
            ActionPillButton(
                onClick = onSeeAll,
                icon = MaterialSymbols.Rounded.Chevron_right.autoMirrored,
                contentDescription = seeAll,
                label = seeAll
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)) {
            items(row.apps.take(ROW_APP_COUNT), key = { it.listing.packageName }) { result ->
                AppTile(result = result, onClick = { onAppClick(result.listing.packageName) })
            }
        }
    }
}

private val TileWidth = 88.dp
private val TileIconSize = 64.dp

/** An app in a row: its icon over its name, and its patches, or its rating where it has none. */
@Composable
private fun AppTile(result: PlayResult, onClick: () -> Unit) {
    val app = result.app
    Column(
        modifier = Modifier
            .width(TileWidth)
            .clip(RoundedCornerShape(Defaults.SpaceMedium))
            .clickable(onClick = onClick)
            .padding(vertical = Defaults.SpaceSmall),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Defaults.SpaceExtraSmall)
    ) {
        AppIcon(
            packageName = result.listing.packageName,
            contentDescription = null,
            preferredSource = AppDataSource.INSTALLED,
            placeholderGradientColors = app?.gradientColors ?: AppCardColorDefaults.defaultGradientColors,
            modifier = Modifier
                .size(TileIconSize)
                .clip(RoundedCornerShape(Defaults.SpaceMedium))
        )
        Text(
            text = app?.name ?: result.listing.name,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        val line = when {
            app != null -> pluralStringResource(R.plurals.patch_count, app.maxPatchCount, app.maxPatchCount.toString())
            result.listing.rating.isNotEmpty() -> stringResource(R.string.discover_rating_stars, result.listing.rating)
            else -> null
        }
        if (line != null) Text(
            text = line,
            style = MaterialTheme.typography.labelSmall,
            color = if (app != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** A row standing in for the home's rows while they are read. */
@Composable
private fun CollectionRowPlaceholder() {
    Column(verticalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)) {
        ShimmerBox(modifier = Modifier.width(160.dp).height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(Defaults.SpaceMedium)) {
            repeat(PLACEHOLDER_TILE_COUNT) {
                Column(
                    modifier = Modifier.width(TileWidth),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Defaults.SpaceSmall)
                ) {
                    ShimmerBox(
                        modifier = Modifier.size(TileIconSize),
                        shape = RoundedCornerShape(Defaults.SpaceMedium)
                    )
                    ShimmerBox(modifier = Modifier.fillMaxWidth().height(12.dp))
                }
            }
        }
        Spacer(Modifier.height(Defaults.SpaceSmall))
    }
}

/**
 * A collection on a page of its own, in place of Discover's home: every app of a row, or of a
 * Google Play category, in the order it lists them. Back goes to the home, or to the search that
 * led there.
 */
@Composable
internal fun DiscoverCollectionPage(
    collection: OpenCollection,
    bottomBarHeight: Dp,
    onAppClick: (packageName: String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onHeaderHeightChange: (Dp) -> Unit = {},
    viewModel: DiscoverViewModel
) {
    BackHandler(onBack = onBack)
    val apps by remember(collection.id) { viewModel.collectionApps(collection.id) }
        .collectAsStateWithLifecycle(initialValue = null)
    val listState = rememberLazyListState()

    PinnedHeaderPage(
        header = {
            PageHeader(
                title = collectionTitle(collection.id, collection.title),
                subtitle = apps?.let { pluralStringResource(R.plurals.discover_result_count, it.size, it.size.toString()) },
                onBack = onBack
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
            when (val shown = apps) {
                null -> items(PLACEHOLDER_TILE_COUNT) {
                    AppLoadingCard(gradientColors = AppCardColorDefaults.defaultGradientColors)
                }

                else -> {
                    // A category Google Play could not be reached for
                    if (shown.isEmpty()) item(key = "empty") {
                        EmptyState(
                            message = stringResource(R.string.discover_collection_empty),
                            icon = MaterialSymbols.Rounded.Cloud_off,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    items(shown, key = { it.listing.packageName }) { result ->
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
