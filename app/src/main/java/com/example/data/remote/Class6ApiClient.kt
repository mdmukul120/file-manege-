package com.example.data.remote

import com.example.data.model.*
import java.io.File
import java.util.Locale
import kotlinx.coroutines.CancellationException

/** Maps Class6 to the existing home, explore, library, and player models. */
@Suppress("UNUSED_PARAMETER")
class Class6ApiClient(val subtitleCacheDir: File? = null) {
    private val youtube = YouTubeFeedClient()
    @Volatile private var home: HomeFeed? = null
    val isApiKeyConfigured = false
    fun updateRuntimeApiKey(newKey: String) = Unit
    fun rotateDirectHost() = Unit

    suspend fun getCachedHome(source: ContentSource, language: ContentLanguage, safeMode: Boolean): HomeFeed? = home

    suspend fun getHome(source: ContentSource, language: ContentLanguage, safeMode: Boolean, forceRefresh: Boolean): HomeFeed {
        val titles = loadClass6Titles(refresh = forceRefresh)
        if (titles.isEmpty()) throw CinePulseApiException("Class6 catalog is temporarily unavailable. Try again shortly.")
        val sections = listOf("Movies" to MediaCategoryType.MOVIE, "Series" to MediaCategoryType.SERIES,
            "Anime" to MediaCategoryType.ANIME, "Dramas" to MediaCategoryType.DRAMA).mapNotNull { (label, type) ->
            titles.filter { it.mediaType == type }.takeIf { it.isNotEmpty() }?.let {
                HomeSection("class6-${type.wireValue}", label, it, categoryPath = type.wireValue)
            }
        }
        return HomeFeed(banners = titles.filter { it.posterUrl.isNotBlank() }.take(7), sections = sections,
            trendingItems = titles.take(20)).also { home = it }
    }

    suspend fun searchProgressive(query: String, page: Int, source: ContentSource, safeMode: Boolean, lang: String = "en",
        onPartialResults: suspend (List<MediaItem>) -> Unit = {}): List<MediaItem> =
        loadClass6Titles(query = query.trim().take(100), page = page, onPartial = onPartialResults)

    suspend fun search(query: String, page: Int, source: ContentSource, safeMode: Boolean, lang: String = "en") =
        searchProgressive(query, page, source, safeMode, lang)

    suspend fun filterCatalog(source: ContentSource, category: String, genre: String, year: String, page: Int, safeMode: Boolean, lang: String = "en"): List<MediaItem> {
        val key = category.lowercase(Locale.ROOT)
        if (key in setOf("18+", "adult")) return emptyList()
        val candidates = loadClass6Titles(query = genre.takeIf { it in listOf("Bengali", "Bollywood", "Hindi") }.orEmpty(), page = page)
        return candidates.filter { item ->
            val typeMatches = when (key) {
                "movies", "movie", "film" -> item.mediaType == MediaCategoryType.MOVIE
                "tv", "series", "tvseries" -> item.mediaType == MediaCategoryType.SERIES || item.mediaType == MediaCategoryType.DRAMA
                "anime" -> item.mediaType == MediaCategoryType.ANIME
                "drama", "kdrama" -> item.mediaType == MediaCategoryType.DRAMA || item.genres.any { it.equals("drama", true) }
                else -> true
            }
            val genreMatches = genre.isBlank() || genre in listOf("Bengali", "Bollywood", "Hindi") || item.genres.any { it.equals(genre, true) }
            typeMatches && genreMatches && (year.isBlank() || item.year == year || item.title.contains("($year)"))
        }
    }

    suspend fun getCatalog(category: String, page: Int, source: ContentSource, safeMode: Boolean, lang: String = "en") =
        filterCatalog(source, category, "", "", page, safeMode, lang)

    suspend fun getPlatformCatalog(platform: String, page: Int, safeMode: Boolean, lang: String = "en", source: ContentSource = ContentSource.ALL) =
        loadClass6Titles(page = page).filter { it.source.substringAfter(':').equals(platform, true) }

