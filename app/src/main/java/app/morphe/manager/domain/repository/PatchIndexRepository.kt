/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.repository

import android.app.Application
import android.os.SystemClock
import android.util.Log
import app.morphe.manager.domain.discover.PatchIndex
import app.morphe.manager.domain.discover.parsePatchIndex
import app.morphe.manager.util.COMMUNITY_PATCHES_URL
import app.morphe.manager.util.LOG_TAG
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/**
 * The community patches website's index of patch sources and the apps they patch, which Discover
 * lists beyond the sources the user added. The last copy read is kept on the device, so Discover
 * has it at once and offline; it is checked for a newer one, by its ETag, when Discover is shown
 * and the last check is [CHECK_INTERVAL_MS] old.
 */
class PatchIndexRepository(
    app: Application,
    private val http: HttpClient,
    private val json: Json
) {
    private val dir = File(app.filesDir, "discover")
    private val copy = File(dir, "catalog.json")
    private val etag = File(dir, "catalog.etag")

    private val _index = MutableStateFlow<PatchIndex?>(null)
    private val lock = Mutex()
    private var lastCheck: Long? = null

    // Outlives whoever asked, so a check a closed page started still keeps what it found
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * The index, null until it is read; it follows each newer copy found. Asking for it starts the
     * reading, which it does not wait for.
     */
    val index: Flow<PatchIndex?> = _index.onStart { scope.launch { load() } }

    private suspend fun load() = lock.withLock {
        if (_index.value == null) _index.value = read()
        val now = SystemClock.elapsedRealtime()
        if (lastCheck?.let { now - it < CHECK_INTERVAL_MS } == true) return@withLock
        lastCheck = now
        fetch()?.let { _index.value = it }
    }

    /** The copy kept on the device, null when there is none or it does not read. */
    private suspend fun read(): PatchIndex? = withContext(Dispatchers.IO) {
        copy.takeIf { it.isFile }?.readText()?.let { parsePatchIndex(json, it) }
    }

    /** A newer index from the website, kept on the device, null when there is none or it fails. */
    private suspend fun fetch(): PatchIndex? = try {
        withContext(Dispatchers.IO) {
            val known = etag.takeIf { copy.isFile && it.isFile }?.readText()
            val response = http.get(INDEX_URL) { known?.let { header(HttpHeaders.IfNoneMatch, it) } }
            if (response.status != HttpStatusCode.OK) return@withContext null
            val text = response.bodyAsText()
            // Kept only once it reads, so a broken copy never replaces the last good one
            parsePatchIndex(json, text)?.also {
                dir.mkdirs()
                File(dir, "catalog.json.tmp").apply { writeText(text) }.renameTo(copy)
                response.headers[HttpHeaders.ETag]?.let(etag::writeText) ?: etag.delete()
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(LOG_TAG, "Couldn't check the community patches index", e)
        null
    }

    private companion object {
        const val INDEX_URL = "$COMMUNITY_PATCHES_URL/data/catalog.json"

        /** How long a check holds before Discover checks again, the site changing a few times a day. */
        const val CHECK_INTERVAL_MS = 6 * 60 * 60_000L
    }
}
