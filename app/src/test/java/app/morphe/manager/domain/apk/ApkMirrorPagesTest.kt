/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import app.morphe.manager.domain.apk.ApkMirrorPages.Variant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Read against excerpts of APKMirror's pages as they were in December 2026. */
class ApkMirrorPagesTest {
    private val release = """
        <div class="table topmargin variants-table"> <div class="table-row headerFont"> <div class="table-cell rowheight addseparator expand variant-min-width pad">Variant</div> <div class="table-cell rowheight addseparator expand pad"><span class="visible-xs-inline">Arch</span><span class="hidden-xs">Architecture</span></div> <div class="table-cell rowheight addseparator expand pad"><span class="visible-xs-inline">Version</span><span class="hidden-xs">Minimum Version</span></div> <div class="table-cell rowheight addseparator expand pad"><span class="visible-xs-inline">DPI</span><span class="hidden-xs">Screen DPI</span></div> </div>
        <div class="table-row headerFont"> <div class="table-cell rowheight addseparator expand pad dowrap-break-all"> <a class="accent_color" href="/apk/google-inc/youtube/youtube-21-45-90-release/youtube-21-45-90-3-android-apk-download/"> <svg class="icon tag-icon"> <use xlink:href="#apkm-icon-tag"></use> </svg> 21.45.90 </a> <span class="apkm-badge success" data-apkm-tooltip="APK bundle with base APK and 27 splits">BUNDLE</span> <span class="apkm-badge success" data-apkm-tooltip="27 splits">27 S</span> <br><span class="colorLightBlack">1561311076</span> <br><span class="colorLightBlack wrapText"><span style="" class="dateyear_utc" data-utcdate="11/14/2026 02:51 UTC">November 14, 2026</span></span> </div> <div class="table-cell rowheight addseparator expand pad dowrap">arm64-v8a</div> <div class="table-cell rowheight addseparator expand pad dowrap">Android 10+</div> <div class="table-cell rowheight addseparator expand pad dowrap">480-640dpi</div> </div>
        <div class="table-row headerFont"> <div class="table-cell rowheight addseparator expand pad dowrap-break-all"> <a class="accent_color" href="/apk/google-inc/youtube/youtube-21-45-90-release/youtube-21-45-90-android-apk-download/"> 21.45.90 </a> <span class="apkm-badge success" data-apkm-tooltip="APK bundle with base APK and 32 splits">BUNDLE</span> <br><span class="colorLightBlack">1561311076</span> </div> <div class="table-cell rowheight addseparator expand pad dowrap">universal</div> <div class="table-cell rowheight addseparator expand pad dowrap">Android 12L+</div> <div class="table-cell rowheight addseparator expand pad dowrap">120-480dpi</div> </div>
        <div class="table-row headerFont"> <div class="table-cell rowheight addseparator expand pad dowrap-break-all"> <a class="accent_color" href="/apk/google-inc/youtube/youtube-21-45-90-release/youtube-21-45-90-2-android-apk-download/"> 21.45.90 </a> <span class="apkm-badge">APK</span> <br><span class="colorLightBlack">1561311076</span> </div> <div class="table-cell rowheight addseparator expand pad dowrap">universal</div> <div class="table-cell rowheight addseparator expand pad dowrap">Android 10+</div> <div class="table-cell rowheight addseparator expand pad dowrap">nodpi</div> </div>
        </div> </div> <div class="listWidget"> <div class="table-row headerFont"> <div class="table-cell x"><a class="accent_color" href="/apk/other/">x</a></div><div class="table-cell x">x</div><div class="table-cell x">x</div><div class="table-cell x">x</div> </div>
    """.trimIndent()

    private val variants = ApkMirrorPages.variants(release)
    private val base = "/apk/google-inc/youtube/youtube-21-45-90-release/"

    @Test
    fun `a release page lists its variants and nothing after them`() {
        assertEquals(
            listOf(
                Variant("${base}youtube-21-45-90-3-android-apk-download/", true, 1561311076, listOf("arm64-v8a"), 29, "480-640dpi"),
                Variant("${base}youtube-21-45-90-android-apk-download/", true, 1561311076, listOf("universal"), 32, "120-480dpi"),
                Variant("${base}youtube-21-45-90-2-android-apk-download/", false, 1561311076, listOf("universal"), 29, "nodpi")
            ),
            variants
        )
    }

    @Test
    fun `a single APK is picked before a bundle, and only what runs on the device`() {
        val phone = listOf("arm64-v8a", "armeabi-v7a")
        assertEquals("${base}youtube-21-45-90-2-android-apk-download/", ApkMirrorPages.pick(variants, phone, 36, 420)?.path)
        // Without the APK, the bundle with the screen's own density wins
        val bundles = variants.filter { it.bundle }
        assertEquals("${base}youtube-21-45-90-3-android-apk-download/", ApkMirrorPages.pick(bundles, phone, 36, 560)?.path)
        assertEquals("${base}youtube-21-45-90-android-apk-download/", ApkMirrorPages.pick(bundles, phone, 36, 320)?.path)
        // Android 11 can't run the universal bundle, and x86 not the arm64 one
        assertNull(ApkMirrorPages.pick(bundles, listOf("x86_64"), 30, 320))
    }

    @Test
    fun `a version's release page sits beside the app's`() {
        assertEquals(base, ApkMirrorPages.releasePath("/apk/google-inc/youtube/", "21.45.90"))
        assertEquals(
            "/apk/redditinc/reddit/reddit-2026-48-1-release/",
            ApkMirrorPages.releasePath("/apk/redditinc/reddit/", "2026.48.1")
        )
    }

    @Test
    fun `the pages after it lead to the file, with its hash and size`() {
        val variantPage = """
            SHA-1: <span class="wordbreak-all" style="x"><a style="color: #000" href="/?s=24bb">24bb24c05e47e0aefa68a58a766179d9b613a600</a></span>
            SHA-256: <span class="wordbreak-all" style="x"><a style="color: #000" href="/?s=3d7a">3d7a1223019aa39d9ea0e3436ab7c0896bfb4fb679f4de5fe7c23f326c8f994a</a></span>
            <span class="infoSlide-value">211.85 MB (222,137,686 bytes)</span>
            SHA-256: <span class="wordbreak-all" style="background-color: rgb(220, 255, 166); color: #000">5930ab965ece4a6c6b0a544834da83c2621ed5c3201314c4d6486d1f5a3ad7c4</span>
            <a rel="nofollow" class="accent_bg btn btn-flat downloadButton Fnp" href="${base}youtube-21-45-90-2-android-apk-download/download/?key=5d70&amp;forcebaseapk=true">
        """.trimIndent()
        assertEquals("5930ab965ece4a6c6b0a544834da83c2621ed5c3201314c4d6486d1f5a3ad7c4", ApkMirrorPages.fileSha256(variantPage))
        assertEquals(222_137_686, ApkMirrorPages.fileSize(variantPage))
        assertEquals("${base}youtube-21-45-90-2-android-apk-download/download/?key=5d70&forcebaseapk=true", ApkMirrorPages.downloadPage(variantPage))
        assertEquals(
            "/wp-content/themes/APKMirror/download.php?id=17264713&key=8e0a",
            ApkMirrorPages.fileLink("""<a id="download-link" rel="nofollow" data-google-interstitial="false" href="/wp-content/themes/APKMirror/download.php?id=17264713&key=8e0a">""")
        )
    }
}
