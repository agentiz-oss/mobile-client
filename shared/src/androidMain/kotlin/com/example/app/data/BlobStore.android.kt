package com.example.app.data

import android.content.Context
import java.io.File

/** `cacheDir/attachments/<key>`. Needs [init] (done by [initLocalCache]); without it nothing is stored. */
actual object BlobStore {
    private var dir: File? = null

    fun init(context: Context) {
        dir = File(context.applicationContext.cacheDir, "attachments").also { it.mkdirs() }
    }

    actual val supported: Boolean get() = dir != null

    private fun file(key: String): File? = dir?.let { File(it, key.map { c -> if (c.isLetterOrDigit() || c == '-' || c == '_') c else '_' }.joinToString("")) }

    actual fun put(key: String, bytes: ByteArray): Boolean = try {
        file(key)?.writeBytes(bytes) != null
    } catch (_: Throwable) {
        false
    }

    actual fun get(key: String): ByteArray? = try {
        file(key)?.takeIf { it.isFile }?.readBytes()
    } catch (_: Throwable) {
        null
    }

    actual fun remove(key: String) {
        runCatching { file(key)?.delete() }
    }
}
