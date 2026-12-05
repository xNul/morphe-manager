/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import android.app.Application
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.Artwork
import com.aurora.gplayapi.model.ContentRating
import com.aurora.gplayapi.model.Rating
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals

// Robolectric for the HTML the description comes in
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PlayListingTest {
    private val app = App(
        packageName = "com.example.app",
        displayName = "Example",
        developerName = "Example Inc.",
        description = "Share what&#39;s new.<br><br>Follow friends &amp; family.",
        screenshots = listOf("a", "", "b", "a").map { Artwork(url = if (it.isEmpty()) "" else "https://play-lh.example/$it") },
        rating = Rating(average = 4.21f),
        labeledRating = "4.2",
        downloadString = "1M+",
        updatedOn = "Nov 23, 2026",
        contentRating = ContentRating(title = "Teen")
    )

    @Test
    fun `the description comes as plain text, entities and line breaks read`() {
        assertEquals("Share what's new.\n\nFollow friends & family.", playListing(app).description)
    }

    @Test
    fun `screenshots keep Play's order, skip empty and repeated links and are asked for at one height`() {
        assertEquals(
            listOf("https://play-lh.example/a=h720", "https://play-lh.example/b=h720"),
            playListing(app).screenshots
        )
    }

    @Test
    fun `an app nobody rated shows no rating`() {
        assertEquals("4.2", playListing(app).rating)
        assertEquals("", playListing(app.copy(rating = Rating(), labeledRating = "0.0")).rating)
    }

    @Test
    fun `the listing links to the app's Play page`() {
        val listing = playListing(app)
        assertEquals("https://play.google.com/store/apps/details?id=com.example.app", listing.playUrl)
        assertEquals(listOf("Example", "Example Inc.", "1M+", "Nov 23, 2026", "Teen"),
            listOf(listing.name, listing.developer, listing.downloads, listing.updated, listing.contentRating))
    }

    @Test
    fun `a search on Play leaves out what is shown already and keeps the patches of what it adds`() {
        fun listing(packageName: String) = playListing(app.copy(packageName = packageName))
        fun discoverApp(packageName: String) = DiscoverApp(
            packageName = packageName, name = packageName, gradientColors = null, description = null,
            sources = listOf(DiscoverSource(uid = 1, name = "Source", patchCount = 3)), installedApp = null
        )
        val shown = listOf(discoverApp("com.shown"))
        val catalogue = shown + discoverApp("com.patched")

        val results = playResults(
            found = listOf(listing("com.unpatched"), listing("com.shown"), listing("com.patched")),
            shown = shown,
            catalogue = catalogue
        )

        assertEquals(listOf("com.unpatched", "com.patched"), results.map { it.listing.packageName })
        assertEquals(listOf(null, catalogue[1]), results.map { it.app })
    }
}
