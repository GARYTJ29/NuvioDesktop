package com.nuvio.app.features.playlist

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object PlaylistStorage {
    private val store = DesktopStorage.store("nuvio_playlist")

    actual fun load(): String? = store.getString(ProfileScopedKey.of("playlist_payload"))

    actual fun save(payload: String) {
        store.putString(ProfileScopedKey.of("playlist_payload"), payload)
    }
}
