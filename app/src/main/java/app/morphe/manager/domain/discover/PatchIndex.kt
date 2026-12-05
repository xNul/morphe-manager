/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-manager
 */

package app.morphe.manager.domain.discover

import androidx.compose.runtime.Immutable
import app.morphe.manager.util.CodeHost
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * The community's patch sources and the apps they patch, as the community patches website lists
 * them, whether or not the user has added them.
 *
 * @param apps What the website says about each app a source patches, by package.
 * @param featured The packages the website features, in its order.
 */
@Immutable
data class PatchIndex(
    val apps: Map<String, IndexApp>,
    val sources: List<IndexSource>,
    val featured: List<String>
)

/**
 * An app as the community patches website describes it, from its Google Play listing.
 *
 * @param category The website's group for the app, such as "Video", null when it names none.
 * @param installs How many times Play counts it installed, null when unknown.
 */
@Immutable
data class IndexApp(
    val packageName: String,
    val name: String,
    val category: String?,
    val description: String?,
    val installs: Long?
)

/** A patch of a community source, by its name, and whether the source applies it by default. */
@Immutable
data class IndexPatch(val name: String, val recommended: Boolean)

/**
 * A community patch source.
 *
 * @param host The code host's key, such as "github", see [CodeHost.key].
 * @param repo The repository as `owner/repo`.
 * @param updatedAt When the source last released, in milliseconds since the epoch.
 * @param patchesByApp The source's patches for each app they name, universal ones aside.
 */
@Immutable
data class IndexSource(
    val host: String,
    val repo: String,
    val name: String,
    val stars: Int,
    val updatedAt: Long?,
    val patchesByApp: Map<String, List<IndexPatch>>
) {
    /** The repository's page, as an added source's endpoint names it, null on an unknown host. */
    val repositoryUrl: String?
        get() = CodeHost.entries.firstOrNull { it.key == host }?.let { "https://${it.host}/$repo" }

    /** The repository as `github=owner/repo`, as the blocklist names sources. */
    val repositoryKey: String get() = "$host=$repo"
}

/**
 * The index in [text], the community patches website's `catalog.json`. Its format is not
 * documented, so each part is read on its own and an entry that does not read is left out, rather
 * than the whole index failing. Null when [text] is no index at all.
 */
fun parsePatchIndex(json: Json, text: String): PatchIndex? {
    val root = runCatching { json.decodeFromString<CatalogDto>(text) }.getOrNull() ?: return null
    // Each patch names its apps through an entry of this shared list
    val compatibilities = root.compatibilities.map(::packagesOf)

    val apps = root.store.mapNotNull { (packageName, element) ->
        val app = runCatching { json.decodeFromJsonElement<StoreDto>(element) }.getOrNull() ?: return@mapNotNull null
        packageName to IndexApp(
            packageName = packageName,
            name = app.name?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
            category = app.category?.takeIf { it.isNotBlank() },
            description = app.description?.takeIf { it.isNotBlank() },
            installs = app.installs
        )
    }.toMap()

    val sources = root.bundles.mapNotNull { element ->
        val bundle = runCatching { json.decodeFromJsonElement<BundleDto>(element) }.getOrNull() ?: return@mapNotNull null
        val host = bundle.source?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val repo = bundle.repo?.takeIf { it.count { c -> c == '/' } == 1 } ?: return@mapNotNull null
        val patchesByApp = mutableMapOf<String, MutableList<IndexPatch>>()
        bundle.patches.forEach { patch ->
            val name = patch.name?.takeIf { it.isNotBlank() } ?: return@forEach
            val key = patch.compatiblePackagesKey ?: patch.compatibilityKey ?: return@forEach
            compatibilities.getOrNull(key).orEmpty().forEach { packageName ->
                patchesByApp.getOrPut(packageName) { mutableListOf() } += IndexPatch(name, patch.default)
            }
        }
        IndexSource(
            host = host,
            repo = repo,
            name = bundle.name?.takeIf { it.isNotBlank() } ?: repo,
            stars = bundle.stars,
            updatedAt = bundle.updatedAt,
            patchesByApp = patchesByApp
        )
    }

    return PatchIndex(apps = apps, sources = sources, featured = root.featured.filter { it in apps })
}

/**
 * The packages an entry of the index's compatibility list names: a list of `{packageName, …}`,
 * or of the older `{package: [versions]}`.
 */
private fun packagesOf(entry: JsonElement): Set<String> {
    val items = (entry as? JsonArray) ?: return emptySet()
    return items.flatMapTo(mutableSetOf()) { item ->
        val fields = item as? JsonObject ?: return@flatMapTo emptyList()
        fields["packageName"]?.let { listOfNotNull(runCatching { it.jsonPrimitive.contentOrNull }.getOrNull()) }
            ?: fields.keys
    }
}

@Serializable
private class CatalogDto(
    val bundles: List<JsonElement> = emptyList(),
    val store: Map<String, JsonElement> = emptyMap(),
    val compatibilities: List<JsonElement> = emptyList(),
    val featured: List<String> = emptyList()
)

@Serializable
private class StoreDto(
    val name: String? = null,
    val category: String? = null,
    val description: String? = null,
    val installs: Long? = null
)

@Serializable
private class BundleDto(
    val source: String? = null,
    val repo: String? = null,
    val name: String? = null,
    val stars: Int = 0,
    val updatedAt: Long? = null,
    val patches: List<PatchDto> = emptyList()
)

@Serializable
private class PatchDto(
    val name: String? = null,
    val default: Boolean = false,
    val compatiblePackagesKey: Int? = null,
    val compatibilityKey: Int? = null
)