    suspend fun getRanking(source: ContentSource, safeMode: Boolean, lang: String = "en") = loadClass6Titles().take(12)
    suspend fun getHotSearch(safeMode: Boolean, lang: String = "en") = loadClass6Titles().take(8).map { it.title }
    suspend fun getCategories(safeMode: Boolean) = FilterOptions().categories.map { (key, label) -> CategoryChip(key, label, key) }
    suspend fun getFilterOptions(safeMode: Boolean, lang: String = "en") = FilterOptions(platforms =
        listOf("hdplay4u" to "HDPlay4u", "movielinkbd" to "MovieLinkBD", "banglaplex" to "BanglaPlex", "fzmovies" to "FzMovies", "anibox" to "AniBox", "pordax" to "PordaX", "movieflix" to "MovieFlix"))
    suspend fun suggest(query: String, source: ContentSource, safeMode: Boolean, lang: String = "en") = emptyList<String>()
    suspend fun quickSuggestPrimaryMovies(query: String, safeMode: Boolean, lang: String = "en") = loadClass6Titles(query).take(8)
    suspend fun quickSuggestSecondaryMovies(query: String, safeMode: Boolean) = emptyList<MediaItem>()

    private fun MediaItem.isYouTube() = source.equals("youtube", true) || id.startsWith("yt_")
    private suspend fun resolveItem(item: MediaItem): MediaItem = if (item.class6Ref().isNotBlank() || item.isYouTube()) item
        else loadClass6Titles(item.title).firstOrNull { it.title.equals(item.title, true) }
            ?: item // Preserve saved metadata even if the equivalent title is unavailable.

    suspend fun getDetails(item: MediaItem, safeMode: Boolean, lang: String = "en"): MediaDetail {
        val resolved = resolveItem(item)
        return if (resolved.isYouTube()) youtube.buildDetail(resolved) else getClass6Detail(resolved)
    }

    suspend fun getStreams(item: MediaItem, isMovie: Boolean, season: Int, episode: Int, lang: String = "en",
        forceRefresh: Boolean = false): Pair<List<StreamOption>, List<CaptionTrack>> {
        val resolved = resolveItem(item)
        if (resolved.isYouTube()) return youtube.buildStreams(resolved) to emptyList()
        if (resolved.class6Ref().isBlank()) return emptyList<StreamOption>() to emptyList()
        movieProviderPlayer(resolved, if (isMovie) 0 else episode)?.let { url ->
            return listOf(StreamOption("class6-browser", "Provider player", "Web", url, format = "EXTERNAL")) to emptyList()
        }
        val (streams, captions) = resolveClass6Playback(resolved, if (isMovie) 0 else season.coerceAtLeast(1), if (isMovie) 0 else episode.coerceAtLeast(1))
        return streams.mapIndexed { index, video -> StreamOption(
            id = "class6-$index", label = video.label, quality = video.label, url = video.url,
            format = when { video.hls -> "HLS"; video.dash -> "DASH"; else -> "" }, headers = video.headers
        ) } to captions
    }

    suspend fun searchYouTubeOnly(query: String, page: Int = 1, sortByLatest: Boolean = false) =
        youtube.searchYouTube(query, page = page, sortByLatest = sortByLatest)
    suspend fun resolveDirectYouTubeItem(rawUrl: String) = youtube.resolveDirectYouTubeUrl(rawUrl)
    fun buildInstantYouTubeDetail(item: MediaItem) = youtube.buildDetail(item)
    suspend fun fetchYouTubeRelated(item: MediaItem, maxResults: Int) = youtube.fetchRelated(item, maxResults)
    suspend fun fetchYouTubeVideoExtras(item: MediaItem, maxComments: Int): YouTubeFeedClient.YouTubeVideoExtras? =
        youtube.fetchVideoExtras(YouTubeFeedClient.extractRawVideoIdFromMedia(item), maxComments)
    suspend fun getReels(page: Int, safeMode: Boolean, lang: String = "en") = emptyList<ReelItem>()
    suspend fun getSportsMatches() = emptyList<SportsMatch>()
    suspend fun getStaffDetail(member: CastMember, safeMode: Boolean) = StaffDetail(member)
    suspend fun getStatus() = ApiStatusInfo(loadClass6Titles().isNotEmpty(), "Class6")

    suspend fun ensureBanglaCaptionsDetailed(item: MediaItem, season: Int, episode: Int, isMovie: Boolean,
        existingCaptions: List<CaptionTrack>, firstStreamId: String): BanglaSubtitleResult {
        val dir = subtitleCacheDir
        if (dir == null || existingCaptions.isEmpty()) return BanglaSubtitleResult(existingCaptions,
            BanglaSubtitleEngine.pickPreferredBanglaTrack(existingCaptions), false)
        return try { BanglaSubtitleEngine.ensureBanglaSubtitleDetailed(dir, existingCaptions, item.title, season, episode) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { BanglaSubtitleResult(existingCaptions, null, false) }
    }
}
