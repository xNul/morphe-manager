/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.viewmodel

import android.app.Application
import android.os.Build
import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.morphe.manager.domain.apk.LocalApkSources
import app.morphe.manager.domain.apk.SavedApkInfo
import app.morphe.manager.domain.bundles.AppVersionCatalog
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.domain.discover.DeviceProfile
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.DiscoverAppDetails
import app.morphe.manager.domain.discover.DiscoverCollection
import app.morphe.manager.domain.discover.PlayResult
import app.morphe.manager.domain.discover.discoverHome
import app.morphe.manager.domain.discover.playResults
import app.morphe.manager.domain.discover.DiscoverSort
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.domain.discover.SourceSetupOptions
import app.morphe.manager.domain.discover.discoverAppDetails
import app.morphe.manager.domain.discover.discoverApps
import app.morphe.manager.domain.discover.sortedFor
import app.morphe.manager.domain.discover.sourceSetupOptions
import app.morphe.manager.domain.repository.InstalledAppRepository
import app.morphe.manager.domain.repository.PatchBundleRepository
import app.morphe.manager.domain.apk.ApkDownloads
import app.morphe.manager.domain.apk.ApkOffer
import app.morphe.manager.domain.repository.PatchIndexRepository
import app.morphe.manager.domain.repository.PlayStoreRepository
import app.morphe.manager.domain.repository.BlocklistRepository
import app.morphe.manager.domain.bundles.RemotePatchBundle
import app.morphe.manager.domain.discover.withIndex
import app.morphe.manager.util.SourceUrl
import app.morphe.manager.domain.repository.SourceMuteRepository
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.patcher.patch.PatchInfo
import app.morphe.manager.util.PM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

/** What the Discover page shows. */
sealed interface DiscoverState {
    /** The sources are still being read. */
    data object Loading : DiscoverState

    /** The apps the sources patch, in the order picked, which is empty when they patch none. */
    data class Ready(val apps: List<DiscoverApp>) : DiscoverState
}

/**
 * What Discover's page about an app shows: the app as the sources patch it, or, when none does,
 * the app as Google Play lists it alone.
 */
sealed interface DiscoverAppPage {
    /** The sources are still being read. */
    data object Loading : DiscoverAppPage

    data class Patched(val details: DiscoverAppDetails) : DiscoverAppPage

    /** No source patches the app, which only its Google Play listing tells about. */
    data object NotPatched : DiscoverAppPage
}

/**
 * What Google Play found for [query], null [apps] when it cannot be reached or the user turned it
 * off.
 */
data class PlaySearch(val query: String, val apps: List<PlayListing>?)

/**
 * The apps the sources patch, with the source information they were read from.
 *
 * @param featured The apps the community patches website features, in its order.
 */
private class DiscoverCatalog(
    val info: Map<Int, PatchBundleInfo.Global>,
    val apps: List<DiscoverApp>,
    val featured: List<String>
)

/**
 * Lists the apps the added sources patch, and those Google Play finds, for the Discover page and
 * its page about each app.
 */
