package com.example.app.data

/**
 * Files on the device's own disk, in the app's cache area — where [AttachmentCache] keeps the bytes
 * when the platform has a disk to offer (Android, iOS, desktop). Small pieces, one file per key:
 * the cache writes a download as a run of ~512 KB chunks, so nothing here ever holds a whole video
 * and the same three calls work on every target.
 *
 * Not a database and not durable: the OS may empty a cache directory when storage runs short, and
 * a missing or short chunk is simply a miss for the cache (the file is fetched again on open).
 * [supported] is false where there is no disk (the browser build); the cache then keeps its bytes
 * in [LocalCache] as before, with its smaller ceiling.
 */
expect object BlobStore {
    val supported: Boolean
    fun put(key: String, bytes: ByteArray): Boolean
    fun get(key: String): ByteArray?
    fun remove(key: String)
}
