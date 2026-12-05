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
 * @param screenshots Links to the screenshots, in Play's order.
 * @param rating The average rating as Play rounds it, such as "4.0", empty when unrated.
 * @param downloads The download count as Play words it, such as "5B+".
 * @param updated When the listing was last updated, as Play dates it.
 * @param contentRating The age rating, such as "Teen".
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
    val contentRating: String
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
    screenshots = app.screenshots.map { it.url }.filter { it.isNotBlank() }.map { "$it=h$SCREENSHOT_HEIGHT_PX" },
    rating = app.labeledRating.takeIf { app.rating.average > 0f }.orEmpty(),
    downloads = app.downloadString,
    updated = app.updatedOn,
    contentRating = app.contentRating.title
)
