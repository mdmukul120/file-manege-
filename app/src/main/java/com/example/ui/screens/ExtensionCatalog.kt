package com.example.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val repositories = listOf("zs-kotlin-extension", "zs-extension")
private val manifestClient = OkHttpClient.Builder().followRedirects(false)
    .callTimeout(8, TimeUnit.SECONDS).build()
private data class ExtensionListing(val name: String, val version: String, val builtIn: Boolean)

private suspend fun readManifest(repository: String): List<ExtensionListing> = withContext(Dispatchers.IO) {
    require(repository in repositories)
    val request = Request.Builder().url("https://raw.githubusercontent.com/devfahim00/$repository/main/repo.json").build()
    manifestClient.newCall(request).execute().use { response ->
        check(response.isSuccessful)
        val body = response.peekBody(65537)
        check(body.contentLength() <= 65536)
        val entries = JSONObject(body.string()).getJSONArray("extensions")
        (0 until minOf(entries.length(), 100)).mapNotNull { index ->
            val entry = entries.optJSONObject(index) ?: return@mapNotNull null
            val name = entry.optString("name").trim().take(80)
            if (name.isBlank() || entry.optBoolean("adult", true)) return@mapNotNull null
            ExtensionListing(name, entry.optString("version").take(24),
                repository == "zs-extension" && entry.optString("id") == "movielinkbd")
        }
    }
}

@Composable
internal fun ExtensionCatalogButton() {
    var visible by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { visible = true }) { Text("Extension catalogs") }
    if (visible) {
        var repository by rememberSaveable { mutableStateOf(0) }
        var retry by remember { mutableIntStateOf(0) }
        var rows by remember { mutableStateOf<List<ExtensionListing>?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(repository, retry) {
            rows = null
            failed = false
            try { rows = readManifest(repositories[repository]) }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { failed = true }
        }
        AlertDialog(onDismissRequest = { visible = false }, title = { Text("ZeroStream catalogs") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = repository == 0, onClick = { repository = 0 }, label = { Text("Kotlin") })
                    FilterChip(selected = repository == 1, onClick = { repository = 1 }, label = { Text("Rust") })
                }
                Text("Read-only catalog. ZeroStream plugins are not installed or run in Mukul Flix.")
                when {
                    failed -> TextButton(onClick = { retry++ }) { Text("Could not load · Retry") }
                    rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    rows.orEmpty().isEmpty() -> Text("No compatible listings to show.")
                    else -> LazyColumn(Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(rows.orEmpty()) { row ->
                            Column {
                                Text("${row.name} ${row.version}", style = MaterialTheme.typography.titleSmall)
                                Text(if (row.builtIn) "MovieLinkBD already available in Home and Search" else "ZeroStream only", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton(onClick = { visible = false }) { Text("Close") } })
    }
}
