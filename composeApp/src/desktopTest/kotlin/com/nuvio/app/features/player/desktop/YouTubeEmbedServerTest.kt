package com.nuvio.app.features.player.desktop

import java.net.HttpURLConnection
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class YouTubeEmbedServerTest {

    @Test
    fun `embed page is served from a loopback origin`() {
        val pageUrl = assertNotNull(YouTubeEmbedServer.pageUrl("dQw4w9WgXcQ", startSeconds = 42))
        assertTrue(pageUrl.startsWith("http://127.0.0.1:"), pageUrl)
        assertTrue(pageUrl.endsWith("/youtube-embed.html?v=dQw4w9WgXcQ&start=42"), pageUrl)

        val connection = URI(pageUrl).toURL().openConnection() as HttpURLConnection
        try {
            assertEquals(200, connection.responseCode)
            val body = connection.inputStream.bufferedReader().readText()
            assertTrue(body.contains("https://www.youtube.com/iframe_api"))
        } finally {
            connection.disconnect()
        }
    }

    @Test
    fun `negative start is clamped and other paths are not served`() {
        val pageUrl = assertNotNull(YouTubeEmbedServer.pageUrl("dQw4w9WgXcQ", startSeconds = -5))
        assertTrue(pageUrl.endsWith("&start=0"), pageUrl)

        val other = URI(pageUrl.substringBefore("/youtube-embed.html") + "/controls.html").toURL()
        val connection = other.openConnection() as HttpURLConnection
        try {
            assertEquals(404, connection.responseCode)
        } finally {
            connection.disconnect()
        }
    }
}
