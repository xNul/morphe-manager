/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DiscoverHomeTest {
    private fun listing(packageName: String, category: String = "") = PlayListing(
        packageName = packageName, name = packageName, developer = "", description = "", screenshots = emptyList(),
        rating = "", downloads = "", updated = "", contentRating = "", category = category
    )

    private fun app(packageName: String, patches: Int, category: String? = null, installs: Long? = null) = DiscoverApp(
        packageName = packageName, name = packageName, gradientColors = null, description = null,
        sources = listOf(DiscoverSource(uid = 1, name = "Source", patchCount = patches)), installedApp = null,
        category = category, installs = installs
    )

    private val categories = mapOf("SOCIAL" to "Social", "VIDEO_PLAYERS" to "Video Players & Editors", "TOOLS" to "Tools")

    @Test
    fun `featured and most patched apps lead, then the index's categories, fuller rows and popular apps first, then Play's rows`() {
        val catalogue = listOf(
            app("social.a", 3, "Social", 10), app("social.b", 9, "Social", 5),
            app("video.a", 5, "Video", 1), app("video.b", 1, "Video", 300), app("video.c", 2, "Video", null),
            app("tools.only", 4, "Tools", 7), app("no.category", 7, null, 9)
        )
        val home = PlayHome(
            rows = listOf(
                PlayRow(id = "top_free", title = null, apps = listOf(listing("social.a"), listing("other.app"))),
                PlayRow(id = "home_0", title = "Empty", apps = emptyList())
            ),
            categories = categories
        )

        val rows = discoverHome(catalogue, featured = listOf("video.b", "not.listed"), home = home)

        assertEquals(listOf("featured", "most_patches", "patched_Video", "patched_Social", "top_free"), rows.map { it.id })
        assertEquals(listOf(null, null, "Video", "Social", null), rows.map { it.title })
        assertEquals(listOf(true, true, true, true, false), rows.map { it.patched })
        assertEquals(listOf("video.b"), rows[0].apps.map { it.listing.packageName })
        assertEquals(
            listOf("social.b", "no.category", "video.a", "tools.only", "social.a", "video.c", "video.b"),
            rows[1].apps.map { it.listing.packageName }
        )
        // Most installed first, an app with no count last
        assertEquals(listOf("video.b", "video.a", "video.c"), rows[2].apps.map { it.listing.packageName })
        // An app of Play's row the sources patch keeps its patches
        assertEquals(listOf(catalogue[0], null), rows[4].apps.map { it.app })
        // Without Play, the patched rows alone
        assertEquals(
            listOf("most_patches", "patched_Video", "patched_Social"),
            discoverHome(catalogue, featured = emptyList(), home = null).map { it.id }
        )
    }

    @Test
    fun `a search names the category it matches, whole, then at its start, then at a word's`() {
        assertEquals("TOOLS" to "Tools", categoryFor("tools", categories))
        assertEquals("SOCIAL" to "Social", categoryFor(" soc", categories))
        assertEquals("VIDEO_PLAYERS" to "Video Players & Editors", categoryFor("edit", categories))
        assertNull(categoryFor("so", categories))
        assertNull(categoryFor("youtube", categories))
    }
}
