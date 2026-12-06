/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import kotlinx.serialization.json.Json
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PatchIndexTest {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    // The shapes the community patches website's catalog.json has, trimmed to a few entries
    private val catalog = """
        {
          "bundles": [
            {"source": "github", "repo": "owner/mal-patches", "name": "MAL Patches", "stars": 2,
             "updatedAt": 1792433996000, "hotRank": 612, "targetApps": ["net.myanimelist.app"],
             "patches": [
               {"name": "AMOLED black theme", "default": true, "compatiblePackagesKey": 0},
               {"name": "Open links in app", "compatiblePackagesKey": 0},
               {"name": "Spoof signature"}
             ]},
            {"source": "gitlab", "repo": "someone/insta", "name": "Insta", "stars": 9,
             "patches": [{"name": "Hide reels", "default": true, "compatibilityKey": 1}]},
            {"source": "github", "name": "No repository", "patches": []},
            {"source": "github", "repo": "broken/patches", "patches": "not a list"}
          ],
          "store": {
            "net.myanimelist.app": {"name": "MyAnimeList", "category": "Entertainment",
              "description": "Track anime", "installs": 10000000, "iconUrl": "https://example/icon"},
            "com.instagram.android": {"name": "Instagram", "category": "Social & Communication"},
            "no.name": {"category": "Tools"},
            "broken.entry": "not an object"
          },
          "compatibilities": [
            [{"packageName": "net.myanimelist.app", "name": "MyAnimeList", "targets": [{"version": "2.3.15"}]}],
            [{"com.instagram.android": ["457.0.0.55.73"]}]
          ],
          "featured": ["com.instagram.android", "not.in.store"],
          "downloadsIgnored": []
        }
    """.trimIndent()

    @Test
    fun `the index reads both ways of naming a patch's apps and leaves out what does not read`() {
        val index = parsePatchIndex(json, catalog)!!

        assertEquals(setOf("net.myanimelist.app", "com.instagram.android"), index.apps.keys)
        assertEquals(IndexApp("net.myanimelist.app", "MyAnimeList", "Entertainment", "Track anime", 10_000_000), index.apps["net.myanimelist.app"])
        assertEquals(listOf("owner/mal-patches", "someone/insta"), index.sources.map { it.repo })

        val mal = index.sources[0]
        assertEquals("https://github.com/owner/mal-patches", mal.repositoryUrl)
        assertEquals("github=owner/mal-patches", mal.repositoryKey)
        // The universal patch names no app
        assertEquals(
            mapOf("net.myanimelist.app" to listOf(IndexPatch("AMOLED black theme", true), IndexPatch("Open links in app", false))),
            mal.patchesByApp
        )
        assertEquals(mapOf("com.instagram.android" to listOf(IndexPatch("Hide reels", true))), index.sources[1].patchesByApp)
        assertEquals("https://gitlab.com/someone/insta", index.sources[1].repositoryUrl)
        assertEquals(listOf("com.instagram.android"), index.featured)
    }

    @Test
    fun `text that is no index reads as none`() {
        assertNull(parsePatchIndex(json, "<html>Not found</html>"))
    }

    @Test
    fun `community sources join the apps, apart from those added or blocked, and bring the apps only they patch`() {
        val index = parsePatchIndex(json, catalog)!!
        val added = DiscoverApp(
            packageName = "net.myanimelist.app", name = "MyAnimeList", gradientColors = null, description = null,
            sources = listOf(DiscoverSource(uid = 1, name = "Mine", patchCount = 1)), installedApp = null
        )

        val apps = withIndex(listOf(added), index, addedRepositories = emptySet(), blocked = { false }, installedApps = emptyList())
        assertEquals(listOf("net.myanimelist.app", "com.instagram.android"), apps.map { it.packageName })
        assertEquals(listOf("MAL Patches"), apps[0].communitySources.map { it.name })
        assertEquals("Track anime", apps[0].description)
        assertEquals(10_000_000, apps[0].installs)
        assertEquals(2, apps[0].maxPatchCount)
        assertEquals(emptyList(), apps[1].sources)
        assertEquals("Social & Communication", apps[1].category)

        val withAdded = withIndex(
            listOf(added), index,
            addedRepositories = setOf("https://github.com/owner/mal-patches"),
            blocked = { it == "gitlab=someone/insta" },
            installedApps = emptyList()
        )
        assertEquals(listOf("net.myanimelist.app"), withAdded.map { it.packageName })
        assertEquals(emptyList(), withAdded[0].communitySources)
    }

    @Test
    fun `a source turns stale once it goes half a year without a release`() {
        val now = 1_800_000_000_000L
        val day = 24 * 60 * 60 * 1000L
        assertEquals(false, isStaleSource(now - 30 * day, now))
        assertEquals(false, isStaleSource(now - 182 * day, now))
        assertEquals(true, isStaleSource(now - 200 * day, now))
    }
}
