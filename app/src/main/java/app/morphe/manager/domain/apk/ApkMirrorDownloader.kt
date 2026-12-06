/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import android.app.Application
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import app.morphe.manager.BuildConfig
import app.morphe.manager.util.LOG_TAG
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Fetches any version of an app APKMirror hosts, as its developer signed it. Its API, which
 * APKMirror offers apps like this one, says where the app's pages are; the version's own release
 * page lists its builds, and the one that suits this device is downloaded through the site's
 * pages, as a person would. Requests are spaced so the site isn't hurried. When the site wants to
 * check a person is there, a download asks the user to pass the check in an in-app browser, see
 * [BrowserChecks]; a lookup never interrupts the user.
 */
class ApkMirrorDownloader(
    private val app: Application,
    http: OkHttpClient,
    private val json: Json,
    private val checks: BrowserChecks
) : ApkDownloader {
    override val store = ApkStore.APKMIRROR

    // The in-app browser's own, so a check passed there holds for these requests
    private val userAgent by lazy {
        try {
            WebSettings.getDefaultUserAgent(app)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "No WebView to take a user agent from", e)
            "Mozilla/5.0 (Linux; Android ${Build.VERSION.RELEASE}) AppleWebKit/537.36 (KHTML, like Gecko) Mobile Safari/537.36"
        }
    }

    private var lastRequestAt = 0L

    private val client = http.newBuilder()
        .cookieJar(WebViewCookies)
        .addInterceptor { chain ->
            val request = chain.request()
            if (request.url.host == HOST) {
                synchronized(this) {
                    val wait = lastRequestAt + REQUEST_SPACING_MS - SystemClock.elapsedRealtime()
                    if (wait > 0) Thread.sleep(wait)
                    lastRequestAt = SystemClock.elapsedRealtime()
                }
            }
            chain.proceed(request.newBuilder().header("User-Agent", userAgent).build())
        }
        .build()

    /** Answers already had, so the run after Ready to patch asks nothing twice. */
    private val found = ConcurrentHashMap<String, Pair<Long, ApkOffer?>>()

    override suspend fun find(packageName: String, version: String?): ApkOffer? {
        if (BuildConfig.APKMIRROR_AUTH.isEmpty()) return null
        val key = "$packageName@$version"
        found[key]?.takeIf { (at, _) -> SystemClock.elapsedRealtime() - at < FOUND_FOR_MS }?.let { return it.second }
        return try {
            withContext(Dispatchers.IO) { lookUp(packageName, version) }
                .also { found[key] = SystemClock.elapsedRealtime() to it }
                .also { Log.d(LOG_TAG, "APKMirror has $packageName ${version ?: ""} as ${it?.reference}") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CheckNeeded) {
            // The app is there, and a download can pass the check to see which build suits
            Log.d(LOG_TAG, "APKMirror wants a check before showing $packageName", e)
            e.offer
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Couldn't look $packageName up on APKMirror", e)
            null
        }
    }

    private suspend fun lookUp(packageName: String, version: String?): ApkOffer? {
        val body = json.encodeToString(mapOf("pnames" to listOf(packageName), "exclude" to listOf("alpha", "beta")))
        val request = Request.Builder()
            .url("https://$HOST/wp-json/apkm/v1/app_exists/")
            .header("Authorization", "Basic ${BuildConfig.APKMIRROR_AUTH}")
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        val entry = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("APKMirror's API answered ${response.code}")
            json.decodeFromString<AppExists>(response.body.string()).data.firstOrNull()
        }
        val appPath = entry?.app?.link?.takeIf { entry.exists } ?: return null
        val wanted = version ?: entry.release?.version ?: return null
        val releasePath = entry.release?.link?.takeIf { wanted == entry.release.version }
            ?: ApkMirrorPages.releasePath(appPath, wanted)

        val release = try {
            page(releasePath, ask = false)
        } catch (e: CheckNeeded) {
            throw CheckNeeded(e.url, ApkOffer(packageName, wanted, 0, 0, store, releasePath))
        } ?: return null
        val variant = pickVariant(release) ?: return null
        return ApkOffer(packageName, wanted, variant.versionCode, 0, store, variant.path)
    }

    override suspend fun download(offer: ApkOffer, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val variantPath = if (ApkMirrorPages.isReleasePath(offer.reference)) {
            page(offer.reference)?.let(::pickVariant)?.path ?: throw IOException("APKMirror has no build for this device")
        } else offer.reference
        val variant = page(variantPath) ?: throw IOException("APKMirror has no page at $variantPath")
        val downloadPath = ApkMirrorPages.downloadPage(variant) ?: throw IOException("No download on $variantPath")
        val fileLink = page(downloadPath)?.let(ApkMirrorPages::fileLink) ?: throw IOException("No file on $downloadPath")

        val dir = File(app.cacheDir, DOWNLOAD_DIR).apply { deleteRecursively(); mkdirs() }
        try {
            val total = ApkMirrorPages.fileSize(variant).coerceAtLeast(1)
            var done = 0L
            val target = File(dir, "download")
            val url = client.fetch(request("https://$HOST$fileLink"), target, ApkMirrorPages.fileSha256(variant)) { read ->
                done += read
                onProgress((done.toFloat() / total).coerceAtMost(1f))
            }
            // A bundle comes as an .apkm, which Morphe reads as a split archive
            val extension = if (url.encodedPath.endsWith(".apkm")) "apkm" else "apk"
            File(dir, "${offer.packageName}.$extension").also(target::renameTo)
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    private fun pickVariant(releaseHtml: String) = ApkMirrorPages.pick(
        ApkMirrorPages.variants(releaseHtml),
        abis = Build.SUPPORTED_ABIS.toList(),
        sdk = Build.VERSION.SDK_INT,
        density = app.resources.displayMetrics.densityDpi
    )

    /**
     * The page at [path], or null when there is none. A check in the way is put to the user when
     * [ask] allows, and the page asked again once they pass it.
     */
    private suspend fun page(path: String, ask: Boolean = true): String? {
        val url = "https://$HOST$path"
        repeat(2) {
            client.newCall(request(url)).execute().use { response ->
                when {
                    response.code == 404 -> return null
                    response.header("cf-mitigated") == "challenge" -> {
                        if (!ask || !checks.ask(url)) throw CheckNeeded(url)
                    }
                    !response.isSuccessful -> throw IOException("APKMirror answered ${response.code} for $path")
                    else -> return response.body.string()
                }
            }
        }
        throw CheckNeeded(url)
    }

    private fun request(url: String) = Request.Builder().url(url).build()

    /** APKMirror wants a person to pass a check at [url] first. */
    private class CheckNeeded(val url: String, val offer: ApkOffer? = null) : IOException("APKMirror wants a check at $url")

    @Serializable
    private data class AppExists(val data: List<Entry> = emptyList()) {
        @Serializable
        data class Entry(val exists: Boolean = false, val app: App? = null, val release: Release? = null)

        @Serializable
        data class App(val link: String? = null)

        @Serializable
        data class Release(val version: String? = null, val link: String? = null)
    }

    /** The in-app browser's cookies, so what it is given, such as a passed check, goes with each request. */
    private object WebViewCookies : CookieJar {
        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val manager = CookieManager.getInstance()
            cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> =
            CookieManager.getInstance().getCookie(url.toString())
                ?.split("; ")
                ?.mapNotNull { Cookie.parse(url, it) }
                .orEmpty()
    }

    private companion object {
        const val HOST = "www.apkmirror.com"
        const val DOWNLOAD_DIR = "apkmirror_download"
        const val REQUEST_SPACING_MS = 800L
        const val FOUND_FOR_MS = 30 * 60_000L
    }
}
