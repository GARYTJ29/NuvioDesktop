package com.nuvio.app.features.streams

/** Dead links are the same for every profile, so this is not kept per profile. */
internal expect object StreamBlocklistStorage {
    fun load(): String?
    fun save(value: String)
}