class DiscoverViewModel(
    patchBundleRepository: PatchBundleRepository,
    sourceMuteRepository: SourceMuteRepository,
    installedAppRepository: InstalledAppRepository,
    private val versionCatalog: AppVersionCatalog,
    pm: PM,
    private val localApkSources: LocalApkSources,
    private val playStore: PlayStoreRepository,
    private val apkDownloads: ApkDownloads,
    patchIndex: PatchIndexRepository,
    blocklist: BlocklistRepository,
    prefs: PreferencesManager,
    private val app: Application
) : ViewModel() {
    /** Whether patches are picked by hand for every run, which Ready to patch tells the user. */
    val expertMode: Flow<Boolean> = prefs.useExpertMode.flow

    private val _sort = MutableStateFlow(DiscoverSort.POPULAR)
    val sort: StateFlow<DiscoverSort> = _sort.asStateFlow()

    private val device = DeviceProfile(
        sdkInt = Build.VERSION.SDK_INT,
        abis = Build.SUPPORTED_ABIS.toList(),
        formFactor = pm.deviceFormFactor()
    )

    // Built again only when the sources, their apps, the index or the installs change, not when
    // the order does. The index joins once read, the added sources' apps showing before it
    private val catalog = combine(
        patchBundleRepository.bundleState,
        sourceMuteRepository.mutedSources,
        installedAppRepository.getAll(),
        patchIndex.index,
        blocklist.entries
    ) { bundleState, keptFrom, installedApps, index, _ ->
        (bundleState as? PatchBundleRepository.BundleState.Ready)?.let { ready ->
            val apps = discoverApps(
                info = ready.info,
                sourceNames = ready.sources.mapValues { (_, source) -> source.displayTitle },
                keptFrom = keptFrom,
                installedApps = installedApps
            )
            DiscoverCatalog(
                info = ready.info,
                apps = withIndex(
                    apps = apps,
                    index = index,
                    addedRepositories = ready.sources.values.mapNotNullTo(mutableSetOf()) { source ->
                        (source as? RemotePatchBundle)?.endpoint?.let(SourceUrl::parse)?.repositoryUrl?.lowercase()
                    },
                    blocked = blocklist::isBlocked,
                    installedApps = installedApps
                ),
                featured = index?.featured.orEmpty()
            )
        }
    }
        .conflate()
        .flowOn(Dispatchers.Default)
        // One build for the list and every page about an app
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    val state: StateFlow<DiscoverState> = combine(catalog, _sort) { catalog, sort ->
        catalog?.let { DiscoverState.Ready(it.apps.sortedFor(sort)) } ?: DiscoverState.Loading
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverState.Loading)

    fun setSort(sort: DiscoverSort) {
        _sort.value = sort
    }

    // The order picked before a search, which the end of the search goes back to
    private var sortBeforeSearch = DiscoverSort.POPULAR

    /** Orders by best match while a search runs, and by the order picked before it once it ends. */
    fun setSearching(searching: Boolean) {
        val current = _sort.value
        if (searching && current != DiscoverSort.BEST_MATCH) {
            sortBeforeSearch = current
            _sort.value = DiscoverSort.BEST_MATCH
        } else if (!searching && current == DiscoverSort.BEST_MATCH) {
            _sort.value = sortBeforeSearch
        }
    }

    /** Whether Discover asks Google Play about apps, which the user can turn off. */
    val playEnabled: StateFlow<Boolean> = playStore.enabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val playQuery = MutableStateFlow("")

    /**
     * What Google Play found for the last search, which follows the one typed once typing pauses,
     * so Play is not asked about every letter. Null before any search.
     */
    @OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
    val playSearch: StateFlow<PlaySearch?> = playQuery
        .debounce(PLAY_SEARCH_DELAY_MS)
        .distinctUntilChanged()
        .mapLatest { query -> if (query.isEmpty()) null else PlaySearch(query, playStore.search(query)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * The rows of Discover's home, null while the sources are read: the apps the sources patch,
     * then Google Play's own rows, which follow once Play answers. Play's are left out when it is
     * off or out of reach.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    val home: StateFlow<List<DiscoverCollection>?> = combine(catalog.filterNotNull(), playStore.enabled, ::Pair)
        .transformLatest { (catalog, enabled) ->
            emit(discoverHome(catalog.apps, catalog.featured, home = null))
            if (enabled) playStore.home()?.let { emit(discoverHome(catalog.apps, catalog.featured, it)) }
        }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Google Play's categories by id, named in the device's language, for search to point to. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val playCategories: StateFlow<Map<String, String>> = playStore.enabled
        .mapLatest { enabled -> if (enabled) playStore.home()?.categories.orEmpty() else emptyMap() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /**
     * The apps of the collection [id], a row of the home or a Google Play category's, null while
     * they are read. A category Play cannot be reached for has none.
     */
    fun collectionApps(id: String): Flow<List<PlayResult>?> {
        val category = id.removePrefix(CATEGORY_COLLECTION_PREFIX).takeIf { it != id }
            ?: return home.map { rows -> rows?.firstOrNull { it.id == id }?.apps ?: rows?.let { emptyList() } }
        return combine(flow { emit(null); emit(playStore.category(category).orEmpty()) }, catalog) { found, catalog ->
            found?.let { playResults(found = it, shown = emptyList(), catalogue = catalog?.apps.orEmpty()) }
        }.flowOn(Dispatchers.Default)
    }

    /** Searches Google Play for [query] too, or stops when it is empty. */
    fun searchPlay(query: String) {
        playQuery.value = query.trim()
    }

    /**
     * The versions and sources [packageName] can be patched with on this device, for the picker,
     * null while the sources are read or once none of them patches the app anymore.
     */
    fun setupOptions(packageName: String): Flow<SourceSetupOptions?> =
        combine(catalog, versionCatalog.compatibleVersions) { catalog, versions ->
            val app = catalog?.apps?.firstOrNull { it.packageName == packageName } ?: return@combine null
            sourceSetupOptions(app, catalog.info, versions[packageName].orEmpty(), device)
        }.flowOn(Dispatchers.Default)

    /**
     * The Google Play listing of [packageName], null until it is read, and for good when Play has
     * none, cannot be reached, or the user turned Play off.
     */
    fun playListing(packageName: String): Flow<PlayListing?> = flow {
        emit(null)
        playStore.listing(packageName)?.let { emit(it) }
    }

    /** The APK of [packageName] the user saved before, which a run at its version starts from. */
    suspend fun savedApk(packageName: String): SavedApkInfo? =
        withContext(Dispatchers.IO) { localApkSources.saved(packageName) }

    /** The version of [packageName] a store can hand over, null when none has one to offer. */
    suspend fun storeOffer(packageName: String, version: String?): ApkOffer? = apkDownloads.find(packageName, version)

    /** Free storage where patching works, read fresh, as it changes while the user looks. */
    fun freeStorageBytes(): Long = StatFs(app.filesDir.absolutePath).availableBytes

    /**
     * The patches each of [app]'s sources has for it, as its page lists them all. Only the app's
     * own patches, as Discover counts them, the universal ones staying with patch selection.
     */
    suspend fun patchesBySource(app: DiscoverApp): Map<Int, List<PatchInfo>> = withContext(Dispatchers.Default) {
        val info = catalog.filterNotNull().first().info
        app.sources.mapNotNull { source ->
            val patches = info[source.uid]?.forPackage(app.packageName, null)?.patches
                ?.filterNot { it.isUniversal }
                .orEmpty()
            patches.takeIf { it.isNotEmpty() }?.let { source.uid to it }
        }.toMap()
    }

    /** What the page about [packageName] shows, which follows the sources as they change. */
    fun appPage(packageName: String): Flow<DiscoverAppPage> =
        combine(catalog, versionCatalog.compatibleVersions) { catalog, versions ->
            if (catalog == null) return@combine DiscoverAppPage.Loading
            val app = catalog.apps.firstOrNull { it.packageName == packageName }
                ?: return@combine DiscoverAppPage.NotPatched
            DiscoverAppPage.Patched(
                discoverAppDetails(
                    app = app,
                    info = catalog.info,
                    versions = versions[packageName].orEmpty(),
                    device = device
                )
            )
        }.flowOn(Dispatchers.Default)
}

/** What the id of a collection of a Google Play category starts with, before the category. */
const val CATEGORY_COLLECTION_PREFIX = "category_"

/** How long typing pauses before Google Play is searched for what was typed. */
private const val PLAY_SEARCH_DELAY_MS = 500L
