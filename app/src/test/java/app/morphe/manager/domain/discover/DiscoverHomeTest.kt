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

    private fun app(packageName: String, patches: Int) = DiscoverApp(
        packageName = packageName, name = packageName, gradientColors = null, description = null,
        sources = listOf(DiscoverSource(uid = 1, name = "Source", patchCount = patches)), installedApp = null
    )

    private val categories = mapOf("SOCIAL" to "Social", "VIDEO_PLAYERS" to "Video Players & Editors", "TOOLS" to "Tools")

    @Test
    fun `the most patched apps lead, then patched apps by category, fuller rows and more patches first, then Play's rows`() {
        val catalogue = listOf(
            app("social.a", 3), app("social.b", 9), app("video.a", 5), app("video.b", 1), app("video.c", 2),
            app("tools.only", 4), app("not.on.play", 7)
        )
        val listings = mapOf(
            "social.a" to listing("social.a", "SOCIAL"), "social.b" to listing("social.b", "SOCIAL"),
            "video.a" to listing("video.a", "VIDEO_PLAYERS"), "video.b" to listing("video.b", "VIDEO_PLAYERS"),
            "video.c" to listing("video.c", "VIDEO_PLAYERS"), "tools.only" to listing("tools.only", "TOOLS")
        )
        val home = PlayHome(
            rows = listOf(
                PlayRow(id = "top_free", title = null, apps = listOf(listing("social.a"), listing("other.app"))),
                PlayRow(id = "home_0", title = "Empty", apps = emptyList())
            ),
            categories = categories
        )

        val rows = discoverHome(catalogue, listings, home)

        assertEquals(listOf("most_patches", "patched_VIDEO_PLAYERS", "patched_SOCIAL", "top_free"), rows.map { it.id })
        assertEquals(listOf(null, "Video Players & Editors", "Social", null), rows.map { it.title })
        assertEquals(listOf(true, true, true, false), rows.map { it.patched })
        // Every patched app, one Play has no listing of under the name the sources give it
        assertEquals(
            listOf("social.b", "not.on.play", "video.a", "tools.only", "social.a", "video.c", "video.b"),
            rows[0].apps.map { it.listing.packageName }
        )
        assertEquals(listOf("video.a", "video.c", "video.b"), rows[1].apps.map { it.listing.packageName })
        // An app of Play's row the sources patch keeps its patches
        assertEquals(listOf(catalogue[0], null), rows[3].apps.map { it.app })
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
