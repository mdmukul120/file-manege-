package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaItem as PlayerItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.example.data.model.MediaItem
import com.example.data.remote.Class6Stream
import com.example.data.remote.loadClass6Titles
import com.example.data.remote.publicHttps
import com.example.data.remote.resolveClass6Streams
import com.example.ui.components.PosterCard
import com.example.ui.theme.CinePulseTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import okhttp3.Dns
import okhttp3.OkHttpClient
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

class FlixActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        coil.Coil.setImageLoader(coil.ImageLoader.Builder(applicationContext).okHttpClient(streamClient).build())
        setContent { CinePulseTheme { Class6Home(lifecycle) } }
    }
}

private val streamClient = OkHttpClient.Builder().followSslRedirects(false)
    .connectTimeout(8, TimeUnit.SECONDS).readTimeout(15, TimeUnit.SECONDS)
    .proxy(java.net.Proxy.NO_PROXY)
    .dns(object : Dns {
        override fun lookup(hostname: String): List<java.net.InetAddress> = Dns.SYSTEM.lookup(hostname).filter { ip ->
            val bytes = ip.address.map { it.toInt() and 255 }
            !ip.isAnyLocalAddress && !ip.isLoopbackAddress && !ip.isLinkLocalAddress &&
                !ip.isSiteLocalAddress && !ip.isMulticastAddress &&
                if (bytes.size == 4) bytes[0] in 1..223 && !(bytes[0] == 100 && bytes[1] in 64..127)
                else bytes[0] and 0xe0 == 0x20
        }.ifEmpty { throw UnknownHostException("No public media address") }
    })
    .addInterceptor { chain ->
        if (publicHttps(chain.request().url.toString()) == null) throw java.io.IOException("Invalid media origin")
        chain.proceed(chain.request())
    }
    .addNetworkInterceptor { chain ->
        if (publicHttps(chain.request().url.toString()) == null) throw java.io.IOException("Invalid media origin")
        chain.proceed(chain.request())
    }.build()

