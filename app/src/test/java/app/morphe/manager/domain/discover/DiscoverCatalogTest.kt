/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import app.morphe.manager.data.room.apps.installed.InstallType
import app.morphe.manager.data.room.apps.installed.InstalledApp
import app.morphe.manager.patcher.patch.CompatiblePackage
import app.morphe.manager.patcher.patch.PatchBundleInfo
import app.morphe.manager.patcher.patch.PatchInfo
import kotlinx.collections.immutable.toPersistentList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val INSTAGRAM = "com.instagram.android"
private const val REDDIT = "com.reddit.frontpage"
private const val UNKNOWN = "com.example.unknown"

class DiscoverCatalogTest {
    private fun app(packageName: String, displayName: String? = null) =
        CompatiblePackage(packageName = packageName, versions = null, displayName = displayName)

    private fun patch(name: String, vararg apps: CompatiblePackage) = PatchInfo(
        name = name,
        description = null,
        include = true,
        compatiblePackages = apps.toList().toPersistentList(),
        options = null
    )

    private val universal = PatchInfo(
        name = "Universal",
        description = null,
        include = true,
        compatiblePackages = null,
        options = null
    )

    private fun source(uid: Int, vararg patches: PatchInfo, enabled: Boolean = true) = uid to PatchBundleInfo.Global(
        name = "Source $uid",
        version = null,
        uid = uid,
        enabled = enabled,
        patches = patches.toList()
    )

    private fun install(currentPackageName: String, originalPackageName: String, isClone: Boolean = false) = InstalledApp(
        currentPackageName = currentPackageName,
        originalPackageName = originalPackageName,
        version = "1.0",
        installType = InstallType.DEFAULT,
        isClone = isClone
    )

    private fun apps(
        vararg sources: Pair<Int, PatchBundleInfo.Global>,
        keptFrom: Map<String, Set<Int>> = emptyMap(),
        installedApps: List<InstalledApp> = emptyList()
    ) = discoverApps(
        info = sources.toMap(),
        sourceNames = sources.associate { (uid, _) -> uid to "Named $uid" },
        keptFrom = keptFrom,
        installedApps = installedApps
    ).associateBy { it.packageName }

    @Test
    fun `every app an enabled source patches is listed once, with each source's own patch count`() {
        val listed = apps(
            source(1, patch("Hide ads", app(INSTAGRAM)), patch("Hide reels", app(INSTAGRAM)), patch("Hide ads", app(REDDIT))),
            source(2, patch("No ads", app(INSTAGRAM)))
        )

        assertEquals(setOf(INSTAGRAM, REDDIT), listed.keys)
        assertEquals(
            listOf(DiscoverSource(1, "Named 1", 2), DiscoverSource(2, "Named 2", 1)),
            listed.getValue(INSTAGRAM).sources
        )
        assertEquals(listOf(DiscoverSource(1, "Named 1", 1)), listed.getValue(REDDIT).sources)
    }

    @Test
    fun `universal patches bring no app`() {
        assertTrue(apps(source(1, universal)).isEmpty())
    }

    @Test
    fun `a disabled source brings nothing`() {
        val listed = apps(source(1, patch("Hide ads", app(INSTAGRAM)), enabled = false))
        assertTrue(listed.isEmpty())
    }

    @Test
    fun `a source kept from an app does not bring it, as on the Apps tab`() {
        val listed = apps(
            source(1, patch("Hide ads", app(INSTAGRAM)), patch("Hide ads", app(REDDIT))),
            source(2, patch("No ads", app(INSTAGRAM))),
            keptFrom = mapOf(INSTAGRAM to setOf(1), REDDIT to setOf(1))
        )

        assertEquals(setOf(INSTAGRAM), listed.keys)
        assertEquals(listOf(2), listed.getValue(INSTAGRAM).sources.map { it.uid })
    }

    @Test
    fun `the patch count is the most any one source has, not the sum, and that source comes first`() {
        val listed = apps(
            source(1, patch("Hide ads", app(INSTAGRAM))),
            source(2, patch("No ads", app(INSTAGRAM)), patch("No reels", app(INSTAGRAM)), patch("No stories", app(INSTAGRAM)))
        )

        val instagram = listed.getValue(INSTAGRAM)
        assertEquals(3, instagram.maxPatchCount)
        assertEquals(listOf(2, 1), instagram.sources.map { it.uid })
    }

    @Test
    fun `an app is named by its sources, or else by the package it is known as`() {
        val listed = apps(
            source(1, patch("Hide ads", app(INSTAGRAM, displayName = "Instagram")), patch("Fix", app(UNKNOWN)))
        )

        assertEquals("Instagram", listed.getValue(INSTAGRAM).name)
        assertEquals(UNKNOWN, listed.getValue(UNKNOWN).name)
    }

    @Test
    fun `an app with a tracked install is marked by it, the original install over a clone`() {
        val original = install("app.morphe.android.instagram", INSTAGRAM)
        val clone = install("app.morphe.android.instagram.clone", INSTAGRAM, isClone = true)
        val listed = apps(
            source(1, patch("Hide ads", app(INSTAGRAM)), patch("Hide ads", app(REDDIT))),
            installedApps = listOf(clone, original)
        )

        assertSame(original, listed.getValue(INSTAGRAM).installedApp)
        assertNull(listed.getValue(REDDIT).installedApp)
    }

    @Test
    fun `sorted by patches, most first, ties by name`() {
        val listed = listOf(
            discoverApp("b", "Beta", 3),
            discoverApp("a", "alpha", 3),
            discoverApp("c", "Gamma", 9)
        )

        assertEquals(listOf("c", "a", "b"), listed.sortedFor(DiscoverSort.PATCHES).map { it.packageName })
    }

    @Test
    fun `sorted by name regardless of case, ties by package`() {
        val listed = listOf(
            discoverApp("z.second", "Same", 1),
            discoverApp("b", "beta", 9),
            discoverApp("a.first", "Same", 5),
            discoverApp("c", "Alpha", 1)
        )

        assertEquals(listOf("c", "b", "a.first", "z.second"), listed.sortedFor(DiscoverSort.NAME).map { it.packageName })
    }

    private fun discoverApp(packageName: String, name: String, patches: Int) = DiscoverApp(
        packageName = packageName,
        name = name,
        gradientColors = null,
        description = null,
        sources = listOf(DiscoverSource(1, "Source", patches)),
        installedApp = null
    )
}
