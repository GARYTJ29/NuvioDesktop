package com.nuvio.app.features.playlist

import android.content.Context
import android.content.SharedPreferences
import com.nuvio.app.core.storage.ProfileScopedKey

internal actual object PlaylistStorage {
    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences("nuvio_playlist", Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(ProfileScopedKey.of("playlist_payload"), null)

    actual fun save(payload: String) {
        preferences?.edit()?.putString(ProfileScopedKey.of("playlist_payload"), payload)?.apply()
    }
}
