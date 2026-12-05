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
 *   chart, the featured apps and the apps with the most patches.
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
 * How many categories, and how many of Google Play's rows, the home shows, so the list of all
 * apps under them stays in reach.
 */
const val HOME_ROWS_EACH = 3

/**
 * The rows of Discover's home. First the apps the sources patch in [catalogue]: those the
 * community patches website [featured], in its order, then those with the most patches, then a
 * row for each of the website's fullest [HOME_ROWS_EACH] categories, the most installed apps first
 * in each. A category's row needs at least [PATCHED_ROW_MIN_APPS] apps. Then the first
 * [HOME_ROWS_EACH] of Google Play's own [home] rows, where apps the sources patch keep their
 * patches; none when Play is off.
 */
fun discoverHome(
    catalogue: List<DiscoverApp>,
    featured: List<String>,
    home: PlayHome?
): List<DiscoverCollection> {
    fun row(id: String, title: String?, apps: List<DiscoverApp>) =
        DiscoverCollection(id = id, title = title, apps = apps.map { PlayResult(it.asListing(), it) }, patched = true)

    val byPackage = catalogue.associateBy { it.packageName }
    val patched = listOf(
        row(FEATURED_ROW, null, featured.mapNotNull(byPackage::get)),
        row(MOST_PATCHES_ROW, null, catalogue.sortedFor(DiscoverSort.PATCHES))
    ) + catalogue
        .sortedFor(DiscoverSort.POPULAR)
        .groupBy { it.category }
        .filter { (category, apps) -> category != null && apps.size >= PATCHED_ROW_MIN_APPS }
        .map { (category, apps) -> row("$PATCHED_ROW_PREFIX$category", category, apps) }
        .sortedByDescending { it.apps.size }
        .take(HOME_ROWS_EACH)

    val play = home?.rows.orEmpty()
        .filter { it.apps.isNotEmpty() }
        .take(HOME_ROWS_EACH)
        .map { row ->
            DiscoverCollection(
                id = row.id,
                title = row.title,
                apps = playResults(found = row.apps, shown = emptyList(), catalogue = catalogue),
                patched = false
            )
        }
    return patched.filter { it.apps.isNotEmpty() } + play
}

/** [this] as a listing with nothing from Google Play, for a row its patches show it in. */
private fun DiscoverApp.asListing() = PlayListing(
    packageName = packageName, name = name, developer = "", description = description.orEmpty(),
    screenshots = emptyList(), rating = "", downloads = "", updated = "", contentRating = ""
)

/** The id of the row of the apps with the most patches, which has no name from Google Play. */
const val MOST_PATCHES_ROW = "most_patches"

/** The id of the row of the apps the community patches website features. */
const val FEATURED_ROW = "featured"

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
