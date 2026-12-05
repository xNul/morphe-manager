/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import app.morphe.manager.data.room.apps.installed.InstalledApp
import app.morphe.manager.domain.repository.appsBrought
import app.morphe.manager.patcher.patch.BundleAppMetadata
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.util.KnownApps

/** One of the sources an app is patched by, as Discover lists it. */
@Immutable
data class DiscoverSource(
    val uid: Int,
    val name: String,
    /** How many of the source's own patches the app gets, universal ones aside. */
    val patchCount: Int
)

/**
 * An app Discover lists: one the sources patch, whether or not it is installed.
 *
 * @param gradientColors The app's card colors from the color its sources give it, null for the default.
 * @param description What the app is, as its sources describe it, null when none does.
 * @param sources The sources that patch it, most patches first.
 * @param installedApp A patched install of it the manager tracks, which the Apps tab manages.
 */
@Immutable
data class DiscoverApp(
    val packageName: String,
    val name: String,
    val gradientColors: List<Color>?,
    val description: String?,
    val sources: List<DiscoverSource>,
    val installedApp: InstalledApp?
) {
    /**
     * The most patches any one source has for the app. Sources are not added up, as the same
     * patch often comes from several of them under names of their own.
     */
    val maxPatchCount: Int get() = sources.maxOfOrNull { it.patchCount } ?: 0
}

/** How Discover's list of apps is ordered. */
enum class DiscoverSort {
    /** How closely an app matches a search, offered only while searching, see [searchedFor]. */
    BEST_MATCH,

    /** Most patches first. */
    PATCHES,

    /** By name. */
    NAME
}

/**
 * The apps the enabled sources in [info] patch, one per package, as the Apps tab finds them: an app
 * a source is kept from, see [appsBrought], does not come from that source. Universal patches name
 * no app, so they bring none.
 *
 * @param sourceNames What each source is called, by uid.
 * @param installedApps The patched installs the manager tracks, matched to an app by its original package.
 */
fun discoverApps(
    info: Map<Int, PatchBundleInfo.Global>,
    sourceNames: Map<Int, String>,
    keptFrom: Map<String, Set<Int>>,
    installedApps: List<InstalledApp>
): List<DiscoverApp> {
    val enabled = info.filterValues { it.enabled }
    val metadata = BundleAppMetadata.buildFrom(enabled)
    val installedByPackage = installedApps.groupBy { it.originalPackageName }

    val sourcesByPackage = mutableMapOf<String, MutableList<DiscoverSource>>()
    enabled.forEach { (uid, bundle) ->
        val counts = bundle.patchCountsByApp()
        bundle.appsBrought(keptFrom).forEach { packageName ->
            sourcesByPackage.getOrPut(packageName) { mutableListOf() } += DiscoverSource(
                uid = uid,
                name = sourceNames[uid] ?: bundle.name,
                patchCount = counts[packageName] ?: 0
            )
        }
    }

    return sourcesByPackage.map { (packageName, sources) ->
        val appMetadata = metadata[packageName]
        DiscoverApp(
            packageName = packageName,
            name = appMetadata?.displayName ?: KnownApps.getAppName(packageName),
            gradientColors = appMetadata?.gradientColors,
            description = appMetadata?.description,
            sources = sources.sortedWith(
                compareByDescending<DiscoverSource> { it.patchCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            ),
            // The original install over its clones, which share the package the sources name
            installedApp = installedByPackage[packageName]?.minByOrNull { it.isClone }
        )
    }
}

/**
 * [this] in [sort]'s order, ties broken by name and then by package so the order never shuffles.
 * Best match has no order of its own outside a search, so it leaves the list as patches orders it.
 */
fun List<DiscoverApp>.sortedFor(sort: DiscoverSort): List<DiscoverApp> {
    val byName = compareBy<DiscoverApp, String>(String.CASE_INSENSITIVE_ORDER) { it.name }.thenBy { it.packageName }
    return when (sort) {
        DiscoverSort.BEST_MATCH, DiscoverSort.PATCHES ->
            sortedWith(compareByDescending<DiscoverApp> { it.maxPatchCount }.then(byName))
        DiscoverSort.NAME -> sortedWith(byName)
    }
}

/**
 * The apps matching [query] by name or package, ignoring case. In [DiscoverSort.BEST_MATCH] they
 * come closest match first: the name itself, then names starting with the query, then a word of
 * the name starting with it, then the query anywhere in the name, then in the package, each group
 * in the order of patches. Any other [sort] orders them as it orders the whole list.
 */
fun List<DiscoverApp>.searchedFor(query: String, sort: DiscoverSort): List<DiscoverApp> {
    val wanted = query.trim()
    if (wanted.isEmpty()) return sortedFor(sort)

    fun closeness(app: DiscoverApp): Int? {
        val name = app.name
        return when {
            name.equals(wanted, ignoreCase = true) -> 0
            name.startsWith(wanted, ignoreCase = true) -> 1
            name.split(' ', '-', '_', '.').any { it.startsWith(wanted, ignoreCase = true) } -> 2
            name.contains(wanted, ignoreCase = true) -> 3
            app.packageName.contains(wanted, ignoreCase = true) -> 4
            else -> null
        }
    }

    val matches = sortedFor(sort).mapNotNull { app -> closeness(app)?.let { app to it } }
    return if (sort == DiscoverSort.BEST_MATCH) matches.sortedBy { it.second }.map { it.first }
    else matches.map { it.first }
}
