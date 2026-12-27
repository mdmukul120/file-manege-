package com.example.data.remote

import com.example.data.model.MediaItem
import com.example.data.model.MediaCategoryType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

private enum class Catalog(val label: String) {
    FZMOVIES("FzMovies"), ANIBOX("AniBox"), PORDAX("PordaX"), MOVIEFLIX("MovieFlix")
}

private val catalogHttp = OkHttpClient.Builder().callTimeout(9, TimeUnit.SECONDS).build()
private val catalogCache = object : LinkedHashMap<String, Pair<Long, List<MediaItem>>>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<MediaItem>>>?) = size > 32
}

private suspend fun loadCatalog(source: Catalog, query: String, page: Int, refresh: Boolean): List<MediaItem> {
    val url = "https://class6-api.vercel.app/api/unified".toHttpUrl().newBuilder()
        .addQueryParameter("source", source.name.lowercase(java.util.Locale.ROOT))
    fun param(key: String, value: String) { url.addQueryParameter(key, value) }
    val searching = query.isNotBlank()
    if (searching) param("q", query)
    param("page", page.toString())
    when (source) {
        Catalog.FZMOVIES -> { param("action", if (searching) "search" else "movies"); param("category", "2"); param("by", "latest") }
        Catalog.ANIBOX -> { param("r", if (searching) "api/v1/search" else "api/v1/catalog"); param("category", "anime") }
        Catalog.PORDAX -> { param("action", if (searching) "search" else "catalog"); param("provider", "movielinkbd") }
        Catalog.MOVIEFLIX -> param("action", if (searching) "search" else "recent")
    }
    val endpoint = url.build()
    val key = endpoint.toString()
    if (!refresh) synchronized(catalogCache) { catalogCache[key] }?.let { (at, rows) ->
        if (android.os.SystemClock.elapsedRealtime() - at < 120_000) return rows
    }
    val rows = withContext(Dispatchers.IO) {
        catalogHttp.newCall(Request.Builder().url(endpoint).build()).execute().use { response ->
            check(response.isSuccessful)
            val root = JSONTokener(response.peekBody(1_500_000).string()).nextValue()
            check(root is JSONObject || root is JSONArray)
            if (root is JSONObject) check(root.optBoolean("success", true) && !root.optString("error").let { it.isNotBlank() && it != "null" })
            val found = mutableListOf<MediaItem>()
            fun scan(node: Any?, depth: Int) {
                if (depth > 8 || found.size >= 60) return
                when (node) {
                    is JSONArray -> for (i in 0 until minOf(node.length(), 100)) scan(node.opt(i), depth + 1)
                    is JSONObject -> {
                        fun field(vararg names: String) = names.firstNotNullOfOrNull { (node.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
                        val title = field("title", "name", "movieName", "animeTitle")
                        val image = field("poster", "image", "thumbnail", "posterUrl", "imageUrl")?.takeIf { it.startsWith("https://") }
                        if (title != null) found.add(MediaItem(
                            id = "class6:${source.name}:${field("id", "slug", "detailUrl", "link") ?: title}",
                            title = title, posterUrl = image.orEmpty(), source = "class6:${source.label}",
                            year = field("year", "releaseYear").orEmpty(),
                            description = field("description", "synopsis", "plot").orEmpty(),
                            mediaType = if (source == Catalog.ANIBOX) MediaCategoryType.ANIME else MediaCategoryType.MOVIE,
                            hasResource = false
                        ))
                        for (name in listOf("data", "results", "items", "movies", "anime", "categories", "sections", "entries", "list", "catalog")) scan(node.opt(name), depth + 1)
                    }
                }
            }
            scan(root, 0)
            found.distinctBy { it.title }
        }
    }
    synchronized(catalogCache) { catalogCache[key] = android.os.SystemClock.elapsedRealtime() to rows }
    return rows
}


internal suspend fun loadClass6Titles(query: String = "", refresh: Boolean = false): List<MediaItem> = supervisorScope {
    val providers = Catalog.entries.map { source ->
        async {
            try { loadCatalog(source, query, 1, refresh).take(18) }
            catch (cancellation: CancellationException) { throw cancellation }
            catch (_: Exception) { emptyList() }
        }
    }.awaitAll()
    (0 until (providers.maxOfOrNull { it.size } ?: 0)).flatMap { index -> providers.mapNotNull { it.getOrNull(index) } }
        .distinctBy { it.title.trim().lowercase(java.util.Locale.ROOT) }
}
