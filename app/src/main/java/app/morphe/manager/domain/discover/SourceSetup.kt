/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable
import app.morphe.manager.domain.bundles.BundledAppTarget
import app.morphe.manager.domain.bundles.offered
import app.morphe.manager.domain.repository.PatchBundleRepository.Companion.DEFAULT_SOURCE_UID
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.patcher.patch.AppTarget

/**
 * A source that patches an app at one version, as the picker offers it.
 *
 * @param patchCount How many of the source's own patches apply at that version.
 * @param recommendedCount How many of those the source applies by default, its recommended set.
 * @param target The source's target for the version, null for a source that takes any version.
 */
@Immutable
data class SetupSource(
    val uid: Int,
    val name: String,
    val patchCount: Int,
    val recommendedCount: Int,
    val target: BundledAppTarget?
)

/**
 * A version of an app the picker offers, with the sources that patch it, most patches first.
 * A null [version] stands for any version, when no source names one.
 */
@Immutable
data class SetupVersion(val version: String?, val sources: List<SetupSource>) {
    val maxPatchCount: Int get() = sources.maxOfOrNull { it.patchCount } ?: 0
}

/** What a run is set up with: one version and the one source it is patched from at it. */
@Immutable
data class SourceSetup(val version: String?, val sourceUid: Int)

/**
 * The versions and sources an app can be set up with, newest version first, and the rules that
 * move between them: one source per run, as Morphe's simple mode patches, since two sources can
 * patch the same code. Mixing sources stays with Expert mode's patch selection.
 */
@Immutable
class SourceSetupOptions(val versions: List<SetupVersion>, private val allSources: List<DiscoverSource>) {
    /**
     * Morphe's own source at the newest version it patches, where it patches the app. Otherwise the
     * newest version any source patches, from the source with the most patches at it.
     */
    val recommended: SourceSetup? = versions.firstNotNullOfOrNull { offered ->
        offered.sources.firstOrNull { it.uid == DEFAULT_SOURCE_UID }?.let { SourceSetup(offered.version, it.uid) }
    } ?: versions.firstOrNull()?.let { newest ->
        SourceSetup(newest.version, newest.sources.first().uid)
    }

    /** One source patches the app at every version offered, which leaves nothing to pick between. */
    val singleSource: Boolean get() = versions.flatMapTo(mutableSetOf()) { it.sources.map(SetupSource::uid) }.size == 1

    fun isRecommended(setup: SourceSetup): Boolean = setup == recommended

    fun version(version: String?): SetupVersion? = versions.firstOrNull { it.version == version }

    /** The offered source of [setup], with its target for the version the run looks an APK up at. */
    fun source(setup: SourceSetup): SetupSource? = version(setup.version)?.sources?.firstOrNull { it.uid == setup.sourceUid }

    /**
     * [current] moved to [version]: its source if that patches the version too, or else the one
     * with the most patches at it.
     */
    fun withVersion(current: SourceSetup, version: String?): SourceSetup {
        val offered = version(version) ?: return current
        val kept = offered.sources.firstOrNull { it.uid == current.sourceUid } ?: offered.sources.first()
        return SourceSetup(version, kept.uid)
    }

    /** [current] patched from [sourceUid] instead, which only a source patching its version can be. */
    fun withSource(current: SourceSetup, sourceUid: Int): SourceSetup =
        if (version(current.version)?.sources?.any { it.uid == sourceUid } == true) current.copy(sourceUid = sourceUid)
        else current

    /** The app's sources that do not patch [version], to be named under the ones that do. */
    fun unsupportedAt(version: String?): List<DiscoverSource> {
        val supporting = version(version)?.sources.orEmpty().mapTo(mutableSetOf()) { it.uid }
        return allSources.filter { it.uid !in supporting }
    }
}

/**
 * The versions [app] can be patched at on [device], out of [versions], the targets its sources
 * name for it, and the sources patching each. A source naming no version takes any, so it joins
 * every version the others name, or stands for any version when none of them names one. A source
 * whose every version is beyond the device is left out.
 */
fun sourceSetupOptions(
    app: DiscoverApp,
    info: Map<Int, PatchBundleInfo.Global>,
    versions: List<BundledAppTarget>,
    device: DeviceProfile
): SourceSetupOptions {
    val patchable = deviceSupport(versions.offered(), device).second.filter { it.target.version != null }
    val namingVersions = versions.mapTo(mutableSetOf()) { it.bundleUid }
    val anyVersion = app.sources.filter { it.uid !in namingVersions }

    fun patchesAt(uid: Int, version: String?) =
        info[uid]?.patches.orEmpty().filter { patch ->
            !patch.isUniversal && patch.compatiblePackages?.any { it.packageName == app.packageName } == true &&
                    (version == null || patch.supports(app.packageName, version))
        }

    fun setupSource(source: DiscoverSource, version: String?, target: BundledAppTarget?): SetupSource {
        val patches = patchesAt(source.uid, version)
        return SetupSource(source.uid, source.name, patches.size, patches.count { it.include }, target)
    }

    fun sourcesFor(version: String?, listing: List<BundledAppTarget>): List<SetupSource> {
        val named = listing.map { target -> setupSource(app.sources.first { it.uid == target.bundleUid }, version, target) }
        val any = anyVersion.map { setupSource(it, version, null) }
        return (named + any)
            .distinctBy { it.uid }
            .sortedWith(compareByDescending<SetupSource> { it.patchCount }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    val byVersion = patchable
        .filter { target -> app.sources.any { it.uid == target.bundleUid } }
        .groupBy { it.target.version!! }
    val setupVersions = if (byVersion.isEmpty()) {
        listOfNotNull(sourcesFor(null, emptyList()).takeIf { it.isNotEmpty() }?.let { SetupVersion(null, it) })
    } else {
        byVersion.entries
            .sortedByDescending { (version, _) -> AppTarget(version) }
            .map { (version, listing) -> SetupVersion(version, sourcesFor(version, listing)) }
    }
    return SourceSetupOptions(setupVersions, app.sources)
}
