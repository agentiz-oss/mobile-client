package com.example.app.data

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.writeToFile
import platform.posix.memcpy

/** `Library/Caches/attachments/<key>` — the system may purge it under storage pressure, which the cache tolerates. */
@OptIn(ExperimentalForeignApi::class)
actual object BlobStore {
    private val dir: String? by lazy {
        val base = NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String
        base?.let { "$it/attachments" }?.also {
            NSFileManager.defaultManager.createDirectoryAtPath(it, withIntermediateDirectories = true, attributes = null, error = null)
        }
    }

    actual val supported: Boolean get() = dir != null

    private fun path(key: String): String? =
        dir?.let { "$it/" + key.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }.joinToString("") }

    actual fun put(key: String, bytes: ByteArray): Boolean {
        val target = path(key) ?: return false
        val data = if (bytes.isEmpty()) NSData() else bytes.usePinned { NSData.create(bytes = it.addressOf(0), length = bytes.size.toULong()) }
        return data.writeToFile(target, atomically = true)
    }

    actual fun get(key: String): ByteArray? {
        val source = path(key) ?: return null
        val data = NSData.dataWithContentsOfFile(source) ?: return null
        val size = data.length.toInt()
        val out = ByteArray(size)
        if (size > 0) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return out
    }

    actual fun remove(key: String) {
        path(key)?.let { NSFileManager.defaultManager.removeItemAtPath(it, error = null) }
    }
}
