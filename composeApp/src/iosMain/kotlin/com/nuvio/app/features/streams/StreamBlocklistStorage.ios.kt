package com.nuvio.app.features.streams

import platform.Foundation.NSUserDefaults

actual object StreamBlocklistStorage {
    private const val blocklistKey = "nuvio_stream_blocklist"

    actual fun load(): String? = NSUserDefaults.standardUserDefaults.stringForKey(blocklistKey)

    actual fun save(value: String) {
        NSUserDefaults.standardUserDefaults.setObject(value, forKey = blocklistKey)
    }
}
