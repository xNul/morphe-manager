/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable

/**
 * A row of apps on Google Play's home, in Play's order.
 *
 * @param title What Play calls the row, null for its top free chart, which it gives no title.
 */
@Immutable
data class PlayRow(val id: String, val title: String?, val apps: List<PlayListing>)

/**
 * What Google Play's apps home shows.
 *
 * @param categories The names of Play's categories by their ids, such as "Social" by "SOCIAL",
 *   in the device's language.
 */
@Immutable
data class PlayHome(val rows: List<PlayRow>, val categories: Map<String, String>)

/**
 * A row of apps on Discover's home, which See all opens on a page of its own.
 *
 * @param title What the row is called, null for those named by their [id]: Google Play's top free
 *   chart, and the apps with the most patches.
 * @param patched Whether the row gathers apps the sources patch, rather than apps Play lists.
 */
@Immutable
data class DiscoverCollection(
    val id: String,
    val title: String?,
    val apps: List<PlayResult>,
    val patched: Boolean
)

/** The fewest apps the sources patch that a category needs for a row of its own. */
const val PATCHED_ROW_MIN_APPS = 2

/**
 * The rows of Discover's home: the apps the sources patch in [catalogue], those with the most
 * patches first and then grouped by Google Play's category of each, then Play's own [home] rows.
 * A category's row needs at least
 * [PATCHED_ROW_MIN_APPS] apps, the fuller rows come first, and in each the apps with the most
 * patches come first. An app no listing tells the
 * category of is in none. Apps in Play's rows the sources patch keep their patches.
 *
 * @param listings The Play listings of the apps in [catalogue], by package.
 */
fun discoverHome(
    catalogue: List<DiscoverApp>,
    listings: Map<String, PlayListing>,
    home: PlayHome
): List<DiscoverCollection> {
    val byPatches = catalogue.sortedFor(DiscoverSort.PATCHES)
    // Every app the sources patch, the one Play has no listing of named as the sources name it
    val mostPatches = DiscoverCollection(
        id = MOST_PATCHES_ROW,
        title = null,
        apps = byPatches.map { app -> PlayResult(listings[app.packageName] ?: app.asListing(), app) },
        patched = true
    )
    val byCategory = byPatches
        .mapNotNull { app -> listings[app.packageName]?.takeIf { it.category.isNotEmpty() }?.let { PlayResult(it, app) } }
        .groupBy { it.listing.category }
        .filter { (category, apps) -> category in home.categories && apps.size >= PATCHED_ROW_MIN_APPS }
        .map { (category, apps) ->
            DiscoverCollection(
                id = "$PATCHED_ROW_PREFIX$category",
                title = home.categories.getValue(category),
                apps = apps,
                patched = true
            )
        }
        .sortedByDescending { it.apps.size }

    val play = home.rows
        .filter { it.apps.isNotEmpty() }
        .map { row ->
            DiscoverCollection(
                id = row.id,
                title = row.title,
                apps = playResults(found = row.apps, shown = emptyList(), catalogue = catalogue),
                patched = false
            )
        }
    return listOfNotNull(mostPatches.takeIf { it.apps.isNotEmpty() }) + byCategory + play
}

/** [this] as a listing with nothing from Google Play, for an app Play has no listing of. */
private fun DiscoverApp.asListing() = PlayListing(
    packageName = packageName, name = name, developer = "", description = description.orEmpty(),
    screenshots = emptyList(), rating = "", downloads = "", updated = "", contentRating = ""
)

/** The id of the row of the apps with the most patches, which has no name from Google Play. */
const val MOST_PATCHES_ROW = "most_patches"

/** What the id of a row of apps the sources patch starts with, before Play's category. */
private const val PATCHED_ROW_PREFIX = "patched_"

/**
 * The id and name of the Google Play category in [categories] a search for [query] most likely
 * means: one named by it, then one whose name or a word of it starts with it. A query shorter
 * than [CATEGORY_QUERY_MIN_LENGTH] means none, as it starts too many words.
 */
fun categoryFor(query: String, categories: Map<String, String>): Pair<String, String>? {
    val wanted = query.trim()
    if (wanted.length < CATEGORY_QUERY_MIN_LENGTH) return null
    val named = categories.entries.sortedBy { it.value }
    return (named.firstOrNull { it.value.equals(wanted, ignoreCase = true) }
        ?: named.firstOrNull { it.value.startsWith(wanted, ignoreCase = true) }
        ?: named.firstOrNull { entry -> entry.value.split(' ', '&', ',').any { it.startsWith(wanted, ignoreCase = true) } })
        ?.toPair()
}

/** The shortest search that can mean a category. */
const val CATEGORY_QUERY_MIN_LENGTH = 3