@Composable
private fun Class6Home(lifecycle: Lifecycle) {
    var query by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var rows by remember { mutableStateOf(emptyList<MediaItem>()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<MediaItem?>(null) }
    var playing by remember { mutableStateOf<Class6Stream?>(null) }
    val focus = LocalFocusManager.current
    LaunchedEffect(query, refresh) {
        loading = true
        rows = emptyList()
        if (query.isNotBlank()) delay(350)
        rows = loadClass6Titles(query.trim(), refresh > 0) { rows = it }
        loading = false
    }
    BackHandler(playing != null || selected != null) { if (playing != null) playing = null else selected = null }
    Surface(Modifier.fillMaxSize()) {
        val title = selected
        val stream = playing
        when {
            stream != null && title != null -> Playback(title.title, stream, lifecycle) { playing = null }
            title != null -> TitleDetails(title, onBack = { selected = null }, onPlay = { playing = it })
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(Color(0xFF101629), Color(0xFF185759)))).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Image(painterResource(R.drawable.mukul_flix_mark), null, Modifier.size(48.dp))
                    Column { Text("Mukul Flix", style = MaterialTheme.typography.headlineSmall); Text("Developer · Mukul Ahmed", style = MaterialTheme.typography.labelMedium) }
                }
                OutlinedTextField(query, { query = it.take(100); refresh = 0 }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    label = { Text("Search all catalogs") }, singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
                    trailingIcon = { if (query.isNotBlank()) TextButton(onClick = { query = ""; focus.clearFocus() }) { Text("Clear") } })
                Text(if (query.isBlank()) "Discover" else "Search results", Modifier.padding(horizontal = 16.dp, vertical = 6.dp), style = MaterialTheme.typography.titleLarge)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (rows.isEmpty() && !loading) {
                    Text("No titles found. A provider may be temporarily unavailable.", Modifier.padding(16.dp))
                    TextButton(onClick = { refresh++ }) { Text("Try again") }
                }
                LazyVerticalGrid(columns = GridCells.Adaptive(116.dp), contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(rows, key = { it.id }) { media ->
                        Column {
                            PosterCard(item = media, cardWidth = null, onClick = { focus.clearFocus(); selected = media })
                            Text(media.source.substringAfter(':'), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 4.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TitleDetails(media: MediaItem, onBack: () -> Unit, onPlay: (Class6Stream) -> Unit) {
    var season by rememberSaveable(media.id) { mutableStateOf("1") }
    var episode by rememberSaveable(media.id) { mutableStateOf("1") }
    var attempt by remember { mutableIntStateOf(0) }
    var streams by remember { mutableStateOf(emptyList<Class6Stream>()) }
    var loading by remember { mutableStateOf(false) }
    var attempted by remember { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        if (attempt == 0) return@LaunchedEffect
        loading = true
        streams = emptyList()
        try { streams = resolveClass6Streams(media, season.toIntOrNull()?.coerceAtLeast(1) ?: 1, episode.toIntOrNull()?.coerceAtLeast(1) ?: 1) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { streams = emptyList() }
        finally { loading = false; attempted = true }
    }
    androidx.compose.foundation.lazy.LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { TextButton(onClick = onBack) { Text("Back to titles") } }
        item { Text(media.title, style = MaterialTheme.typography.headlineSmall) }
        item { Text(listOf(media.source.substringAfter(':'), media.year).filter(String::isNotBlank).joinToString(" · ")) }
        if (media.description.isNotBlank()) item { Text(media.description) }
        if (media.source == "class6:AniBox") item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(season, { season = it.filter(Char::isDigit).take(3); streams = emptyList(); attempted = false }, Modifier.weight(1f), label = { Text("Season") }, enabled = !loading, singleLine = true)
                OutlinedTextField(episode, { episode = it.filter(Char::isDigit).take(4); streams = emptyList(); attempted = false }, Modifier.weight(1f), label = { Text("Episode") }, enabled = !loading, singleLine = true)
            }
        }
        item { Button(onClick = { attempt++ }, enabled = !loading) { Text(if (loading) "Loading video sources…" else if (attempted) "Refresh video sources" else "Find video sources") } }
        if (attempted && !loading && streams.isEmpty()) item { Text("No compatible HTTPS video was returned for this title or episode.") }
        items(streams.size) { index ->
            val source = streams[index]
            OutlinedButton(onClick = { onPlay(source) }, modifier = Modifier.fillMaxWidth()) { Text("Play · ${source.label} · Source ${index + 1}") }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun Playback(title: String, stream: Class6Stream, lifecycle: Lifecycle, onClose: () -> Unit) {
    val context = LocalContext.current
    var error by remember(stream) { mutableStateOf(false) }
    val player = remember(stream, context) {
        ExoPlayer.Builder(context).setMediaSourceFactory(DefaultMediaSourceFactory(OkHttpDataSource.Factory(streamClient))).build().apply {
            val item = PlayerItem.Builder().setUri(stream.url)
            if (stream.hls) item.setMimeType(MimeTypes.APPLICATION_M3U8)
            if (stream.dash) item.setMimeType(MimeTypes.APPLICATION_MPD)
            setMediaItem(item.build())
        }
    }
    DisposableEffect(player, lifecycle) {
        val listener = object : Player.Listener { override fun onPlayerError(failure: PlaybackException) { error = true } }
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP) player.pause() }
        player.addListener(listener)
        lifecycle.addObserver(observer)
        player.prepare()
        player.playWhenReady = true
        onDispose { lifecycle.removeObserver(observer); player.removeListener(listener); player.release() }
    }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        TextButton(onClick = onClose) { Text("Back to video sources") }
        Text(title, Modifier.padding(horizontal = 16.dp), color = Color.White)
        if (error) Text("This stream could not play. Try another source or refresh the links.", Modifier.padding(16.dp), color = Color.White)
        AndroidView(factory = { viewContext -> PlayerView(viewContext).apply { this.player = player } },
            update = { it.player = player }, modifier = Modifier.weight(1f).fillMaxWidth())
    }
}
