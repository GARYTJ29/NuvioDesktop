package com.nuvio.app.features.streams

import com.nuvio.app.core.storage.DesktopStorage

internal actual object StreamBlocklistStorage {
    private const val blocklistKey = "blocked_streams"
    private val store = DesktopStorage.store("nuvio_stream_blocklist")

    actual fun load(): String? = store.getString(blocklistKey)

    actual fun save(value: String) {
        store.putString(blocklistKey, value)
    }
}
