package com.nuvio.app.features.player.desktop

import co.touchlab.kermit.Logger
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Serves the page that hosts YouTube's embedded player over http://127.0.0.1.
 *
 * YouTube refuses to play an embed whose page sends no referrer (error 153), which a
 * file:// page like the player controls never does. The controls page puts this page in
 * an iframe, so the embed sees a real origin.
 */
internal object YouTubeEmbedServer {
    private const val PAGE_PATH = "/youtube-embed.html"
    private const val PAGE_RESOURCE = "/player-ui/youtube-embed.html"
    private val log = Logger.withTag("YouTubeEmbed")

    private val pageBytes: ByteArray? by lazy {
        YouTubeEmbedServer::class.java.getResourceAsStream(PAGE_RESOURCE)?.use { it.readBytes() }
    }

    private val baseUrl: String? by lazy {
        val page = pageBytes ?: run {
            log.w { "embed page resource $PAGE_RESOURCE is missing" }
            return@lazy null
        }
        runCatching {
            val loopback = InetAddress.getByName("127.0.0.1")
            val server = HttpServer.create(InetSocketAddress(loopback, 0), 0)
            server.createContext("/") { exchange ->
                exchange.use {
                    if (exchange.requestMethod != "GET" || exchange.requestURI.path != PAGE_PATH) {
                        exchange.sendResponseHeaders(404, -1)
                        return@use
                    }
                    exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
                    exchange.responseHeaders.add("Cache-Control", "no-store")
                    exchange.sendResponseHeaders(200, page.size.toLong())
                    exchange.responseBody.write(page)
                }
            }
            server.executor = Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "nuvio-youtube-embed").apply { isDaemon = true }
            }
            server.start()
            "http://127.0.0.1:${server.address.port}$PAGE_PATH"
        }.onFailure { error ->
            log.w(error) { "starting the embed page server failed" }
        }.getOrNull()
    }

    /** The embed page URL for [videoId] starting at [startSeconds], or null when the server can't run. */
    fun pageUrl(videoId: String, startSeconds: Long): String? {
        val base = baseUrl ?: return null
        val id = URLEncoder.encode(videoId, Charsets.UTF_8)
        return "$base?v=$id&start=${startSeconds.coerceAtLeast(0L)}"
    }
}
