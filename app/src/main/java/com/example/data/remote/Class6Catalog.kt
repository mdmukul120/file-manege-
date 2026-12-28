package com.example.data.remote

import com.example.data.model.MediaItem
import com.example.data.model.MediaCategoryType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import java.io.IOException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.TimeUnit

private enum class Catalog(val label: String) {
    FZMOVIES("FzMovies"), ANIBOX("AniBox"), PORDAX("PordaX"), MOVIEFLIX("MovieFlix")
}

private val catalogHttp = OkHttpClient.Builder().followRedirects(false).callTimeout(12, TimeUnit.SECONDS).build()
private val catalogCache = object : LinkedHashMap<String, Pair<Long, List<MediaItem>>>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<MediaItem>>>?) = size > 32
}

private suspend fun loadCatalog(source: Catalog, query: String, page: Int, refresh: Boolean): List<MediaItem> {
    val searching = query.isNotBlank()
    val endpoint = when (source) {
        Catalog.FZMOVIES -> class6Url(if (searching) "search" else "movies", "q" to query, "category" to "2", "by" to "latest", "page" to page.toString())
        Catalog.ANIBOX -> class6Url("ab", "r" to if (searching) "api/v1/search" else "api/v1/catalog", "q" to query, "category" to "anime", "page" to page.toString())
        Catalog.PORDAX -> class6Url("pordax", "action" to if (searching) "search" else "catalog", "provider" to "movielinkbd", "q" to query, "page" to page.toString())
        Catalog.MOVIEFLIX -> class6Url("movieflix", "action" to if (searching) "search" else "recent", "q" to query, "page" to page.toString())
    }
    val key = endpoint.toString()
    if (!refresh) synchronized(catalogCache) { catalogCache[key] }?.let { (at, rows) ->
        if (android.os.SystemClock.elapsedRealtime() - at < 120_000) return rows
    }
    val rows = withContext(Dispatchers.IO) {
        val root = requestClass6(endpoint)
            val found = mutableListOf<MediaItem>()
            fun scan(node: Any?, depth: Int) {
                if (depth > 8 || found.size >= 60) return
                when (node) {
                    is JSONArray -> for (i in 0 until minOf(node.length(), 100)) scan(node.opt(i), depth + 1)
                    is JSONObject -> {
                        fun field(vararg names: String) = names.firstNotNullOfOrNull { (node.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
                        val ref = when (source) {
                            Catalog.FZMOVIES, Catalog.ANIBOX -> field("id", "slug", "subject_id")
                            Catalog.PORDAX -> field("link", "path")?.takeIf { it.startsWith("/movie/") || it.startsWith("/series/") }
                            Catalog.MOVIEFLIX -> field("detailUrl", "link")?.let { raw ->
                                if (raw.startsWith("/") && !raw.startsWith("//")) raw else raw.toHttpUrlOrNull()?.takeIf { it.isHttps && it.host == "movieflix-bd.ai.studio" }?.encodedPath
                            }
                        }?.takeIf { it.length <= 512 }
                        val title = field("title", "name", "movieName", "animeTitle")
                        val image = field("poster_small", "poster", "image", "thumbnail", "posterUrl", "imageUrl")?.let(::publicHttps)?.toString()
                        if (title != null && !node.optBoolean("is_adult", false) && ref != null) found.add(MediaItem(
                            id = "class6:${source.name}:$ref", detailPath = ref,
                            title = title, posterUrl = image.orEmpty(), source = "class6:${source.label}",
                            year = node.optString("year").takeIf { it.matches(Regex("[0-9]{4}")) }.orEmpty(),
                            description = field("description", "synopsis", "plot", "overview").orEmpty().take(2500),
                            mediaType = if (source == Catalog.ANIBOX) MediaCategoryType.ANIME else MediaCategoryType.MOVIE,
                            hasResource = true
                        ))
                        for (name in listOf("data", "results", "items", "movies", "anime", "categories", "sections", "entries", "list", "catalog", "moviebox", "anilist", "animes", "hianime")) scan(node.opt(name), depth + 1)
                    }
                }
            }
            scan(root, 0)
            found.distinctBy { it.id }
    }
    synchronized(catalogCache) { catalogCache[key] = android.os.SystemClock.elapsedRealtime() to rows }
    return rows
}


internal suspend fun loadClass6Titles(
    query: String = "", refresh: Boolean = false, onPartial: (List<MediaItem>) -> Unit = {}
): List<MediaItem> = supervisorScope {
    val completed = mutableMapOf<Catalog, List<MediaItem>>()
    fun merge(): List<MediaItem> {
        val providers = Catalog.entries.map { completed[it].orEmpty() }
        return (0 until (providers.maxOfOrNull { it.size } ?: 0)).flatMap { index -> providers.mapNotNull { it.getOrNull(index) } }
            .distinctBy { it.id }
    }
    val updates = kotlinx.coroutines.channels.Channel<Pair<Catalog, List<MediaItem>>>(Catalog.entries.size)
    Catalog.entries.forEach { source ->
        launch {
            val rows = try { loadCatalog(source, query, 1, refresh).take(20) }
                catch (cancellation: CancellationException) { throw cancellation }
                catch (_: Exception) { emptyList() }
            updates.send(source to rows)
        }
    }
    repeat(Catalog.entries.size) {
        val (source, rows) = updates.receive()
        completed[source] = rows
        onPartial(merge())
    }
    updates.close()
    merge()
}

private fun class6Url(route: String, vararg params: Pair<String, String>): HttpUrl =
    "https://class6-api.vercel.app/api/".toHttpUrl().newBuilder().addPathSegment(route).apply {
        params.filter { it.second.isNotBlank() }.forEach { (key, value) -> addQueryParameter(key, value) }
    }.build()

private suspend fun requestClass6(url: HttpUrl): Any = suspendCancellableCoroutine { continuation ->
    val call = catalogHttp.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
    continuation.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) { continuation.resumeWithException(e) }
        override fun onResponse(call: Call, response: Response) {
            try {
                val root = response.use {
                    check(it.isSuccessful) { "Provider unavailable" }
                    val body = it.peekBody(1_500_001)
                    check(body.contentLength() <= 1_500_000) { "Provider response too large" }
                    JSONTokener(body.string()).nextValue().also { json ->
                        check(json is JSONObject || json is JSONArray)
                        if (json is JSONObject) check(json.optBoolean("success", true)) { "Provider unavailable" }
                    }
                }
                continuation.resume(root)
            } catch (e: Exception) { continuation.resumeWithException(e) }
        }
    })
}

