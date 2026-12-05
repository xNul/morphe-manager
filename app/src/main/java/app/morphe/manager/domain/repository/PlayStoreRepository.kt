/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.repository

import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import app.morphe.manager.domain.discover.PlayHome
import app.morphe.manager.domain.discover.PlayListing
import app.morphe.manager.domain.discover.PlayRow
import app.morphe.manager.domain.discover.playListing
import app.morphe.manager.domain.manager.PreferencesManager
import app.morphe.manager.util.FailedUrlCache
import app.morphe.manager.util.LOG_TAG
import com.aurora.gplayapi.api.TopChartType
import com.aurora.gplayapi.engine.OkHttpEngine
import com.aurora.gplayapi.model.App
import com.aurora.gplayapi.model.ContentType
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Google Play listings of apps, which Discover shows beyond what the sources say. They come from
 * Play's website, through the same client Aurora Store uses, with no Google account and nothing
 * from Google installed on the device. The user can turn this off, and nothing is asked then.
 *
 * Listings are kept for the run, in the language they were asked in, and so are Play's home and
 * the last searches and categories.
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
    private val categories = LruCache<String, List<PlayListing>>(SEARCHES_KEPT)
    private val homes = ConcurrentHashMap<String, PlayHome>()
    private val homeLock = Mutex()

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
        val key = "${language()}/${query.trim().lowercase()}"
        searches[key]?.let { return it }
        return ask("search Google Play") {
            web.search.results(query.trim()).clusters.flatMap { it.apps }.toListings()
        }?.also { searches.put(key, it) }
    }

    /**
     * What Google Play's apps home shows: its top free chart, then its own rows, with the names of
     * its categories. Read once a run in each language; null when Play cannot be reached or the
     * user turned it off.
     */
    suspend fun home(): PlayHome? = homeLock.withLock {
        val key = language()
        homes[key]?.let { return it }
        ask("read Google Play's home") {
            val chart = web.charts.cluster(CHART_TYPE, TopChartType.TOP_SELLING_FREE)
            val stream = web.streams.categoryStream(ContentType.APPLICATION)
            PlayHome(
                rows = listOf(PlayRow(id = TOP_FREE_ROW, title = null, apps = chart.apps.toListings())) +
                    stream.clusters.mapIndexed { index, cluster ->
                        PlayRow(id = "home_$index", title = cluster.title, apps = cluster.apps.toListings())
                    },
                categories = web.categories.all(ContentType.APPLICATION)
                    .filter { CATEGORY_PATH in it.browseUrl }
                    .associate { it.browseUrl.substringAfter(CATEGORY_PATH) to it.title }
            )
        }?.also { homes[key] = it }
    }

    /**
     * The apps in Google Play's [category], such as "SOCIAL", as its page lists them across its
     * rows, null when Play cannot be reached or the user turned it off.
     */
    suspend fun category(category: String): List<PlayListing>? {
        val key = "${language()}/$category"
        categories[key]?.let { return it }
        return ask("read the Google Play category $category") {
            web.streams.categoryStream(category).clusters.flatMap { it.apps }.toListings()
        }?.also { categories.put(key, it) }
    }

    /**
     * The listings of those of [packageNames] Google Play has, asked for together, empty when Play
     * cannot be reached or the user turned it off. One Play has none of is not asked for again
     * for a while.
     */
    suspend fun listings(packageNames: Collection<String>): Map<String, PlayListing> {
        val language = language()
        packageNames
            .filter { !listings.containsKey("$language/$it") && !failed.isRecent("$language/$it") }
            .chunked(DETAILS_PER_REQUEST)
            .forEach { chunk ->
                val found = ask("read Google Play listings") { web.apps.details(chunk).toListings() }
                    ?: return@forEach
                val foundPackages = found.mapTo(HashSet()) { it.packageName }
                chunk.filterNot { it in foundPackages }.forEach { failed.add("$language/$it") }
            }
        return packageNames.mapNotNull { packageName ->
            listings["$language/$packageName"]?.let { packageName to it }
        }.toMap()
    }

    /** The device's language, which listings are kept in. */
    private fun language() = Locale.getDefault().toLanguageTag()

    /** [this] once each, as Discover shows them, each kept for its page. */
    private fun List<App>.toListings(): List<PlayListing> {
        val language = language()
        return distinctBy { it.packageName }
            .map(::playListing)
            .onEach { listings["$language/${it.packageName}"] = it }
    }

    /** What [block] reads from Play, off the main thread, null when Play is off or [block] fails. */
    private suspend fun <T> ask(what: String, block: suspend () -> T): T? {
        if (!enabled.first()) return null
        return try {
            withContext(Dispatchers.IO) { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(LOG_TAG, "Couldn't $what", e)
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

/** How many searches, and categories, are kept, enough to go back and forth between a few. */
private const val SEARCHES_KEPT = 10

/** How many apps one request for listings asks about. */
private const val DETAILS_PER_REQUEST = 50

/** The kind of chart read, as gplayapi names it. */
private const val CHART_TYPE = "APPLICATION"

/** What a category's link on Play's website starts with, before the category itself. */
private const val CATEGORY_PATH = "/store/apps/category/"

/** The id of the top free chart's row, which Play gives no title. */
const val TOP_FREE_ROW = "top_free"
