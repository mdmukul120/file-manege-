package com.example.data.remote

import com.example.data.model.*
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
    HDPLAY("HDPlay4u"), MOVIELINK("MovieLinkBD"), BANGLAPLEX("BanglaPlex"),
    FZMOVIES("FzMovies"), ANIBOX("AniBox"), PORDAX("PordaX"), MOVIEFLIX("MovieFlix")
}

private val catalogHttp = OkHttpClient.Builder().followRedirects(false).callTimeout(12, TimeUnit.SECONDS).build()
private val catalogCache = object : LinkedHashMap<String, Pair<Long, List<MediaItem>>>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<MediaItem>>>?) = size > 32
}

private suspend fun loadCatalog(source: Catalog, query: String, page: Int, refresh: Boolean): List<MediaItem> {
    val searching = query.isNotBlank()
    if (source == Catalog.MOVIELINK && !searching && page > 1) return emptyList()
    val endpoint = when (source) {
        Catalog.HDPLAY -> providerUrl(HD_HOST, listOf("api", "hd", "catalog"), "type" to "movie", "limit" to "20", "page" to page.toString(), "q" to query)
        Catalog.MOVIELINK -> providerUrl(ML_HOST, listOf("api", if (searching) "search" else "home"), "page" to page.toString(), "q" to query)
        Catalog.BANGLAPLEX -> providerUrl(BP_HOST, listOf("api", "movies"), "limit" to "20", "page" to page.toString(), "q" to query)
        Catalog.FZMOVIES -> class6Url(if (searching) "search" else "movies", "q" to query, "category" to "2", "by" to "latest", "page" to page.toString())
        Catalog.ANIBOX -> class6Url("ab", "r" to if (searching) "api/v1/search" else "api/v1/catalog", "q" to query, "category" to "anime", "page" to page.toString())
        Catalog.PORDAX -> class6Url("pordax", "action" to if (searching) "search" else "posts", "provider" to "movielinkbd", "q" to query, "page" to page.toString())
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
                            Catalog.HDPLAY -> field("key")?.takeIf { it.matches(providerKey) }
                            Catalog.BANGLAPLEX -> field("slug")?.takeIf { it.matches(providerKey) }
                            Catalog.ANIBOX -> field("subject_id", "id", "slug")
                            Catalog.FZMOVIES -> field("id", "slug")
                            Catalog.PORDAX, Catalog.MOVIELINK -> field("link", "path")?.takeIf { listOf("/movie/", "/series/", "/drama/", "/anime/").any(it::startsWith) }
                            Catalog.MOVIEFLIX -> field("detailUrl", "link")?.let { raw ->
                                if (raw.startsWith("/") && !raw.startsWith("//")) raw else raw.toHttpUrlOrNull()?.takeIf { it.isHttps && it.host == "movieflix-bd.ai.studio" }?.encodedPath
                            }
                        }?.takeIf { it.length <= 512 }
                        val title = field("title", "name", "movieName", "animeTitle")
                        val image = field("poster_small", "poster", "image", "thumbnail", "posterUrl", "imageUrl", "thumb")?.let(::publicHttps)?.toString()
                        if (title != null && !node.optBoolean("is_adult", false) && !node.optString("type").equals("adult", true) && ref != null) found.add(MediaItem(
                            id = "class6:${source.name}:$ref", detailPath = ref,
                            title = title, posterUrl = image.orEmpty(), source = "class6:${source.label}",
                            year = node.optString("year").takeIf { it.matches(Regex("[0-9]{4}")) }.orEmpty(),
                            description = field("description", "synopsis", "plot", "overview").orEmpty().take(2500),
                            mediaType = when {
                                node.optString("type").equals("ANIME", true) || ref.startsWith("/anime/") -> MediaCategoryType.ANIME
                                node.optString("type").equals("SERIES", true) || ref.startsWith("/series/") -> MediaCategoryType.SERIES
                                ref.startsWith("/drama/") -> MediaCategoryType.DRAMA
                                else -> MediaCategoryType.MOVIE
                            },
                            languageBadge = field("language", "languageBadge", "langs").orEmpty(),
                            qualityBadge = field("quality").orEmpty(),
                            genres = node.optJSONArray("genres")?.let { genres ->
                                (0 until minOf(genres.length(), 12)).mapNotNull { genres.opt(it) as? String }
                            } ?: field("genres", "genre")?.split(',')?.map(String::trim).orEmpty(),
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
    query: String = "", refresh: Boolean = false, page: Int = 1, onPartial: suspend (List<MediaItem>) -> Unit = {}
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
            val rows = try { loadCatalog(source, query, page, refresh).take(20) }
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
                        if (json is JSONObject) check(json.optBoolean("success", true) && json.optBoolean("ok", true)) { "Provider unavailable" }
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

internal data class Class6Stream(val url: String, val label: String, val hls: Boolean, val dash: Boolean, val headers: Map<String, String> = emptyMap())

internal fun parseClass6Streams(root: Any, acceptHdHls: Boolean = false, acceptAniHeaders: Boolean = false): List<Class6Stream> {
    val streams = linkedMapOf<String, Class6Stream>()
    fun visit(node: Any?, depth: Int, parentQuality: String) {
        if (depth > 9 || streams.size >= 20) return
        when (node) {
            is JSONArray -> for (i in 0 until minOf(node.length(), 50)) visit(node.opt(i), depth + 1, parentQuality)
            is JSONObject -> {
                val quality = node.optString("quality").trim().let { value ->
                    when {
                        value.matches(Regex("[0-9]{3,4}")) -> "${value}p"
                        value.matches(Regex("(?i)([0-9]{3,4}p|4k|auto)(/[0-9]{3,4}p)*")) -> value
                        else -> parentQuality
                    }
                }
                val format = node.optString("type", node.optString("ext", node.optString("format"))).trimStart('.').lowercase(java.util.Locale.ROOT)
                for (key in (if (acceptHdHls) listOf("playback_url") else emptyList()) + listOf("direct_url", "streamUrl", "stream_url", "downloadUrl", "file", "url", "link", "videoUrl", "playUrl")) {
                    val url = publicHttps(node.optString(key)) ?: continue
                    val providerHls = acceptHdHls && key == "playback_url" && url.host == "hdplay4u.vercel.app" && url.encodedPath == "/api/proxy"
                    if (key == "playback_url" && !providerHls) continue
                    val ext = url.encodedPath.substringAfterLast('.').lowercase(java.util.Locale.ROOT)
                    val supported = setOf("mp4", "mkv", "webm", "m3u8", "mpd")
                    if (!providerHls && ext !in supported && format !in supported + setOf("hls", "dash")) continue
                    if (url.encodedPath.contains("/embed", ignoreCase = true)) continue
                    streams.putIfAbsent(url.toString(), Class6Stream(url.toString(), quality.ifBlank { "Video" },
                        providerHls || ext == "m3u8" || format in setOf("m3u8", "hls"), ext == "mpd" || format in setOf("mpd", "dash"),
                        if (acceptAniHeaders && (url.host.endsWith(".aoneroom.com") || url.host.endsWith(".hakunaymatata.com")))
                            documentedAniHeaders(node.optJSONObject("headers") ?: (root as? JSONObject)?.optJSONObject("playbackHeaders"))
                        else emptyMap()))
                }
                for (key in listOf("data", "result", "streams", "sources", "qualities", "files", "linkList", "servers", "directLinks", "links", "videos")) visit(node.opt(key), depth + 1, quality)
            }
        }
    }
    visit(root, 0, "")
    return streams.values.toList()
}

internal suspend fun resolveClass6Playback(media: MediaItem, season: Int, episode: Int): Pair<List<Class6Stream>, List<CaptionTrack>> {
    val ref = media.class6Ref()
    require(ref.isNotBlank() && ref.length <= 512)
    if (media.source == "class6:AniBox") {
        val aniId = normalizeAniBoxId(ref)
        val requested = season to episode
        val positions = if (season == 0 && episode == 0) listOf(requested, 1 to 1) else listOf(requested)
        var lastError: Exception? = null
        for ((s, e) in positions) {
            val endpoint = class6Url("ab", "r" to "api/v1/stream", "id" to aniId, "season" to s.toString(), "episode" to e.toString())
            val root = try { requestClass6(endpoint) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failed: Exception) { lastError = failed; continue }
            val direct = parseClass6Streams(root, acceptAniHeaders = true)
            if (direct.isNotEmpty()) return direct to parseClass6Captions(root)
            lastError = null
        }
        lastError?.let { throw it }
        return emptyList<Class6Stream>() to emptyList()
    }
    val endpoint = when (media.source) {
        "class6:HDPlay4u" -> providerUrl(HD_HOST, listOf("api", "hd", "stream", ref))
        "class6:FzMovies" -> class6Url("links", "slug" to ref)
        "class6:PordaX" -> class6Url("pordax", "action" to "meta", "provider" to "movielinkbd", "link" to ref)
        "class6:MovieFlix" -> class6Url("movieflix", "action" to "links", "link" to ref)
        else -> return emptyList<Class6Stream>() to emptyList()
    }
    val root = requestClass6(endpoint)
    val direct = parseClass6Streams(root, acceptHdHls = media.source == "class6:HDPlay4u")
    val captions = parseClass6Captions(root)
    if (direct.isNotEmpty() || media.source != "class6:PordaX") return direct to captions
    val linkList = (root as? JSONObject)?.optJSONArray("linkList") ?: return emptyList<Class6Stream>() to captions
    return supervisorScope {
        (0 until minOf(linkList.length(), 4)).map { index -> async {
            try {
                val link = linkList.optJSONObject(index)?.optJSONArray("directLinks")?.optJSONObject(0)?.optString("link").orEmpty()
                if (link.isBlank() || link.length > 2048) emptyList()
                else parseClass6Streams(requestClass6(class6Url("pordax", "action" to "stream", "provider" to "movielinkbd", "type" to "movie", "link" to link)))
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { emptyList() }
        } }.awaitAll().flatten().distinctBy { it.url }
    } to captions
}

internal fun MediaItem.class6Ref(): String =
    if (id.startsWith("class6:")) id.split(':', limit = 3).getOrElse(2) { "" } else ""

internal suspend fun getClass6Detail(media: MediaItem): MediaDetail {
    val ref = media.class6Ref()
    val endpoint = when (media.source) {
        "class6:HDPlay4u" -> providerUrl(HD_HOST, listOf("api", "hd", "title", ref))
        "class6:BanglaPlex" -> providerUrl(BP_HOST, listOf("api", "movie"), "slug" to ref)
        "class6:FzMovies" -> class6Url("movie", "slug" to ref)
        "class6:AniBox" -> class6Url("ab", "r" to "api/v1/details", "id" to normalizeAniBoxId(ref))
        "class6:PordaX" -> class6Url("pordax", "action" to "meta", "provider" to "movielinkbd", "link" to ref)
        "class6:MovieFlix" -> class6Url("movieflix", "action" to "detail", "link" to ref)
        else -> return MediaDetail(media, synopsis = media.description)
    }
    val root = try { requestClass6(endpoint) as? JSONObject }
    catch (e: CancellationException) { throw e }
    catch (_: Exception) { null }
    val detail = root?.optJSONObject("detail") ?: root?.optJSONObject("data") ?: root?.optJSONObject("meta") ?: root
    fun text(obj: JSONObject?, vararg keys: String) = keys.firstNotNullOfOrNull { (obj?.opt(it) as? String)?.takeIf(String::isNotBlank) }.orEmpty()
    fun objects(values: JSONArray?) = (0 until minOf(values?.length() ?: 0, 300)).mapNotNull { values?.optJSONObject(it) }
    fun episodes(values: JSONArray?, season: Int) = objects(values).mapNotNull { ep ->
        val n = ep.optInt("episode", ep.optInt("episodeNumber", ep.optInt("number", 0)))
        if (n < 1) null else EpisodeInfo(season, n, text(ep, "title", "name").ifBlank { "Episode $n" },
            publicHttps(text(ep, "image", "thumbnail", "thumbnailUrl"))?.toString().orEmpty())
    }.distinctBy { it.episode }
    val seasonList = objects(root?.optJSONArray("seasons") ?: detail?.optJSONArray("seasons")).mapIndexed { index, season ->
        val n = season.optInt("seasonNumber", season.optInt("season", season.optInt("number", index + 1))).coerceAtLeast(1)
        SeasonInfo(n, text(season, "title", "name").ifBlank { "Season $n" }, episodes(season.optJSONArray("episodes"), n))
    }.filter { it.episodes.isNotEmpty() }.ifEmpty {
        episodes(detail?.optJSONArray("episodes"), 1).takeIf { it.isNotEmpty() }?.let { listOf(SeasonInfo(1, "Season 1", it)) }.orEmpty()
    }
    val cast = objects(detail?.optJSONArray("cast")).take(24).mapNotNull { person ->
        val name = text(person, "name", "title")
        name.takeIf(String::isNotBlank)?.let { CastMember(text(person, "id").ifBlank { name }, name,
            text(person, "role", "character"), publicHttps(text(person, "avatarUrl", "photo", "image"))?.toString().orEmpty()) }
    }
    return MediaDetail(media.copy(mediaType = if (seasonList.isNotEmpty()) MediaCategoryType.SERIES else media.mediaType),
        synopsis = text(detail, "synopsis", "overview", "description", "storyline").ifBlank { media.description }.take(3500),
        cast = cast, seasons = seasonList, seasonCount = seasonList.size, captions = parseClass6Captions(root ?: JSONObject()))
}

private fun parseClass6Captions(root: Any): List<CaptionTrack> {
    val captions = mutableListOf<CaptionTrack>()
    fun scan(node: Any?, depth: Int) {
        if (depth > 5 || captions.size >= 30) return
        when (node) {
            is JSONObject -> {
                for (key in listOf("captions", "subtitles", "tracks")) {
                    val array = node.optJSONArray(key) ?: continue
                    for (i in 0 until minOf(array.length(), 30)) {
                        val track = array.optJSONObject(i) ?: continue
                        val url = listOf("url", "file", "src", "link").firstNotNullOfOrNull { publicHttps(track.optString(it)) } ?: continue
                        val lang = track.optString("language", track.optString("lang", track.optString("srclang", "und")))
                        captions += CaptionTrack("class6-caption-${captions.size}", lang, track.optString("label", lang), url.toString())
                    }
                }
                for (key in listOf("data", "result", "detail", "streams", "sources")) scan(node.opt(key), depth + 1)
            }
            is JSONArray -> for (i in 0 until minOf(node.length(), 30)) scan(node.opt(i), depth + 1)
        }
    }
    scan(root, 0)
    return captions.distinctBy { it.url }
}

/** Separate media transport: credentials from a catalog response are never attached. */
internal val class6MediaClient: OkHttpClient by lazy {
    OkHttpClient.Builder().followSslRedirects(false).proxy(java.net.Proxy.NO_PROXY)
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(18, TimeUnit.SECONDS)
        .dns(object : okhttp3.Dns {
            override fun lookup(hostname: String): List<java.net.InetAddress> = okhttp3.Dns.SYSTEM.lookup(hostname).filter { ip ->
                val bytes = ip.address.map { it.toInt() and 255 }
                !ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isLinkLocalAddress &&
                    !ip.isSiteLocalAddress && !ip.isMulticastAddress &&
                    if (bytes.size == 4) bytes[0] in 1..223 && !(bytes[0] == 100 && bytes[1] in 64..127)
                    else bytes[0] and 0xe0 == 0x20
            }.ifEmpty { throw java.net.UnknownHostException("No public media address") }
        })
        .addInterceptor { chain ->
            if (publicHttps(chain.request().url.toString()) == null) throw IOException("Invalid media origin")
            chain.proceed(chain.request())
        }
        .addNetworkInterceptor { chain ->
            if (publicHttps(chain.request().url.toString()) == null) throw IOException("Invalid media origin")
            chain.proceed(chain.request())
        }.build()
}

private const val HD_HOST = "https://movielinkbd-api-gateway.vercel.app"
private const val ML_HOST = "https://movielinkbd-api-nine.vercel.app"
private const val BP_HOST = "https://mukul-banglaplex-api.vercel.app"
private val providerKey = Regex("[A-Za-z0-9_-]{1,160}")

private fun providerUrl(origin: String, path: List<String>, vararg params: Pair<String, String>): HttpUrl =
    origin.toHttpUrl().newBuilder().apply {
        path.forEach { addPathSegment(it) }
        params.filter { it.second.isNotBlank() }.forEach { (name, value) -> addQueryParameter(name, value) }
    }.build()

internal fun normalizeAniBoxId(ref: String): String =
    ref.removePrefix("mb_").takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: ref

private fun documentedAniHeaders(headers: JSONObject?): Map<String, String> = buildMap {
    if (headers?.optString("Referer") == "https://movie-box.co/") put("Referer", "https://movie-box.co/")
    if (headers?.optString("Origin") == "https://movie-box.co") put("Origin", "https://movie-box.co")
}

internal fun movieProviderPlayer(media: MediaItem, episode: Int): String? {
    val ref = media.class6Ref()
    return when (media.source) {
        "class6:MovieLinkBD" -> ref.takeIf { it.matches(Regex("/(movie|series|drama|anime)/[A-Za-z0-9_-]{1,160}")) }?.let {
            providerUrl(ML_HOST, listOf("api", "play"), "path" to it, "ep" to episode.takeIf { n -> n > 0 }?.toString().orEmpty())
        }
        "class6:BanglaPlex" -> ref.takeIf { it.matches(providerKey) }?.let { providerUrl(BP_HOST, listOf("watch", it)) }
        else -> null
    }?.toString()
}
