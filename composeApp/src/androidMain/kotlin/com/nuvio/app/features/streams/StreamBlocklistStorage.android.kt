package com.nuvio.app.features.streams

import android.content.Context
import android.content.SharedPreferences

actual object StreamBlocklistStorage {
    private const val preferencesName = "nuvio_stream_blocklist"
    private const val blocklistKey = "blocked_streams"

    private var preferences: SharedPreferences? = null

    fun initialize(context: Context) {
        preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    }

    actual fun load(): String? = preferences?.getString(blocklistKey, null)

    actual fun save(value: String) {
        preferences?.edit()?.putString(blocklistKey, value)?.apply()
    }
}
