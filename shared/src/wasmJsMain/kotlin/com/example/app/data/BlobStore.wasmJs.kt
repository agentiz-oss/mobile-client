package com.example.app.data

/** A browser has no disk to offer; [AttachmentCache] falls back to [LocalCache]. */
actual object BlobStore {
    actual val supported: Boolean = false
    actual fun put(key: String, bytes: ByteArray): Boolean = false
    actual fun get(key: String): ByteArray? = null
    actual fun remove(key: String) {}
}
