/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable
import androidx.core.text.HtmlCompat
import com.aurora.gplayapi.model.App

/**
 * An app as its Google Play listing shows it, in the device's language. Fields Play leaves out
 * are empty.
 *
 * @param description The listing's full description, as plain text.
 * @param screenshots Links to the screenshots, in Play's order, each once.
 * @param rating The average rating as Play rounds it, such as "4.0", empty when unrated.
 * @param downloads The download count as Play words it, such as "5B+".
 * @param updated When the listing was last updated, as Play dates it.
 * @param contentRating The age rating, such as "Teen".
 * @param category Play's category of the app, such as "SOCIAL", empty when it gives none.
 */
@Immutable
data class PlayListing(
    val packageName: String,
    val name: String,
    val developer: String,
    val description: String,
    val screenshots: List<String>,
    val rating: String,
    val downloads: String,
    val updated: String,
    val contentRating: String,
    val category: String = ""
) {
    val playUrl: String get() = "https://play.google.com/store/apps/details?id=$packageName"
}

/** How tall a screenshot is asked for, which Play's image server scales to. */
private const val SCREENSHOT_HEIGHT_PX = 720

/** [app] as Discover shows it, from the details Play's website gives. */
fun playListing(app: App): PlayListing = PlayListing(
    packageName = app.packageName,
    name = app.displayName,
    developer = app.developerName,
    description = HtmlCompat.fromHtml(app.description, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().trim(),
    // Some listings repeat a screenshot, which is shown once
    screenshots = app.screenshots.map { it.url }.filter { it.isNotBlank() }.distinct().map { "$it=h$SCREENSHOT_HEIGHT_PX" },
    rating = app.labeledRating.takeIf { app.rating.average > 0f }.orEmpty(),
    downloads = app.downloadString,
    updated = app.updatedOn,
    contentRating = app.contentRating.title,
    category = app.categoryName
)

/**
 * An app a Google Play search found, with [app], the app as Discover lists it, when the sources
 * patch it.
 */
@Immutable
data class PlayResult(val listing: PlayListing, val app: DiscoverApp?)

/**
 * What Google Play [found] for a search beyond the apps it [shown] already, in Play's order. An
 * app in [catalogue] the search by name missed, such as one found by what it does, keeps its
 * patches.
 */
fun playResults(found: List<PlayListing>, shown: List<DiscoverApp>, catalogue: List<DiscoverApp>): List<PlayResult> {
    val shownPackages = shown.mapTo(HashSet()) { it.packageName }
    val byPackage = catalogue.associateBy { it.packageName }
    return found
        .filter { it.packageName !in shownPackages }
        .map { PlayResult(listing = it, app = byPackage[it.packageName]) }
}
