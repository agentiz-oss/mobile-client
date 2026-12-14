package com.example.app.data

import java.io.File

/** `~/.agentiz/cache/blobs/<key>`, next to the desktop [LocalCache]. */
actual object BlobStore {
    private val dir: File by lazy { File(System.getProperty("user.home"), ".agentiz/cache/blobs").also { it.mkdirs() } }

    actual val supported: Boolean = true

    private fun file(key: String) = File(dir, key.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }.joinToString(""))

    actual fun put(key: String, bytes: ByteArray): Boolean = try {
        file(key).writeBytes(bytes)
        true
    } catch (_: Throwable) {
        false
    }

    actual fun get(key: String): ByteArray? = try {
        file(key).takeIf { it.isFile }?.readBytes()
    } catch (_: Throwable) {
        null
    }

    actual fun remove(key: String) {
        runCatching { file(key).delete() }
    }
}
