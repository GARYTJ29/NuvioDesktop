package com.nuvio.app.features.playlist

import com.nuvio.app.features.details.MetaDetails
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.details.seriesPrimaryAction
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tvevening.TvEveningPlan
import com.nuvio.app.features.watched.WatchedRepository
import com.nuvio.app.features.watched.releasedPlayableEpisodes
import com.nuvio.app.features.watchprogress.ContinueWatchingPreferencesRepository
import com.nuvio.app.features.watchprogress.CurrentDateProvider
import com.nuvio.app.features.watchprogress.WatchProgressEntry
import com.nuvio.app.features.watchprogress.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

internal sealed interface PlaylistAddResult {
    data class Added(val entry: PlaylistEntry) : PlaylistAddResult
    data class Removed(val entry: PlaylistEntry) : PlaylistAddResult
    data object NothingLeft : PlaylistAddResult
    data object Failed : PlaylistAddResult
}

/** The user's own playlists, kept per profile on this device only. Used from the UI thread only. */
internal object PlaylistRepository {
    private val json = Json { ignoreUnknownKeys = true }
    private val _playlists = MutableStateFlow<List<Playlist>>(emptyList())
    val playlists: StateFlow<List<Playlist>> = _playlists.asStateFlow()
    private var loadedProfileId: Int? = null

    fun ensureLoaded() {
        if (loadedProfileId != ProfileRepository.activeProfileId) onProfileChanged()
    }

    fun onProfileChanged() {
        loadedProfileId = ProfileRepository.activeProfileId
        _playlists.value = PlaylistStorage.load()?.let { decodePlaylists(json, it) }.orEmpty()
    }

    fun clearLocalState() {
        loadedProfileId = null
        _playlists.value = emptyList()
    }

    fun rename(playlistId: Int, name: String) = change(playlistId) { it.copy(name = name) }

    fun delete(playlistId: Int) = update(_playlists.value.filterNot { it.id == playlistId })

    fun remove(playlistId: Int, key: String) =
        change(playlistId) { playlist -> playlist.copy(entries = playlist.entries.filterNot { it.key == key }) }

    fun move(playlistId: Int, fromKey: Any, toKey: Any) =
        change(playlistId) { it.copy(entries = it.entries.moved(fromKey, toKey) ?: it.entries) }

    /**
     * Puts [target] in the playlist [playlistId], or in a new one called [newName] when it is null.
     * A title already in the playlist is taken out instead.
     */
    suspend fun addOrRemove(target: PlaylistTarget, playlistId: Int?, newName: String): PlaylistAddResult {
        ensureLoaded()
        val profileId = ProfileRepository.activeProfileId
        val entry = when (target) {
            is PlaylistTarget.Title -> {
                if (playlistId != null && target.entry.key in keysOf(playlistId)) {
                    remove(playlistId, target.entry.key)
                    return PlaylistAddResult.Removed(target.entry)
                }
                target.entry
            }
            is PlaylistTarget.NextEpisode -> {
                val meta = fetchMeta(target.show)
                if (meta == null || ProfileRepository.activeProfileId != profileId) return PlaylistAddResult.Failed
                nextEntry(target.show, meta, keysOf(playlistId)) ?: return PlaylistAddResult.NothingLeft
            }
        }
        if (playlistId == null) {
            val id = (_playlists.value.maxOfOrNull { it.id } ?: 0) + 1
            update(_playlists.value + Playlist(id, newName, listOf(entry)))
        } else {
            change(playlistId) { it.copy(entries = it.entries + entry) }
        }
        return PlaylistAddResult.Added(entry)
    }

    private fun keysOf(playlistId: Int?): Set<String> =
        _playlists.value.firstOrNull { it.id == playlistId }?.entries.orEmpty().mapTo(mutableSetOf()) { it.key }

    private suspend fun fetchMeta(show: MetaPreview): MetaDetails? = try {
        MetaDetailsRepository.fetch(type = show.type, id = show.id)
    } catch (error: CancellationException) {
        throw error
    } catch (_: Exception) {
        null
    }

    /** The episode of [show] to watch next that is not in [keys], or the title itself when it has no episodes. */
    private fun nextEntry(show: MetaPreview, meta: MetaDetails, keys: Set<String>): PlaylistEntry? {
        val today = CurrentDateProvider.todayIsoDate()
        return if (meta.videos.none { it.season != null || it.episode != null }) {
            show.toPlaylistEntry().takeIf { it.key !in keys }
        } else {
            WatchedRepository.ensureLoaded()
            WatchProgressRepository.ensureLoaded()
            ContinueWatchingPreferencesRepository.ensureLoaded()
            val watched = WatchedRepository.uiState.value
            val action = meta.seriesPrimaryAction(
                entries = WatchProgressRepository.uiState.value.entries,
                watchedItems = watched.items,
                todayIsoDate = today,
                preferFurthestEpisode = ContinueWatchingPreferencesRepository.uiState.value.upNextFromFurthestEpisode,
                watchedKeys = watched.watchedKeys,
                allowRewatch = true,
            )
            val released = meta.releasedPlayableEpisodes(today)
            val episodes = released.filter { (it.season ?: 1) > 0 }.ifEmpty { released }
            nextPlaylistEpisode(
                contentId = meta.id,
                episodes = episodes,
                nextUpIndex = episodes.indexOfFirst {
                    it.season == action?.seasonNumber && it.episode == action?.episodeNumber
                },
                playlistKeys = keys,
            )?.let(meta::toPlaylistEntry)
        }
    }

    fun playbackPlan(playlistId: Int, startKey: String): TvEveningPlan {
        ensureLoaded()
        WatchProgressRepository.ensureLoaded()
        return _playlists.value.firstOrNull { it.id == playlistId }?.entries.orEmpty()
            .toPlaybackPlan(startKey, ::progressOf)
    }

    fun isWatched(entry: PlaylistEntry): Boolean =
        WatchedRepository.isWatched(entry.contentId, entry.contentType, entry.season, entry.episode) ||
            progressOf(entry)?.isEffectivelyCompleted == true

    private fun progressOf(entry: PlaylistEntry): WatchProgressEntry? =
        WatchProgressRepository.uiState.value.progressForVideo(
            videoId = entry.videoId,
            parentMetaId = entry.contentId,
            seasonNumber = entry.season,
            episodeNumber = entry.episode,
        )

    private fun change(playlistId: Int, transform: (Playlist) -> Playlist) =
        update(_playlists.value.map { if (it.id == playlistId) transform(it) else it })

    private fun update(playlists: List<Playlist>) {
        if (playlists == _playlists.value) return
        _playlists.value = playlists
        PlaylistStorage.save(json.encodeToString(playlists))
    }
}

/** Saves to the active profile on this device. */
internal expect object PlaylistStorage {
    fun load(): String?
    fun save(payload: String)
}
