package com.nuvio.app.features.playlist

import com.nuvio.app.features.cloud.CloudLibraryContentType
import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaVideo
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.tvevening.TvEveningEpisode
import com.nuvio.app.features.tvevening.TvEveningPlan
import com.nuvio.app.features.tvevening.minutesLeft
import com.nuvio.app.features.watched.episodePlaybackId
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A playlist the user made. A blank [name] shows as the default name in the app's language. */
@Serializable
data class Playlist(
    val id: Int,
    val name: String,
    val entries: List<PlaylistEntry>,
)

/** What is being added: a title as it is, or a show's next episode, which depends on the playlist. */
sealed interface PlaylistTarget {
    data class Title(val entry: PlaylistEntry) : PlaylistTarget
    data class NextEpisode(val show: MetaPreview) : PlaylistTarget
}

/** [base], or [base] with the first number that no playlist uses yet. */
internal fun defaultPlaylistName(base: String, taken: Collection<String>): String =
    generateSequence(1) { it + 1 }
        .map { if (it == 1) base else "$base $it" }
        .first { name -> taken.none { it.equals(name, ignoreCase = true) } }

/** Reads saved playlists, including the single unnamed list saved before there could be several. */
internal fun decodePlaylists(json: Json, payload: String): List<Playlist> =
    runCatching { json.decodeFromString<List<Playlist>>(payload) }.getOrNull()
        ?: runCatching { json.decodeFromString<List<PlaylistEntry>>(payload) }.getOrNull()
            ?.let { listOf(Playlist(id = 1, name = "", entries = it)) }
        ?: emptyList()

/** A movie or a single episode in a playlist. */
@Serializable
data class PlaylistEntry(
    val contentId: String,
    val contentType: String,
    val videoId: String,
    val title: String,
    val season: Int? = null,
    val episode: Int? = null,
    val episodeTitle: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val thumbnail: String? = null,
    val description: String? = null,
) {
    val key: String get() = playlistKey(contentId, season, episode)
}

internal fun playlistKey(contentId: String, season: Int?, episode: Int?): String =
    "$contentId:${season ?: -1}:${episode ?: -1}"

internal fun MetaPreview.toPlaylistEntry() = PlaylistEntry(
    contentId = id,
    contentType = type,
    videoId = id,
    title = name,
    poster = poster,
    background = banner,
    logo = logo,
    description = description,
)

internal fun MetaDetails.toPlaylistEntry(video: MetaVideo) = PlaylistEntry(
    contentId = id,
    contentType = type,
    videoId = video.id.ifBlank { episodePlaybackId(video) },
    title = name,
    season = video.season,
    episode = video.episode,
    episodeTitle = video.title,
    poster = poster,
    background = background,
    logo = logo,
    thumbnail = video.thumbnail,
    description = video.overview,
)

/** Null for cloud files, which do not play through the stream screen. */
internal fun ContinueWatchingItem.toPlaylistEntry(): PlaylistEntry? {
    if (parentMetaType.equals(CloudLibraryContentType, ignoreCase = true)) return null
    return PlaylistEntry(
        contentId = parentMetaId,
        contentType = parentMetaType,
        videoId = videoId,
        title = title,
        season = seasonNumber,
        episode = episodeNumber,
        episodeTitle = episodeTitle,
        poster = poster,
        background = background,
        logo = logo,
        thumbnail = episodeThumbnail,
        description = pauseDescription,
    )
}

/**
 * The episode that adding a show puts in the playlist: the one at [nextUpIndex] in [episodes], or the
 * first after it not in the playlist yet, so adding a show again queues its following episode.
 */
internal fun nextPlaylistEpisode(
    contentId: String,
    episodes: List<MetaVideo>,
    nextUpIndex: Int,
    playlistKeys: Set<String>,
): MetaVideo? = episodes
    .drop(nextUpIndex.coerceAtLeast(0))
    .firstOrNull { playlistKey(contentId, it.season, it.episode) !in playlistKeys }

internal fun List<PlaylistEntry>.moved(fromKey: Any, toKey: Any): List<PlaylistEntry>? {
    val from = indexOfFirst { it.key == fromKey }
    val to = indexOfFirst { it.key == toKey }
    if (from < 0 || to < 0 || from == to) return null
    return toMutableList().apply { add(to, removeAt(from)) }
}

/** Plays the playlist from [startKey] to its end, each entry from where the user left it. */
internal fun List<PlaylistEntry>.toPlaybackPlan(
    startKey: String,
    progress: (PlaylistEntry) -> WatchProgressEntry?,
): TvEveningPlan = TvEveningPlan(
    episodes = dropWhile { it.key != startKey }.map { entry ->
        val item = entry.toContinueWatchingItem(progress(entry)?.takeUnless { it.isEffectivelyCompleted })
        TvEveningEpisode(item, item.minutesLeft(null))
    },
)

private fun PlaylistEntry.toContinueWatchingItem(progress: WatchProgressEntry?) = ContinueWatchingItem(
    parentMetaId = contentId,
    parentMetaType = contentType,
    videoId = videoId,
    title = title,
    subtitle = "",
    imageUrl = thumbnail ?: background ?: poster,
    logo = logo,
    poster = poster,
    background = background,
    seasonNumber = season,
    episodeNumber = episode,
    episodeTitle = episodeTitle,
    episodeThumbnail = thumbnail,
    pauseDescription = description,
    isNextUp = progress == null,
    resumePositionMs = progress?.lastPositionMs ?: 0L,
    resumeProgressFraction = progress
        ?.takeIf { it.durationMs <= 0L }
        ?.progressPercent?.let { (it / 100f).coerceIn(0f, 1f) },
    durationMs = progress?.durationMs ?: 0L,
    progressFraction = progress?.progressFraction ?: 0f,
)
