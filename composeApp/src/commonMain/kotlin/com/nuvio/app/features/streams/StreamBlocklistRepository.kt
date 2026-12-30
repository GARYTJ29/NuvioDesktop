package com.nuvio.app.features.streams

import com.nuvio.app.features.player.playerSourceIdentityKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.serialization.json.Json

/** The sources known not to play, and until when. */
internal class StreamBlocklist(
    private val load: () -> String?,
    private val save: (String) -> Unit,
    private val now: () -> Long,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val _entries by lazy { MutableStateFlow(decode(load())) }

    /** When each block ends, in epoch milliseconds, by its key. No key holds a debrid API key. */
    val entries: StateFlow<Map<String, Long>> get() = _entries.asStateFlow()

    /** Debrid services whose account cannot play now. Kept in memory only: a restart tries them again. */
    private val pausedServices = MutableStateFlow<Map<String, Long>>(emptyMap())

    fun isBlocked(stream: StreamItem): Boolean {
        val blocked = _entries.value
        val paused = pausedServices.value
        if (blocked.isEmpty() && paused.isEmpty()) return false
        val time = now()
        fun Map<String, Long>.holds(key: String) = (this[key] ?: 0L) > time
        val link = stream.debridResolveLink()
            ?: return stream.sourceKey()?.let { blocked.holds(it) } == true
        return paused.holds(link.service) || blocked.holds(link.fileKey) || blocked.holds(link.torrentKey)
    }

    fun record(stream: StreamItem, reason: DeadLinkReason) {
        val until = now() + reason.blockMs
        val link = stream.debridResolveLink()
        val key = when {
            link == null -> stream.sourceKey() ?: return
            reason.scope == DeadLinkScope.SERVICE -> {
                pausedServices.updateAndGet { it + (link.service to until) }
                return
            }
            reason.scope == DeadLinkScope.TORRENT -> link.torrentKey
            else -> link.fileKey
        }
        val time = now()
        val updated = _entries.updateAndGet { current -> current.filterValues { it > time } + (key to until) }
        save(json.encodeToString(updated))
    }

    fun clear() {
        pausedServices.value = emptyMap()
        _entries.value = emptyMap()
        save(json.encodeToString(emptyMap<String, Long>()))
    }

    private fun decode(stored: String?): Map<String, Long> {
        if (stored.isNullOrBlank()) return emptyMap()
        val time = now()
        return runCatching { json.decodeFromString<Map<String, Long>>(stored) }
            .getOrDefault(emptyMap())
            .filterValues { it > time }
    }

    /** Hashed, because an addon's own link may carry credentials. */
    private fun StreamItem.sourceKey(): String? =
        playerSourceIdentityKey()?.let { key ->
            "source:" + key.fold(0L) { hash, char -> hash * 31 + char.code }.toULong()
        }
}

internal object StreamBlocklistRepository {
    private val blocklist = StreamBlocklist(
        load = StreamBlocklistStorage::load,
        save = StreamBlocklistStorage::save,
        now = ::epochMs,
    )

    val entries: StateFlow<Map<String, Long>> get() = blocklist.entries

    fun isBlocked(stream: StreamItem): Boolean = blocklist.isBlocked(stream)

    fun record(stream: StreamItem, reason: DeadLinkReason) = blocklist.record(stream, reason)

    fun clear() = blocklist.clear()
}
