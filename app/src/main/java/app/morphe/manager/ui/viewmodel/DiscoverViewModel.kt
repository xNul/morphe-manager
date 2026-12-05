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
import app.morphe.manager.domain.discover.DiscoverSort
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.domain.discover.SourceSetupOptions
import app.morphe.manager.domain.discover.discoverAppDetails
import app.morphe.manager.domain.discover.discoverApps
import app.morphe.manager.domain.discover.sortedFor
import app.morphe.manager.domain.discover.sourceSetupOptions
import app.morphe.manager.domain.repository.InstalledAppRepository
import app.morphe.manager.domain.repository.PatchBundleRepository
import app.morphe.manager.domain.repository.PlayStoreRepository
import app.morphe.manager.domain.repository.SourceMuteRepository
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.patcher.patch.PatchInfo
import app.morphe.manager.util.PM
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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

/** The apps the sources patch, with the source information they were read from. */
private class DiscoverCatalog(val info: Map<Int, PatchBundleInfo.Global>, val apps: List<DiscoverApp>)

/** Lists the apps the added sources patch, for the Discover page and its page about each app. */
class DiscoverViewModel(
    patchBundleRepository: PatchBundleRepository,
    sourceMuteRepository: SourceMuteRepository,
    installedAppRepository: InstalledAppRepository,
    private val versionCatalog: AppVersionCatalog,
    pm: PM,
    private val localApkSources: LocalApkSources,
    private val playStore: PlayStoreRepository,
    prefs: PreferencesManager,
    private val app: Application
) : ViewModel() {
    /** Whether patches are picked by hand for every run, which Ready to patch tells the user. */
    val expertMode: Flow<Boolean> = prefs.useExpertMode.flow

    private val _sort = MutableStateFlow(DiscoverSort.PATCHES)
    val sort: StateFlow<DiscoverSort> = _sort.asStateFlow()

    private val device = DeviceProfile(
        sdkInt = Build.VERSION.SDK_INT,
        abis = Build.SUPPORTED_ABIS.toList(),
        formFactor = pm.deviceFormFactor()
    )

    // Built again only when the sources, their apps or the installs change, not when the order does
    private val catalog = combine(
        patchBundleRepository.bundleState,
        sourceMuteRepository.mutedSources,
        installedAppRepository.getAll()
    ) { bundleState, keptFrom, installedApps ->
        (bundleState as? PatchBundleRepository.BundleState.Ready)?.let { ready ->
            DiscoverCatalog(
                info = ready.info,
                apps = discoverApps(
                    info = ready.info,
                    sourceNames = ready.sources.mapValues { (_, source) -> source.displayTitle },
                    keptFrom = keptFrom,
                    installedApps = installedApps
                )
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
    private var sortBeforeSearch = DiscoverSort.PATCHES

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

    /**
     * What the page about [packageName] shows, null while the sources are read or once none of
     * them patches the app anymore.
     */
    fun appDetails(packageName: String): Flow<DiscoverAppDetails?> =
        combine(catalog, versionCatalog.compatibleVersions) { catalog, versions ->
            val app = catalog?.apps?.firstOrNull { it.packageName == packageName } ?: return@combine null
            discoverAppDetails(
                app = app,
                info = catalog.info,
                versions = versions[packageName].orEmpty(),
                device = device
            )
        }.flowOn(Dispatchers.Default)
}
