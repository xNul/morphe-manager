/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

/**
 * Reads the APKMirror web pages a download walks through: a release lists its variants, a
 * variant's page leads to its download page, which links the file. They are read by pattern, as
 * the site has no API for them, so a change to the site needs a change here.
 */
internal object ApkMirrorPages {
    /**
     * One build of a release.
     *
     * @param path The variant's page, from the site's root.
     * @param bundle Whether it is a split archive (`.apkm`) rather than one APK.
     * @param arches The CPU types it runs on, `universal` or `noarch` for any.
     * @param minSdk The oldest Android it runs on, null when unknown.
     * @param dpi The screen densities it carries: `nodpi` for all, a range such as `120-480dpi`,
     *   or one value.
     */
    data class Variant(
        val path: String,
        val bundle: Boolean,
        val versionCode: Long,
        val arches: List<String>,
        val minSdk: Int?,
        val dpi: String
    )

    /** The release page of [version], next to the app's page at [appPath] (`/apk/<developer>/<app>/`). */
    fun releasePath(appPath: String, version: String): String {
        val app = appPath.trimEnd('/').substringAfterLast('/')
        val slug = version.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return "${appPath.trimEnd('/')}/$app-$slug-release/"
    }

    fun isReleasePath(path: String) = path.trimEnd('/').endsWith("-release")

    private val rowStart = "<div class=\"table-row headerFont\">"
    private val cell = Regex("""<div class="table-cell[^"]*">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL)
    private val variantLink = Regex("""<a class="accent_color" href="([^"]+)"""")
    private val versionCode = Regex("""<span class="colorLightBlack">(\d+)</span>""")
    private val minAndroid = Regex("""Android (\d+(?:\.\d+)?L?)""")

    /** The variants a release page lists. */
    fun variants(html: String): List<Variant> {
        val table = html.substringAfter("variants-table", "").substringBefore("listWidget")
        return table.split(rowStart).drop(1).mapNotNull { row ->
            val cells = cell.findAll(row).map { it.groupValues[1] }.toList()
            if (cells.size < 4) return@mapNotNull null
            val path = variantLink.find(cells[0])?.groupValues?.get(1) ?: return@mapNotNull null
            Variant(
                path = path,
                bundle = ">BUNDLE<" in cells[0],
                versionCode = versionCode.find(cells[0])?.groupValues?.get(1)?.toLongOrNull() ?: 0,
                arches = text(cells[1]).split(Regex("[^a-z0-9_-]+")).filter(String::isNotEmpty),
                minSdk = minAndroid.find(text(cells[2]))?.groupValues?.get(1)?.let(::sdkOf),
                dpi = text(cells[3])
            )
        }
    }

    /**
     * The variant that suits a device running [sdk] on [abis] at [density] dpi best: one that runs
     * on it, a single APK before a bundle, and one carrying its screen's resources first.
     */
    fun pick(variants: List<Variant>, abis: List<String>, sdk: Int, density: Int): Variant? = variants
        .filter { variant ->
            (variant.minSdk == null || variant.minSdk <= sdk) &&
                (variant.arches.isEmpty() || variant.arches.any { it == "universal" || it == "noarch" || it in abis })
        }
        .sortedWith(compareBy<Variant> { it.bundle }.thenBy { !carries(it.dpi, density) })
        .firstOrNull()

    private fun carries(dpi: String, density: Int): Boolean {
        if (dpi == "nodpi") return true
        val bounds = Regex("""\d+""").findAll(dpi).map { it.value.toInt() }.toList()
        return bounds.isNotEmpty() && density in bounds.first()..bounds.last()
    }

    /** The link on a variant's page to its download page. */
    fun downloadPage(html: String): String? =
        Regex("""<a[^>]*class="[^"]*downloadButton[^"]*"[^>]*href="([^"]+)"""").find(html)?.groupValues?.get(1)?.unescape()

    /** The SHA-256 of a variant's file, which its page lists apart from the signing certificate's. */
    fun fileSha256(html: String): String? =
        Regex("""SHA-256:\s*<span[^>]*>([0-9a-f]{64})</span>""").find(html)?.groupValues?.get(1)

    /** The file's size in bytes, as a variant's page states it. */
    fun fileSize(html: String): Long =
        Regex("""\(([\d,]+) bytes\)""").find(html)?.groupValues?.get(1)?.replace(",", "")?.toLongOrNull() ?: 0

    /** The link on the download page to the file itself. */
    fun fileLink(html: String): String? =
        Regex("""id="download-link"[^>]*href="([^"]+)"""").find(html)?.groupValues?.get(1)?.unescape()

    private fun text(html: String) = html.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s+"), " ").trim()

    private fun String.unescape() = replace("&amp;", "&").replace("&#038;", "&")

    // APKMirror names the oldest Android by its version; a version before 5.0 is older than any
    // phone Morphe runs on
    private fun sdkOf(android: String): Int? = when (android.removeSuffix(".0")) {
        "5" -> 21
        "5.1" -> 22
        "6" -> 23
        "7" -> 24
        "7.1" -> 25
        "8" -> 26
        "8.1" -> 27
        "9" -> 28
        "10" -> 29
        "11" -> 30
        "12" -> 31
        "12L" -> 32
        "13" -> 33
        "14" -> 34
        "15" -> 35
        "16" -> 36
        "17" -> 37
        else -> android.substringBefore('.').toIntOrNull()?.takeIf { it < 5 }?.let { 1 }
    }
}
