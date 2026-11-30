/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import app.morphe.manager.domain.bundles.BundledAppTarget
import app.morphe.manager.patcher.patch.CompatiblePackage
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.patcher.patch.PatchInfo
import app.morphe.patcher.patch.AppTarget
import app.morphe.patcher.patch.FormFactor
import app.morphe.patcher.patch.SupportedAbi
import kotlinx.collections.immutable.persistentListOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private const val APP = "com.instagram.android"

class DiscoverAppDetailsTest {
    private val phone = DeviceProfile(sdkInt = 34, abis = listOf("arm64-v8a", "armeabi-v7a"), formFactor = FormFactor.MOBILE)

    private fun patch(
        name: String,
        include: Boolean = true,
        description: String? = null,
        packageName: String? = APP
    ) = PatchInfo(
        name = name,
        description = description,
        include = include,
        compatiblePackages = persistentListOf(CompatiblePackage(packageName = packageName, versions = null)),
        options = null
    )

    private fun source(uid: Int, vararg patches: PatchInfo) = uid to PatchBundleInfo.Global(
        name = "Source $uid",
        version = null,
        uid = uid,
        enabled = true,
        patches = patches.toList()
    )

    private fun target(
        version: String,
        minSdk: Int? = null,
        abis: Map<SupportedAbi, Int>? = null,
        formFactor: FormFactor? = null,
        experimental: Boolean = false
    ) = BundledAppTarget(
        target = AppTarget(version = version, versionCodes = abis, isExperimental = experimental, minSdk = minSdk),
        bundleUid = 1,
        bundleName = "Source 1",
        formFactor = formFactor
    )

    private fun details(
        sources: List<Pair<Int, PatchBundleInfo.Global>> = listOf(source(1, patch("Hide ads"))),
        versions: List<BundledAppTarget> = emptyList(),
        device: DeviceProfile = phone
    ): DiscoverAppDetails {
        val info = sources.toMap()
        val app = discoverApps(info, emptyMap(), emptyMap(), emptyList()).single()
        return discoverAppDetails(app, info, versions, device)
    }

    @Test
    fun `top patches are those most sources have, recommended ones first, then by name`() {
        val top = details(
            sources = listOf(
                source(1, patch("Hide ads"), patch("Zoom", include = false), patch("Alpha", include = false), patch("Beta")),
                source(2, patch("hide ads"), patch("Zoom", include = false)),
                source(3, patch("Hide Ads"), patch("Extra"))
            )
        ).topPatches

        assertEquals(listOf("Hide ads", "Zoom", "Beta", "Extra"), top.map { it.name })
        assertEquals(listOf(3, 2, 1, 1), top.map { it.sourceCount })
        assertEquals(DISCOVER_TOP_PATCH_COUNT, top.size)
    }

    @Test
    fun `a patch takes the first description any source gives it, and universal patches are left out`() {
        val top = details(
            sources = listOf(
                source(1, patch("Hide ads", description = " "), patch("Universal", packageName = null)),
                source(2, patch("Hide ads", description = "Removes ads"))
            )
        ).topPatches

        assertEquals(listOf(DiscoverPatch("Hide ads", "Removes ads", sourceCount = 2, recommended = true)), top)
    }

    @Test
    fun `sources that take any version support every device`() {
        val details = details(versions = emptyList())
        assertEquals(DeviceSupport.Supported, details.support)
        assertNull(details.newestVersion)
    }

    @Test
    fun `the newest version is the newest one this device can patch`() {
        val details = details(
            versions = listOf(
                target("3.0", minSdk = 36),
                target("2.0"),
                target("1.0")
            )
        )
        assertEquals(DeviceSupport.Supported, details.support)
        assertEquals("2.0", details.newestVersion)
    }

    @Test
    fun `experimental versions are only offered by a source that turned them on`() {
        val details = details(versions = listOf(target("3.0", experimental = true), target("2.0")))
        assertEquals("2.0", details.newestVersion)
    }

    @Test
    fun `an app only patched for TVs is not for a phone`() {
        val details = details(versions = listOf(target("2.0", formFactor = FormFactor.TV)))
        assertEquals(DeviceSupport.OtherFormFactor(setOf(FormFactor.TV)), details.support)
        assertNull(details.newestVersion)
    }

    @Test
    fun `every version needing a newer Android names the lowest it needs`() {
        val details = details(versions = listOf(target("3.0", minSdk = 36), target("2.0", minSdk = 35)))
        assertEquals(DeviceSupport.NeedsNewerAndroid(35), details.support)
    }

    @Test
    fun `builds named only for other ABIs leave the device without one`() {
        val details = details(versions = listOf(target("2.0", abis = mapOf(SupportedAbi.X86_64 to 100))))
        assertEquals(DeviceSupport.NoBuildForAbi(phone.abis), details.support)
    }

    @Test
    fun `a build for any ABI the device runs is enough`() {
        val details = details(versions = listOf(target("2.0", abis = mapOf(SupportedAbi.ARMEABI_V7A to 100))))
        assertEquals(DeviceSupport.Supported, details.support)
        assertEquals("2.0", details.newestVersion)
    }
}
