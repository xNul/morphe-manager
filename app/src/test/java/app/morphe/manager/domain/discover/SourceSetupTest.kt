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
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableSet
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val APP = "com.instagram.android"

class SourceSetupTest {
    private val phone = DeviceProfile(sdkInt = 34, abis = listOf("arm64-v8a"), formFactor = FormFactor.MOBILE)

    /** A patch for [APP] at [versions], or at any version when none is given. */
    private fun patch(name: String, vararg versions: String, include: Boolean = true) = PatchInfo(
        name = name,
        description = null,
        include = include,
        compatiblePackages = persistentListOf(
            CompatiblePackage(packageName = APP, versions = versions.toSet().takeIf { it.isNotEmpty() }?.toImmutableSet())
        ),
        options = null
    )

    private fun source(uid: Int, vararg patches: PatchInfo) = uid to PatchBundleInfo.Global(
        name = "Source $uid",
        version = null,
        uid = uid,
        enabled = true,
        patches = patches.toList()
    )

    private fun target(uid: Int, version: String, minSdk: Int? = null, experimental: Boolean = false) = BundledAppTarget(
        target = AppTarget(version = version, isExperimental = experimental, minSdk = minSdk),
        bundleUid = uid,
        bundleName = "Source $uid"
    )

    private fun options(
        sources: List<Pair<Int, PatchBundleInfo.Global>>,
        versions: List<BundledAppTarget>
    ): SourceSetupOptions {
        val info = sources.toMap()
        val names = sources.associate { (uid, bundle) -> uid to bundle.name }
        val app = discoverApps(info, names, emptyMap(), emptyList()).single()
        return sourceSetupOptions(app, info, versions, phone)
    }

    // Source 1 patches 2.0 with three patches and 1.0 with one; source 2 patches 2.0 with two
    private val twoSources = options(
        sources = listOf(
            source(1, patch("A", "2.0"), patch("B", "2.0"), patch("C", "1.0", "2.0")),
            source(2, patch("X", "2.0"), patch("Y", "2.0"))
        ),
        versions = listOf(target(1, "2.0"), target(1, "1.0"), target(2, "2.0"))
    )

    @Test
    fun `versions come newest first, each with its sources, most patches first`() {
        assertEquals(listOf("2.0", "1.0"), twoSources.versions.map { it.version })
        assertEquals(listOf(1 to 3, 2 to 2), twoSources.version("2.0")!!.sources.map { it.uid to it.patchCount })
        assertEquals(listOf(1 to 1), twoSources.version("1.0")!!.sources.map { it.uid to it.patchCount })
    }

    @Test
    fun `the recommended setup is the newest version from the source with the most patches at it`() {
        assertEquals(SourceSetup("2.0", 1), twoSources.recommended)
        assertTrue(twoSources.isRecommended(SourceSetup("2.0", 1)))
        assertFalse(twoSources.isRecommended(SourceSetup("2.0", 2)))
    }

    @Test
    fun `Morphe's own source is recommended wherever it patches the app, at its newest version`() {
        // Source 0, Morphe's, patches only the older version, with fewer patches than source 1
        val options = options(
            sources = listOf(source(0, patch("M", "1.0")), source(1, patch("A", "2.0", "1.0"), patch("B", "2.0", "1.0"))),
            versions = listOf(target(0, "1.0"), target(1, "2.0"), target(1, "1.0"))
        )
        assertEquals(SourceSetup("1.0", 0), options.recommended)
    }

    @Test
    fun `switching version keeps the source where it patches that version`() {
        assertEquals(SourceSetup("1.0", 1), twoSources.withVersion(SourceSetup("2.0", 1), "1.0"))
    }

    @Test
    fun `switching to a version the source does not patch takes the one with the most patches there`() {
        assertEquals(SourceSetup("1.0", 1), twoSources.withVersion(SourceSetup("2.0", 2), "1.0"))
    }

    @Test
    fun `only a source patching the version can be picked`() {
        assertEquals(SourceSetup("2.0", 2), twoSources.withSource(SourceSetup("2.0", 1), 2))
        assertEquals(SourceSetup("1.0", 1), twoSources.withSource(SourceSetup("1.0", 1), 2))
    }

    @Test
    fun `sources not patching a version are named for it`() {
        assertEquals(listOf(2), twoSources.unsupportedAt("1.0").map { it.uid })
        assertTrue(twoSources.unsupportedAt("2.0").isEmpty())
    }

    @Test
    fun `the source a setup names comes with its target for the version`() {
        assertEquals(target(2, "2.0"), twoSources.source(SourceSetup("2.0", 2))?.target)
    }

    @Test
    fun `a source naming no version patches every version the others name`() {
        val options = options(
            sources = listOf(source(1, patch("A", "2.0")), source(2, patch("Any"))),
            versions = listOf(target(1, "2.0"))
        )
        assertEquals(listOf(1, 2), options.version("2.0")!!.sources.map { it.uid })
        assertNull(options.source(SourceSetup("2.0", 2))?.target)
    }

    @Test
    fun `sources naming no version at all offer any version`() {
        val options = options(sources = listOf(source(1, patch("A"), patch("B"))), versions = emptyList())
        assertEquals(listOf<String?>(null), options.versions.map { it.version })
        assertEquals(SourceSetup(null, 1), options.recommended)
        assertTrue(options.singleSource)
    }

    @Test
    fun `versions the device cannot patch, and experimental ones a source has not turned on, are left out`() {
        val options = options(
            sources = listOf(source(1, patch("A", "3.0", "2.5", "2.0"))),
            versions = listOf(target(1, "3.0", minSdk = 36), target(1, "2.5", experimental = true), target(1, "2.0"))
        )
        assertEquals(listOf("2.0"), options.versions.map { it.version })
    }

    @Test
    fun `a source's recommended set at a version is the patches it applies by default there`() {
        val options = options(
            sources = listOf(source(1, patch("A", "2.0"), patch("B", "2.0", include = false), patch("C", "1.0"))),
            versions = listOf(target(1, "2.0"), target(1, "1.0"))
        )
        val atNewest = options.version("2.0")!!.sources.single()
        assertEquals(2, atNewest.patchCount)
        assertEquals(1, atNewest.recommendedCount)
    }

    @Test
    fun `one source across every version leaves nothing to pick between`() {
        val options = options(
            sources = listOf(source(1, patch("A", "2.0", "1.0"))),
            versions = listOf(target(1, "2.0"), target(1, "1.0"))
        )
        assertTrue(options.singleSource)
        assertFalse(twoSources.singleSource)
    }
}
