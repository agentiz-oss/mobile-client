package com.example.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** One file named by a silent `type=prefetch` push (`files` is a JSON array of these). */
@Serializable
data class PrefetchFile(val id: String, val size: Long = 0, val sha256: String? = null, val mime: String? = null)

/**
 * What the app does with a prefetch hint: fetch the named files into [AttachmentCache], one at a
 * time, skipping what is already there or too big, and never failing loudly — a hint is an
 * optimisation, the viewer still downloads on open.
 *
 * Shared by both platforms; the platform part is only *when* this may run (Android: from a
 * WorkManager job, iOS: from the background-fetch window of a content-available push).
 */
object AttachmentPrefetch {
    private val json = Json { ignoreUnknownKeys = true }

    fun parseFiles(raw: String?): List<PrefetchFile> =
        raw?.let { runCatching { json.decodeFromString(ListSerializer(PrefetchFile.serializer()), it) }.getOrNull() }.orEmpty()

    /** Number of files newly cached. */
    suspend fun run(
        taskId: String,
        files: List<PrefetchFile>,
        download: suspend (taskId: String, attachmentId: String) -> ByteArray,
    ): Int {
        var fetched = 0
        for (file in files) {
            if (file.id.isBlank() || AttachmentCache.has(file.id)) continue
            if (file.size > AttachmentCache.MAX_FILE_BYTES) continue
            val bytes = try {
                download(taskId, file.id)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                continue
            }
            if (AttachmentCache.put(taskId, file.id, bytes)) fetched++
        }
        return fetched
    }
}
