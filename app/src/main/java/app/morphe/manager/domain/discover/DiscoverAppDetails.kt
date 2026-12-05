/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable
import app.morphe.manager.domain.bundles.BundledAppTarget
import app.morphe.manager.domain.bundles.offered
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.patcher.patch.PatchInfo
import app.morphe.patcher.patch.FormFactor

/** The device patches are for, as far as the sources' version declarations ask about it. */
@Immutable
data class DeviceProfile(
    val sdkInt: Int,
    /** The ABIs the device runs, most preferred first, as Android lists them. */
    val abis: List<String>,
    val formFactor: FormFactor
)

/** Whether the sources' versions of an app can be patched for this device, and if not, why. */
sealed interface DeviceSupport {
    data object Supported : DeviceSupport

    /** Every version is for another kind of device, such as a TV. */
    data class OtherFormFactor(val formFactors: Set<FormFactor>) : DeviceSupport

    /** Every version needs a newer Android than the device runs, [minSdk] at the least. */
    data class NeedsNewerAndroid(val minSdk: Int) : DeviceSupport

    /** Every version names its builds, and none is for an ABI the device runs. */
    data class NoBuildForAbi(val deviceAbis: List<String>) : DeviceSupport
}

/**
 * A patch for an app as Discover shows it, put together from every source that has one by its name.
 *
 * @param sourceCount How many of the app's sources have a patch by this name.
 * @param recommended Whether any of them applies it by default.
 */
@Immutable
data class DiscoverPatch(
    val name: String,
    val description: String?,
    val sourceCount: Int,
    val recommended: Boolean
)

/**
 * What Discover's page about an app shows beyond its card.
 *
 * @param topPatches The patches most of its sources have, recommended ones first.
 * @param newestVersion The newest version the device can patch, null when the sources take any.
 */
@Immutable
data class DiscoverAppDetails(
    val app: DiscoverApp,
    val topPatches: List<DiscoverPatch>,
    val newestVersion: String?,
    val support: DeviceSupport
)

/** How many patches the app page shows before "See all patches". */
const val DISCOVER_TOP_PATCH_COUNT = 4

/**
 * The page about [app]: its top patches out of the sources it lists, and the versions of it in
 * [versions], the targets the sources name for it, against [device].
 */
fun discoverAppDetails(
    app: DiscoverApp,
    info: Map<Int, PatchBundleInfo.Global>,
    versions: List<BundledAppTarget>,
    device: DeviceProfile
): DiscoverAppDetails {
    val (support, patchable) = deviceSupport(versions.offered(), device)
    return DiscoverAppDetails(
        app = app,
        topPatches = topPatches(app, info),
        newestVersion = patchable.mapNotNull { it.target.takeIf { target -> target.version != null } }.maxOrNull()?.version,
        support = support
    )
}

/**
 * The patches of [app] most of its sources have, ties broken by recommended ones and then by name.
 * Patches are matched across sources by name alone, as sources share no other key for them. An
 * app no added source patches has its community sources' patches, which come without descriptions.
 */
private fun topPatches(app: DiscoverApp, info: Map<Int, PatchBundleInfo.Global>): List<DiscoverPatch> {
    if (app.sources.isEmpty()) return app.communitySources
        .flatMap { source -> source.patches.distinctBy { it.name.lowercase() }.map { source to it } }
        .groupBy { (_, patch) -> patch.name.lowercase() }
        .values
        .map { entries ->
            DiscoverPatch(
                name = entries.first().second.name,
                description = null,
                sourceCount = entries.size,
                recommended = entries.any { (_, patch) -> patch.recommended }
            )
        }
        .sortedWith(topOrder)
        .take(DISCOVER_TOP_PATCH_COUNT)

    val byName = linkedMapOf<String, MutableList<Pair<Int, PatchInfo>>>()
    app.sources.forEach { source ->
        info[source.uid]?.patches.orEmpty()
            .filter { patch -> patch.compatiblePackages?.any { it.packageName == app.packageName } == true }
            .forEach { patch -> byName.getOrPut(patch.displayName.lowercase()) { mutableListOf() } += source.uid to patch }
    }

    return byName.values
        .map { entries ->
            val patches = entries.map { it.second }
            DiscoverPatch(
                name = patches.first().displayName,
                description = patches.firstNotNullOfOrNull { it.description?.takeIf(String::isNotBlank) },
                sourceCount = entries.mapTo(mutableSetOf()) { it.first }.size,
                recommended = patches.any { it.include }
            )
        }
        .sortedWith(topOrder)
        .take(DISCOVER_TOP_PATCH_COUNT)
}

/** The order of an app's top patches: in the most sources, then recommended, then by name. */
private val topOrder = compareByDescending<DiscoverPatch> { it.sourceCount }
    .thenByDescending { it.recommended }
    .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }

/**
 * Which of [targets] [device] can patch: those built for its kind of device, for its Android
 * version, and, where a target names the builds it takes, for one of its ABIs. When none is left,
 * the first check that emptied the list is the reason given. No targets at all means the sources
 * take any version.
 */
internal fun deviceSupport(
    targets: List<BundledAppTarget>,
    device: DeviceProfile
): Pair<DeviceSupport, List<BundledAppTarget>> {
    if (targets.isEmpty()) return DeviceSupport.Supported to targets

    val forDevice = targets.filter { device.formFactor.isCoveredBy(it.formFactor) }
    if (forDevice.isEmpty()) {
        return DeviceSupport.OtherFormFactor(targets.mapNotNullTo(mutableSetOf()) { it.formFactor }) to forDevice
    }

    val forAndroid = forDevice.filter { target -> target.target.minSdk.let { it == null || device.sdkInt >= it } }
    if (forAndroid.isEmpty()) {
        return DeviceSupport.NeedsNewerAndroid(forDevice.mapNotNull { it.target.minSdk }.min()) to forAndroid
    }

    val abis = device.abis.toTypedArray()
    val forAbi = forAndroid.filter { it.abiBuildCodes == null || it.abiBuild(abis) != null }
    if (forAbi.isEmpty()) return DeviceSupport.NoBuildForAbi(device.abis) to forAbi

    return DeviceSupport.Supported to forAbi
}
