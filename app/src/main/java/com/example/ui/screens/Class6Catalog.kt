package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
private data class Entry(val title: String, val image: String?, val subtitle: String)
private val catalogHttp = OkHttpClient.Builder().callTimeout(9, TimeUnit.SECONDS).build()
private val catalogCache = object : LinkedHashMap<String, Pair<Long, List<Entry>>>(32, .75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, List<Entry>>>?) = size > 32
}

private suspend fun loadCatalog(source: Catalog, query: String, page: Int, refresh: Boolean): List<Entry> {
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
            val found = mutableListOf<Entry>()
            fun scan(node: Any?, depth: Int) {
                if (depth > 8 || found.size >= 60) return
                when (node) {
                    is JSONArray -> for (i in 0 until minOf(node.length(), 100)) scan(node.opt(i), depth + 1)
                    is JSONObject -> {
                        fun field(vararg names: String) = names.firstNotNullOfOrNull { (node.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
                        val title = field("title", "name", "movieName", "animeTitle")
                        val image = field("poster", "image", "thumbnail", "posterUrl", "imageUrl")?.takeIf { it.startsWith("https://") }
                        val subtitle = listOfNotNull(field("year", "releaseYear"), field("type", "genre", "category")).joinToString(" · ")
                        if (title != null) found.add(Entry(title, image, subtitle))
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

@Composable
internal fun Class6CatalogEntry(modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    Button(onClick = { open = true }, modifier = modifier.fillMaxWidth()) { Text("Discover · Class6 Catalog") }
    if (open) Dialog(onDismissRequest = { open = false }) {
        Surface(shape = RoundedCornerShape(24.dp), color = Color(0xFF131823)) {
            var source by rememberSaveable { mutableStateOf(Catalog.FZMOVIES) }
            var query by rememberSaveable { mutableStateOf("") }
            var page by rememberSaveable { mutableIntStateOf(1) }
            var refresh by remember { mutableIntStateOf(0) }
            var rows by remember { mutableStateOf(emptyList<Entry>()) }
            var loading by remember { mutableStateOf(true) }
            var error by remember { mutableStateOf(false) }
            LaunchedEffect(source, query, page, refresh) {
                loading = true
                error = false
                rows = emptyList()
                if (query.isNotBlank()) delay(350)
                try { rows = loadCatalog(source, query.trim(), page, refresh > 0) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { error = true }
                finally { loading = false }
            }
            Column(Modifier.fillMaxWidth().heightIn(max = 660.dp)) {
                Column(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF263A5D), Color(0xFF49325D)))).padding(16.dp)) {
                    Text("DISCOVER", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Text("Four catalogs · No account required", color = Color(0xFFE2DDF6))
                }
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(Catalog.entries) { provider -> FilterChip(source == provider, { source = provider; page = 1; refresh = 0 }, { Text(provider.label) }) }
                }
                OutlinedTextField(query, { query = it.take(100); page = 1; refresh = 0 }, Modifier.fillMaxWidth().padding(horizontal = 12.dp), label = { Text("Search catalog") }, singleLine = true)
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth(), contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when {
                        loading -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                        error -> item { Text("This provider is temporarily unavailable."); TextButton({ refresh++ }) { Text("Retry") } }
                        rows.isEmpty() -> item { Text("No titles found on this page.") }
                        else -> items(rows, key = { it.title }) { entry ->
                            Card { Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                AsyncImage(entry.image, null, Modifier.size(46.dp, 65.dp), contentScale = ContentScale.Crop)
                                Column { Text(entry.title, style = MaterialTheme.typography.titleSmall); if (entry.subtitle.isNotEmpty()) Text(entry.subtitle, style = MaterialTheme.typography.bodySmall) }
                            } }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton({ page--; refresh = 0 }, enabled = page > 1 && !loading) { Text("Previous") }
                    TextButton({ page++; refresh = 0 }, enabled = rows.isNotEmpty() && !loading && page < 100) { Text("Next") }
                    TextButton({ open = false }) { Text("Close") }
                }
            }
        }
    }
}
