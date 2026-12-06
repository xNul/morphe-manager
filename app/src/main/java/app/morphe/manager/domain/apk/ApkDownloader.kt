/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/**
 * Fetches original APKs from one store, for the patch flow to take as it takes a file the user
 * picked. The stores stand beside the other ways Morphe finds an APK, the download helpers and
 * the browser search, which stay for whoever prefers them.
 */
interface ApkDownloader {
    val store: ApkStore

    /**
     * The APK of [packageName] at [version] it can fetch for this device, or of the version it has
     * when [version] is null; null when it has none to offer.
     */
    suspend fun find(packageName: String, version: String?): ApkOffer?

    /**
     * Downloads [offer], reporting the share done from 0 to 1 to [onProgress].
     *
     * @return The APK, or a split archive (`.apks`, `.apkm`) of the app's modules, which the
     *   caller deletes along with its folder.
     * @throws Exception when the download fails.
     */
    suspend fun download(offer: ApkOffer, onProgress: (Float) -> Unit): File
}

/** Where an [ApkOffer] comes from. Store names, which are not translated. */
enum class ApkStore(val displayName: String) {
    GOOGLE_PLAY("Google Play"),
    APKMIRROR("APKMirror")
}

/**
 * A version of an app an [ApkDownloader] can fetch.
 *
 * @param versionCode The version code, 0 when the store has not said.
 * @param size The download's size in bytes, 0 when unknown.
 * @param reference What the store needs to fetch it again.
 */
@Immutable
data class ApkOffer(
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val size: Long,
    val store: ApkStore,
    internal val reference: String
)

/**
 * Every store, asked in turn: Google Play first, which has the developer's own files but only its
 * current version, then APKMirror for the rest.
 */
class ApkDownloads(play: PlayApkDownloader, apkMirror: ApkMirrorDownloader) {
    private val downloaders = listOf(play, apkMirror)

    suspend fun find(packageName: String, version: String?): ApkOffer? =
        downloaders.firstNotNullOfOrNull { it.find(packageName, version) }

    suspend fun download(offer: ApkOffer, onProgress: (Float) -> Unit): File =
        downloaders.first { it.store == offer.store }.download(offer, onProgress)
}

/**
 * Downloads what [request] answers to [target], checking it against [sha256] (hex) when there is
 * one, and reporting each block read to [onRead]. Never written to the HTTP cache, as APKs are
 * read once and far larger than it.
 *
 * @return The response's final URL, after redirects.
 */
internal suspend fun OkHttpClient.fetch(
    request: Request,
    target: File,
    sha256: String?,
    onRead: (Long) -> Unit
): HttpUrl {
    val digest = MessageDigest.getInstance("SHA-256")
    val call = newCall(request.newBuilder().cacheControl(CacheControl.Builder().noStore().build()).build())
    val url = call.execute().use { response ->
        if (!response.isSuccessful) throw IOException("${request.url.host} answered ${response.code}")
        response.body.byteStream().use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer)
                    if (read < 0) break
                    output.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    onRead(read.toLong())
                }
            }
        }
        response.request.url
    }
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    if (!sha256.isNullOrEmpty() && !sha256.equals(hash, ignoreCase = true)) {
        throw IOException("${target.name} does not match the hash the store gave")
    }
    return url
}
