package com.nuvio.app.features.streams

import co.touchlab.kermit.Logger
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.player.sanitizePlaybackHeaders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** What a dead link rules out besides itself. */
enum class DeadLinkScope { FILE, TORRENT, SERVICE }

private const val MINUTE_MS = 60_000L
private const val HOUR_MS = 60 * MINUTE_MS
private const val DAY_MS = 24 * HOUR_MS

/** Why a link plays a status clip instead of the video, and how long to leave it alone for that. */
enum class DeadLinkReason(val scope: DeadLinkScope, val blockMs: Long) {
    DOWNLOADING(DeadLinkScope.FILE, 30 * MINUTE_MS),
    FAILED(DeadLinkScope.FILE, DAY_MS),
    ARCHIVE(DeadLinkScope.TORRENT, 7 * DAY_MS),
    TOO_BIG(DeadLinkScope.TORRENT, 7 * DAY_MS),
    REMOVED(DeadLinkScope.TORRENT, 7 * DAY_MS),

    /** The account's problem, not the release's. */
    ACCOUNT(DeadLinkScope.SERVICE, 10 * MINUTE_MS),
}

/** A Torrentio-style link that asks a debrid service for the file when it is opened. */
internal data class DebridResolveLink(
    val host: String,
    val service: String,
    val infoHash: String,
    val file: String,
) {
    val torrentKey: String get() = "$service:$infoHash"
    val fileKey: String get() = "$service:$infoHash:$file"
}

private val debridServices = setOf(
    "realdebrid", "premiumize", "alldebrid", "debridlink", "easydebrid", "offcloud", "torbox", "putio",
)

/** `/resolve/{service}/{api key}/{hash}/{entry}/{index}[/{filename}]`, on any host. */
private val resolveUrlRegex =
    Regex("^https?://([^/?#]+)(?:/[^?#]*?)?/resolve/([a-z]+)/[^/]+/([^/]+)/([^/]+)/([^/?#]+)", RegexOption.IGNORE_CASE)

internal fun StreamItem.debridResolveLink(): DebridResolveLink? {
    val url = playableDirectUrl ?: return null
    val (host, service, hash, entry, index) = resolveUrlRegex.find(url)?.destructured ?: return null
    if (service.lowercase() !in debridServices) return null
    return DebridResolveLink(
        host = host.lowercase(),
        service = service.lowercase(),
        infoHash = hash.lowercase(),
        file = if (index.all { it.isDigit() }) index else entry,
    )
}

private val statusClipRegex = Regex("^(?:https?://([^/?#]+))?/(?:[^?#]*/)?videos/([a-z_]+?)(?:_v\\d+)?\\.mp4(?:[?#].*)?$", RegexOption.IGNORE_CASE)

private val statusClips = mapOf(
    "downloading" to DeadLinkReason.DOWNLOADING,
    "download_failed" to DeadLinkReason.FAILED,
    "failed_opening" to DeadLinkReason.FAILED,
    "failed_unexpected" to DeadLinkReason.FAILED,
    "failed_rar" to DeadLinkReason.ARCHIVE,
    "failed_too_big" to DeadLinkReason.TOO_BIG,
    "failed_infringement" to DeadLinkReason.REMOVED,
    "failed_unavailable" to DeadLinkReason.REMOVED,
    "failed_access" to DeadLinkReason.ACCOUNT,
    "blocked_access" to DeadLinkReason.ACCOUNT,
    "limits_exceeded" to DeadLinkReason.ACCOUNT,
)

/** Why [location], where a link redirects to, is a status clip; null when it is the video. */
internal fun DebridResolveLink.deadLinkReason(location: String): DeadLinkReason? {
    val (clipHost, clip) = statusClipRegex.find(location.trim())?.destructured ?: return null
    statusClips[clip.lowercase()]?.let { return it }
    // A clip added since: the addon only serves its own clips from there, never a video.
    return DeadLinkReason.FAILED.takeIf { clipHost.isEmpty() || clipHost.equals(host, ignoreCase = true) }
}

/**
 * Finds out whether a debrid link plays, by asking where it redirects to and nothing more. Only
 * links about to play are asked for: asking makes the debrid service add the torrent.
 */
internal class StreamLinkProbe(
    private val head: suspend (url: String, headers: Map<String, String>) -> RawHttpResponse = { url, headers ->
        httpRequestRaw(method = "HEAD", url = url, headers = headers, body = "", followRedirects = false)
    },
    private val record: (StreamItem, DeadLinkReason) -> Unit = StreamBlocklistRepository::record,
    private val timeoutMs: Long = 12_000L,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
) {
    /** Why [stream] cannot play, blocking it from now on, or null when it plays or nothing is known. */
    suspend fun deadReason(stream: StreamItem): DeadLinkReason? {
        val link = stream.debridResolveLink() ?: return null
        val url = stream.playableDirectUrl ?: return null
        val headers = sanitizePlaybackHeaders(stream.behaviorHints.proxyHeaders?.request)
        // On a scope of its own: the request blocks its thread, and would hold up the timeout.
        val request = scope.async { runCatching { head(url, headers) }.getOrNull() }
        val response = withTimeoutOrNull(timeoutMs) { request.await() }
        val location = response?.takeIf { it.status in 300..399 }?.headers?.get("location") ?: return null
        val reason = link.deadLinkReason(location) ?: return null
        log.i { "Dead link from ${stream.addonName}: $reason on ${link.service}" }
        record(stream, reason)
        return reason
    }

    companion object {
        private val log = Logger.withTag("StreamLinkProbe")
        val Default = StreamLinkProbe()
    }
}
