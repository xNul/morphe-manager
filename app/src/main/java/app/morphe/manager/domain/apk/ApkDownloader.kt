/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.apk

import androidx.compose.runtime.Immutable

/**
 * Fetches original APKs from a store, for the patch flow to take as it takes a file the user
 * picked. It stands beside the other ways Morphe finds an APK, the download helpers and the
 * browser search, which stay for whoever prefers them.
 */
interface ApkDownloader {
    /** The version of [packageName] it can fetch for this device, null when it has none to offer. */
    suspend fun find(packageName: String): ApkOffer?

    /**
     * Downloads [offer], reporting the share done from 0 to 1 to [onProgress].
     *
     * @return The APK, or a split archive (`.apks`) of the app's modules, which the caller deletes.
     * @throws Exception when the download fails.
     */
    suspend fun download(offer: ApkOffer, onProgress: (Float) -> Unit): java.io.File
}

/**
 * A version of an app an [ApkDownloader] can fetch.
 *
 * @param size The download's size in bytes, 0 when unknown.
 */
@Immutable
data class ApkOffer(
    val packageName: String,
    val version: String,
    val versionCode: Long,
    val size: Long,
    internal val offerType: Int
)
