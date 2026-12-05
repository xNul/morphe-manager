/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.repository

import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.domain.discover.playListing
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.util.FailedUrlCache
import app.morphe.manager.util.LOG_TAG
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.web.WebPlayClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Google Play listings of apps, which Discover shows beyond what the sources say. They come from
 * Play's website, through the same client Aurora Store uses, with no Google account and nothing
 * from Google installed on the device. The user can turn this off, and nothing is asked then.
 *
 * Listings are kept for the run, in the language they were asked in, and so are the last searches.
 * A listing that could not be fetched is not asked for again for a while, so a list scrolling back
 * does not ask on every pass.
 */
class PlayStoreRepository(okHttpClient: OkHttpClient, prefs: PreferencesManager) {
    /** Whether Discover asks Google Play about apps, which the user can turn off. */
    val enabled: Flow<Boolean> = prefs.discoverGooglePlay.flow

    // The device's language is read on each call, so a change of it in settings is followed
    private val web = WebPlayClient(OkHttpEngine(okHttpClient), locale = { Locale.getDefault() })

    // Outlives whoever asked, so a fetch a closed page started still fills the cache
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val listings = ConcurrentHashMap<String, PlayListing>()
    private val loads = ConcurrentHashMap<String, Deferred<PlayListing?>>()
    private val failed = FailedUrlCache(retryAfterMillis = 10 * 60_000L, clock = SystemClock::elapsedRealtime)
    private val searches = LruCache<String, List<PlayListing>>(SEARCHES_KEPT)

    /**
     * The listing of [packageName] in the device's language, null when Play has none, cannot be
     * reached, or the user turned Play off.
     */
    suspend fun listing(packageName: String): PlayListing? {
        if (!enabled.first()) return null
        val key = "${Locale.getDefault().toLanguageTag()}/$packageName"
        listings[key]?.let { return it }
        if (failed.isRecent(key)) return null

        val load = loads.computeIfAbsent(key) {
            scope.async(start = CoroutineStart.LAZY) { fetch(packageName, key) }
        }
        return try {
            load.await()
        } finally {
            loads.remove(key, load)
        }
    }

    /**
     * The apps Google Play finds for [query], in its order and the device's language, null when
     * Play cannot be reached or the user turned it off. Each one's listing is kept, so its page
     * opens with it.
     */
    suspend fun search(query: String): List<PlayListing>? {
        if (!enabled.first()) return null
        val language = Locale.getDefault().toLanguageTag()
        val key = "$language/${query.trim().lowercase()}"
        searches[key]?.let { return it }

        return try {
            withContext(Dispatchers.IO) {
                web.search.results(query.trim()).clusters.flatMap { it.apps }
                    .distinctBy { it.packageName }
                    .map(::playListing)
            }
                .onEach { listings["$language/${it.packageName}"] = it }
                .also { searches.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Couldn't search Google Play", e)
            null
        }
    }

    private suspend fun fetch(packageName: String, key: String): PlayListing? = try {
        web.apps.details(listOf(packageName)).firstOrNull()?.let(::playListing)
            ?.also { listings[key] = it }
            .also { if (it == null) failed.add(key) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(LOG_TAG, "Couldn't read the Google Play listing of $packageName", e)
        failed.add(key)
        null
    }
}

/** How many searches are kept, enough to go back and forth between a few. */
private const val SEARCHES_KEPT = 10
