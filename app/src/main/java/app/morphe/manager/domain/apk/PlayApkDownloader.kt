/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import android.app.Application
import android.util.Log
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.util.LOG_TAG
import com.aurora.gplayapi.PlayClient
import com.aurora.gplayapi.android.NativeDeviceProperties
import com.aurora.gplayapi.device.DeviceProfile
import com.aurora.gplayapi.device.DeviceRegistry
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.AppFile
import com.aurora.gplayapi.session.DefaultPlaySessions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Fetches the current version of an app from Google Play, the developer's own files, with no
 * Google account: Play's anonymous lane, through the client Aurora Store uses. Play serves the
 * build for this device, described to it as it is, so the splits match its processor and screen.
 * Only the version Play has now can be fetched. Nothing is asked while the user has Play off.
 */
class PlayApkDownloader(
    private val app: Application,
    private val http: OkHttpClient,
    private val prefs: PreferencesManager
) : ApkDownloader {
    override val store = ApkStore.GOOGLE_PLAY

    private val client by lazy {
        val engine = OkHttpEngine(http)
        PlayClient(engine, DefaultPlaySessions(engine, device(), Locale.getDefault()))
    }

    // Read once, as it is costly; a device that cannot be described as it is goes as a stock phone
    private fun device(): DeviceProfile = try {
        DeviceRegistry.parse(DEVICE_ID, NativeDeviceProperties.read(app))
    } catch (e: IllegalArgumentException) {
        Log.w(LOG_TAG, "Couldn't describe this device to Google Play", e)
        DeviceRegistry.default
    }

    override suspend fun find(packageName: String, version: String?): ApkOffer? {
        if (!prefs.discoverGooglePlay.flow.first()) return null
        return try {
            withContext(Dispatchers.IO) {
                val details = client.apps.details(packageName)
                // A paid app is not handed out without the account that bought it
                details.takeIf { it.isFree && it.versionCode > 0 && it.versionName.isNotBlank() }?.let {
                    ApkOffer(packageName, it.versionName, it.versionCode, it.size, store, it.offerType.toString())
                }.also { Log.d(LOG_TAG, "Google Play has $packageName at ${it?.version}") }
                    ?.takeIf { version == null || it.version == version }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Couldn't look $packageName up on Google Play", e)
            null
        }
    }

    override suspend fun download(offer: ApkOffer, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val files = client.delivery.resolve(offer.packageName, offer.versionCode, offer.reference.toInt())
            // Expansion files are the app's data, not its code, and patching needs none of them
            .filter { it.type == AppFile.Type.BASE || it.type == AppFile.Type.SPLIT }
        if (files.none { it.type == AppFile.Type.BASE }) throw IOException("Google Play sent no base APK")

        val dir = File(app.cacheDir, DOWNLOAD_DIR).apply { deleteRecursively(); mkdirs() }
        try {
            val total = files.sumOf { it.size }.coerceAtLeast(1)
            var done = 0L
            val downloaded = files.map { file ->
                File(dir, file.name).also { target ->
                    http.fetch(Request.Builder().url(file.url).build(), target, file.sha256) { read ->
                        done += read
                        onProgress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
            val apk = downloaded.singleOrNull()?.let { File(dir, "${offer.packageName}.apk").also(it::renameTo) }
                ?: File(dir, "${offer.packageName}.apks").also { archive -> pack(downloaded, archive) }
            apk
        } catch (e: Throwable) {
            dir.deleteRecursively()
            throw e
        }
    }

    /** Packs the base APK and its splits into one archive, which Morphe takes as it takes an .apks. */
    private fun pack(modules: List<File>, archive: File) {
        ZipOutputStream(archive.outputStream().buffered()).use { zip ->
            modules.forEach { module ->
                zip.putNextEntry(ZipEntry(module.name))
                module.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                module.delete()
            }
        }
    }

    private companion object {
        const val DEVICE_ID = "native"
        const val DOWNLOAD_DIR = "play_download"
    }
}
