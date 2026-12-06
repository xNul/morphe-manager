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
 * A community source that patches an app, which the user has not added, as the community patches
 * index lists it.
 *
 * @param repositoryUrl The repository's page, which adding the source starts from.
 * @param patches Its patches for the app.
 */
@Immutable
data class CommunitySource(
    val repositoryUrl: String,
    val name: String,
    val stars: Int,
    val updatedAt: Long?,
    val patches: List<IndexPatch>
)

/** How long a source can go without a release before Discover says so, as one maybe left behind. */
const val STALE_SOURCE_AGE_MS = 183L * 24 * 60 * 60 * 1000

/** Whether a source last released at [releasedAt] has gone [STALE_SOURCE_AGE_MS] without one by [now]. */
fun isStaleSource(releasedAt: Long, now: Long = System.currentTimeMillis()): Boolean = now - releasedAt > STALE_SOURCE_AGE_MS

/**
 * An app Discover lists: one the sources patch, the user's or the community's, whether or not it
 * is installed.
 *
 * @param gradientColors The app's card colors from the color its sources give it, null for the default.
 * @param description What the app is, as its sources describe it, null when none does.
 * @param sources The added sources that patch it, most patches first.
 * @param installedApp A patched install of it the manager tracks, which the Apps tab manages.
 * @param communitySources The community sources not added that patch it, most patches first.
 * @param category The community patches index's group for the app, such as "Video".
 * @param installs How many times Google Play counts it installed, null when unknown.
 */
@Immutable
data class DiscoverApp(
    val packageName: String,
    val name: String,
    val gradientColors: List<Color>?,
    val description: String?,
    val sources: List<DiscoverSource>,
    val installedApp: InstalledApp?,
    val communitySources: List<CommunitySource> = emptyList(),
    val category: String? = null,
    val installs: Long? = null
) {
    /**
     * The most patches any one source has for the app. Sources are not added up, as the same
     * patch often comes from several of them under names of their own.
     */
    val maxPatchCount: Int
        get() = maxOf(sources.maxOfOrNull { it.patchCount } ?: 0, communitySources.maxOfOrNull { it.patches.size } ?: 0)

    /** How many sources patch it, added or not. */
    val sourceCount: Int get() = sources.size + communitySources.size
}

/** How Discover's list of apps is ordered. */
enum class DiscoverSort {
    /** How closely an app matches a search, offered only while searching, see [searchedFor]. */
    BEST_MATCH,

    /** Most installed on Google Play first, as the community patches index counts them. */
    POPULAR,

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
 * [apps] with what the community patches [index] adds: the community sources each app has that
 * the user has not added, and the apps only they patch. A source is taken as added when its
 * repository is one of [addedRepositories]; one [blocked] names is left out, as the Sources tab
 * leaves it out.
 *
 * @param addedRepositories The repository pages of the added sources, in lower case.
 * @param installedApps The patched installs the manager tracks, matched to an app by its original package.
 */
fun withIndex(
    apps: List<DiscoverApp>,
    index: PatchIndex?,
    addedRepositories: Set<String>,
    blocked: (repositoryKey: String) -> Boolean,
    installedApps: List<InstalledApp>
): List<DiscoverApp> {
    if (index == null) return apps
    val communityByPackage = mutableMapOf<String, MutableList<CommunitySource>>()
    index.sources.forEach { source ->
        val url = source.repositoryUrl ?: return@forEach
        if (url.lowercase() in addedRepositories || blocked(source.repositoryKey)) return@forEach
        source.patchesByApp.forEach { (packageName, patches) ->
            communityByPackage.getOrPut(packageName) { mutableListOf() } +=
                CommunitySource(url, source.name, source.stars, source.updatedAt, patches)
        }
    }
    val byPatches = compareByDescending<CommunitySource> { it.patches.size }.thenByDescending { it.stars }

    val known = apps.associateBy { it.packageName }
    val installedByPackage = installedApps.groupBy { it.originalPackageName }
    val merged = apps.map { app ->
        val listed = index.apps[app.packageName]
        app.copy(
            communitySources = communityByPackage[app.packageName].orEmpty().sortedWith(byPatches),
            description = app.description ?: listed?.description,
            category = listed?.category,
            installs = listed?.installs
        )
    }
    val added = communityByPackage
        .filterKeys { it !in known }
        .mapNotNull { (packageName, community) ->
            // An app only named by patches, which the index has no listing of, has no name to show
            val listed = index.apps[packageName] ?: return@mapNotNull null
            DiscoverApp(
                packageName = packageName,
                name = listed.name,
                gradientColors = null,
                description = listed.description,
                sources = emptyList(),
                installedApp = installedByPackage[packageName]?.minByOrNull { it.isClone },
                communitySources = community.sortedWith(byPatches),
                category = listed.category,
                installs = listed.installs
            )
        }
    return merged + added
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
        DiscoverSort.POPULAR ->
            sortedWith(compareByDescending<DiscoverApp> { it.installs ?: -1L }.thenByDescending { it.maxPatchCount }.then(byName))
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
