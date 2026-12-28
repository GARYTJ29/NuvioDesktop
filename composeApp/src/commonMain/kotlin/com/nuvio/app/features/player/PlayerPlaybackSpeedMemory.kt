package com.nuvio.app.features.player

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.abs

internal const val REMEMBERED_PLAYBACK_SPEED_LIMIT = 20

@Serializable
internal data class RememberedPlaybackSpeed(val contentId: String, val speed: Float)

/** Playback speed per series or movie, for the [REMEMBERED_PLAYBACK_SPEED_LIMIT] most recently watched ones. */
internal object PlayerPlaybackSpeedMemory {
    private val json = Json { ignoreUnknownKeys = true }

    /** Returns the remembered speed and marks [contentId] as the most recently used. */
    fun recall(contentId: String): Float? {
        val entries = load()
        val entry = entries.firstOrNull { it.contentId == contentId } ?: return null
        if (entries.first() != entry) save(listOf(entry) + (entries - entry))
        return entry.speed
    }

    /** Normal speed needs no entry, so choosing it frees the slot. */
    fun remember(contentId: String, speed: Float) {
        if (contentId.isBlank()) return
        val others = load().filterNot { it.contentId == contentId }
        val isNormalSpeed = abs(speed - 1f) < 0.01f
        save(if (isNormalSpeed) others else listOf(RememberedPlaybackSpeed(contentId, speed)) + others)
    }

    private fun load(): List<RememberedPlaybackSpeed> =
        PlayerTrackPreferenceStorage.loadPlaybackSpeeds()
            ?.let { runCatching { json.decodeFromString<List<RememberedPlaybackSpeed>>(it) }.getOrNull() }
            .orEmpty()

    private fun save(entries: List<RememberedPlaybackSpeed>) =
        PlayerTrackPreferenceStorage.savePlaybackSpeeds(
            json.encodeToString(entries.take(REMEMBERED_PLAYBACK_SPEED_LIMIT)),
        )
}

/** A watch party sets the speed for everyone, so it is never remembered as the user's own. */
internal fun PlayerScreenRuntime.rememberPlaybackSpeed(speed: Float) {
    if (isPartySynced) return
    PlayerPlaybackSpeedMemory.remember(parentMetaId, speed)
}

internal fun PlayerScreenRuntime.restoreRememberedPlaybackSpeed() {
    val controller = playerController ?: return
    if (isPartySynced || speedBoostRestoreSpeed != null) return
    controller.setPlaybackSpeed(PlayerPlaybackSpeedMemory.recall(parentMetaId) ?: 1f)
}