internal fun publicHttps(raw: String): HttpUrl? = raw.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
        '.' in it.host && it.host.last().isLetter() && !it.host.endsWith(".local") && !it.host.endsWith(".internal")
}

internal data class Class6Stream(val url: String, val label: String, val hls: Boolean, val dash: Boolean)

internal fun parseClass6Streams(root: Any): List<Class6Stream> {
    val streams = linkedMapOf<String, Class6Stream>()
    fun visit(node: Any?, depth: Int, parentQuality: String) {
        if (depth > 9 || streams.size >= 20) return
        when (node) {
            is JSONArray -> for (i in 0 until minOf(node.length(), 50)) visit(node.opt(i), depth + 1, parentQuality)
            is JSONObject -> {
                val quality = node.optString("quality").takeIf { it.matches(Regex("(?i)([0-9]{3,4}p|4k|auto)")) } ?: parentQuality
                val format = node.optString("type", node.optString("ext", node.optString("format"))).trimStart('.').lowercase(java.util.Locale.ROOT)
                for (key in listOf("direct_url", "streamUrl", "stream_url", "downloadUrl", "file", "url", "link", "videoUrl", "playUrl")) {
                    val url = publicHttps(node.optString(key)) ?: continue
                    val ext = url.encodedPath.substringAfterLast('.').lowercase(java.util.Locale.ROOT)
                    val supported = setOf("mp4", "mkv", "webm", "m3u8", "mpd")
                    if (ext !in supported && format !in supported + setOf("hls", "dash")) continue
                    if (url.encodedPath.contains("/embed", ignoreCase = true)) continue
                    streams.putIfAbsent(url.toString(), Class6Stream(url.toString(), quality.ifBlank { "Video" },
                        ext == "m3u8" || format in setOf("m3u8", "hls"), ext == "mpd" || format in setOf("mpd", "dash")))
                }
                for (key in listOf("data", "result", "streams", "sources", "qualities", "files", "linkList", "servers", "directLinks", "links", "videos")) visit(node.opt(key), depth + 1, quality)
            }
        }
    }
    visit(root, 0, "")
    return streams.values.toList()
}

internal suspend fun resolveClass6Streams(media: MediaItem, season: Int, episode: Int): List<Class6Stream> {
    val ref = media.detailPath
    require(ref.isNotBlank() && ref.length <= 512)
    val endpoint = when (media.source) {
        "class6:FzMovies" -> class6Url("links", "slug" to ref)
        "class6:AniBox" -> class6Url("ab", "r" to "api/v1/stream", "id" to ref, "season" to season.toString(), "episode" to episode.toString())
        "class6:PordaX" -> class6Url("pordax", "action" to "meta", "provider" to "movielinkbd", "link" to ref)
        "class6:MovieFlix" -> class6Url("movieflix", "action" to "links", "link" to ref)
        else -> return emptyList()
    }
    val root = requestClass6(endpoint)
    val direct = parseClass6Streams(root)
    if (direct.isNotEmpty() || media.source != "class6:PordaX") return direct
    val linkList = (root as? JSONObject)?.optJSONArray("linkList") ?: return emptyList()
    return supervisorScope {
        (0 until minOf(linkList.length(), 4)).map { index -> async {
            try {
                val link = linkList.optJSONObject(index)?.optJSONArray("directLinks")?.optJSONObject(0)?.optString("link").orEmpty()
                if (link.isBlank() || link.length > 2048) emptyList()
                else parseClass6Streams(requestClass6(class6Url("pordax", "action" to "stream", "provider" to "movielinkbd", "type" to "movie", "link" to link)))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        } }.awaitAll().flatten().distinctBy { it.url }
    }
}
