package com.nuvio.app.features.streams

import co.touchlab.kermit.Logger
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.httpGetText
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import com.nuvio.app.isDesktop
import kotlinx.coroutines.CancellationException

/**
 * Makes streams that only carry a YouTube id ([StreamItem.ytId]) playable.
 *
 * With in-app YouTube stream playback the video is resolved on the device to a URL the
 * player can open. Without it, the stream becomes an external link to the
 * video's watch page. With [playInEmbeddedPlayer] (desktop) the stream gets the watch
 * page URL, which the desktop player plays in YouTube's embedded player, unless it asks for
 * [YouTubePlayerChoice.BUILT_IN], which plays the same extracted source as a trailer.
 */
class YouTubeStreamResolver(
    private val inAppPlaybackEnabled: Boolean,
    private val playInEmbeddedPlayer: Boolean = false,
    /** Turns the resolved HLS master playlist URL into the URL handed to the player. */
    private val toPlayerUrl: suspend (String) -> String = { it },
    /** The video and audio URLs the trailer player uses. */
    private val extractTrailerSource: suspend (String) -> TrailerPlaybackSource? = { null },
    private val extractSingleUrl: suspend (String) -> String?,
) {
    /**
     * Returns [stream] unchanged when it doesn't need resolving, a copy that can
     * be played when it does, or null when the video couldn't be resolved.
     */
    suspend fun resolve(stream: StreamItem): StreamItem? {
        val videoId = stream.youTubeIdToResolve ?: return stream
        val watchUrl = watchUrl(videoId)
        if (!inAppPlaybackEnabled) return stream.copy(externalUrl = watchUrl)
        if (playInEmbeddedPlayer) {
            if (stream.youTubePlayer != YouTubePlayerChoice.BUILT_IN) return stream.copy(url = watchUrl)
            return stream.copy(url = extractTrailerSource(watchUrl)?.toMpvUrl() ?: return null)
        }
        return stream.copy(url = extractPlayerUrl(watchUrl) ?: return null)
    }

    /** Resolves [watchUrl] on the device to a URL the player can open, or null when that fails. */
    suspend fun extractPlayerUrl(watchUrl: String): String? {
        val url = extractSingleUrl(watchUrl)?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return toPlayerUrl(url)
    }

    companion object {
        val Default: YouTubeStreamResolver by lazy {
            YouTubeStreamResolver(
                inAppPlaybackEnabled = AppFeaturePolicy.youTubeTrailerPlaybackEnabled,
                // Streams YouTube serves outside its own player stall after a few seconds, so
                // desktop plays them in the embedded player and extracts only as a fallback.
                playInEmbeddedPlayer = isDesktop,
                toPlayerUrl = { masterUrl -> if (isDesktop) mpvSingleVariantUrl(masterUrl) else masterUrl },
                extractTrailerSource = { url -> TrailerPlaybackResolver.resolveFromYouTubeUrl(url) },
                extractSingleUrl = { url -> TrailerPlaybackResolver.resolveSingleUrlFromYouTubeUrl(url) },
            )
        }

        /**
         * Desktop plays through mpv, which is slow to start on YouTube's master playlist; give it
         * one variant and its audio instead. Falls back to the master playlist on any failure.
         */
        private suspend fun mpvSingleVariantUrl(masterUrl: String): String {
            val selection = try {
                YouTubeHlsMaster.select(httpGetText(masterUrl))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Logger.withTag("YouTubeStream").w(error) { "Reading the HLS master playlist failed" }
                null
            }
            return selection?.let(YouTubeHlsMaster::mpvEdlUrl) ?: masterUrl
        }

        private fun TrailerPlaybackSource.toMpvUrl(): String {
            val audio = audioUrl?.takeIf { it.isNotBlank() && it != videoUrl } ?: return videoUrl
            return YouTubeHlsMaster.mpvEdlUrl(YouTubeHlsMaster.Selection(videoUrl = videoUrl, audioUrl = audio))
        }

        fun watchUrl(videoId: String): String = "https://www.youtube.com/watch?v=$videoId"

        private val videoIdPattern = Regex(
            "^https?://(?:(?:www|m)\\.)?(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|embed/|shorts/|live/)|youtu\\.be/)" +
                "([A-Za-z0-9_-]{11})(?:[?&#/].*)?$",
            RegexOption.IGNORE_CASE,
        )

        /** The video id of a YouTube watch, embed, shorts or youtu.be URL, or null for any other URL. */
        fun videoIdFromUrl(url: String): String? = videoIdPattern.matchEntire(url.trim())?.groupValues?.get(1)
    }
}

/**
 * Lists every YouTube-only stream once per [YouTubePlayerChoice], so either player can be picked.
 * Only desktop has both players; elsewhere the list is returned as it is.
 */
internal fun List<StreamItem>.splitByYouTubePlayer(enabled: Boolean = isDesktop): List<StreamItem> {
    if (!enabled) return this
    return flatMap { stream ->
        if (stream.youTubeIdToResolve == null || stream.youTubePlayer != null) return@flatMap listOf(stream)
        YouTubePlayerChoice.entries.map { player ->
            stream.copy(name = "${stream.streamLabel} - ${player.label}", youTubePlayer = player)
        }
    }
}
