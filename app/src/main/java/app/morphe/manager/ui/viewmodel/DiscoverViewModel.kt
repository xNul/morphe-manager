/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.morphe.manager.domain.discover.DiscoverApp
import app.morphe.manager.domain.discover.DiscoverSort
import app.morphe.manager.domain.discover.discoverApps
import app.morphe.manager.domain.discover.sortedFor
import app.morphe.manager.domain.repository.InstalledAppRepository
import app.morphe.manager.domain.repository.PatchBundleRepository
import app.morphe.manager.domain.repository.SourceMuteRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** What the Discover page shows. */
sealed interface DiscoverState {
    /** The sources are still being read. */
    data object Loading : DiscoverState

    /** The apps the sources patch, in the order picked, which is empty when they patch none. */
    data class Ready(val apps: List<DiscoverApp>) : DiscoverState
}

/** Lists the apps the added sources patch, for the Discover page. */
class DiscoverViewModel(
    patchBundleRepository: PatchBundleRepository,
    sourceMuteRepository: SourceMuteRepository,
    installedAppRepository: InstalledAppRepository
) : ViewModel() {
    private val _sort = MutableStateFlow(DiscoverSort.PATCHES)
    val sort: StateFlow<DiscoverSort> = _sort.asStateFlow()

    // Built again only when the sources, their apps or the installs change, not when the order does
    private val apps = combine(
        patchBundleRepository.bundleState,
        sourceMuteRepository.mutedSources,
        installedAppRepository.getAll()
    ) { bundleState, keptFrom, installedApps ->
        (bundleState as? PatchBundleRepository.BundleState.Ready)?.let { ready ->
            discoverApps(
                info = ready.info,
                sourceNames = ready.sources.mapValues { (_, source) -> source.displayTitle },
                keptFrom = keptFrom,
                installedApps = installedApps
            )
        }
    }
        .conflate()
        .flowOn(Dispatchers.Default)

    val state: StateFlow<DiscoverState> = combine(apps, _sort) { apps, sort ->
        apps?.let { DiscoverState.Ready(it.sortedFor(sort)) } ?: DiscoverState.Loading
    }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DiscoverState.Loading)

    fun setSort(sort: DiscoverSort) {
        _sort.value = sort
    }
}
