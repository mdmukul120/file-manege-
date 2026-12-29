package com.example

import com.example.data.remote.parseClass6Streams
import com.example.data.remote.publicHttps
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Class6StreamTest {
    @Test fun parsesDirectSourcesButNotEmbedsOrCleartext() {
        val entries = parseClass6Streams(JSONObject("""{"linkList":[{"quality":"720p","servers":[
            {"type":"mkv","downloadUrl":"https://media.example.com/video.mkv"},
            {"type":"mkv","link":"https://media.example.com/video.mkv"},
            {"type":"mkv","playUrl":"https://media.example.com/player/embed?id=1"},
            {"url":"http://media.example.com/clear.mp4"},
            {"url":"https://media.example.com/playlist.m3u8"}
        ]}]}"""))
        assertEquals(2, entries.size)
        assertEquals("720p", entries.first().label)
        assertTrue(entries.last().hls)
    }

    @Test fun normalizesAniBoxMovieBoxIdsAndParsesNumericQuality() {
        assertEquals("123456", com.example.data.remote.normalizeAniBoxId("mb_123456"))
        assertEquals("anime-123", com.example.data.remote.normalizeAniBoxId("anime-123"))
        val entries = parseClass6Streams(JSONObject("""{"playbackHeaders":{"Referer":"https://movie-box.co/","Cookie":"ignored"},"sources":[
            {"url":"https://cdn.aoneroom.com/video.mp4","type":"mp4","quality":720},
            {"url":"https://media.example.com/video.mp4","type":"mp4","quality":480}
        ]}"""), acceptAniHeaders = true)
        assertEquals("720p", entries[0].label)
        assertEquals(mapOf("Referer" to "https://movie-box.co/"), entries[0].headers)
        assertTrue(entries[1].headers.isEmpty())
    }

    @Test fun identifiesDocumentedProviderPlaybackAsHls() {
        val payload = JSONObject("""{"streams":[{"playback_url":"https://hdplay4u.vercel.app/api/proxy?type=hls","quality":"480p/720p/1080p"}]}""")
        assertTrue(parseClass6Streams(payload, acceptHdHls = true).single().hls)
        assertTrue(parseClass6Streams(payload).isEmpty())
    }

    @Test fun rejectsNonPublicInputForms() {
        listOf("file:///tmp/x.mp4", "https://127.0.0.1/x.mp4", "https://router.local/x.mp4",
            "https://user:pass@media.example.com/x.mp4", "https://media.example.com:8443/x.mp4").forEach { assertNull(publicHttps(it)) }
        assertNotNull(publicHttps("https://media.example.com/video.mp4"))
    }
}
