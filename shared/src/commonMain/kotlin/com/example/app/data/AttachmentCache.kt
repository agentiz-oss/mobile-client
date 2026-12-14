package com.example.app.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.time.Clock

/** One cached attachment. The bytes live in [LocalCache] blobs; this is only the index row. */
@Serializable
data class CachedAttachment(
    val attachmentId: String,
    val taskId: String,
    val size: Long,
    val cachedAt: Long,
    /** First time a person opened it from the cache; the short retention clock starts here. 0 = never. */
    val viewedAt: Long = 0,
)

/**
 * Files a push told the phone about, kept so opening a task's attachment does not wait for the
 * network (guide `docs/guides/mobile-prefetch.md` in the server repository).
 *
 * Not a source of truth — a miss is normal and the viewer then downloads as it always did. What
 * keeps it small is one rule set, applied by [sweep] on every write and every app start:
 * a file somebody has opened is dropped after [VIEWED_KEEP_DAYS] day, one nobody opened after
 * [UNVIEWED_KEEP_DAYS] days, and beyond [MAX_FILES] files or [MAX_BYTES] bytes the oldest go first.
 *
 * Blobs are base64 chunks in [LocalCache], the same trick the upload queue uses: it needs no
 * per-platform file code. That is also why a file over [MAX_FILE_BYTES] is not prefetched at all —
 * base64 in a key/value row stops being reasonable well before the server's own limit.
 */
object AttachmentCache {
    const val MAX_FILES = 100
    const val MAX_FILE_BYTES = 25L * 1024 * 1024
    const val MAX_BYTES = 150L * 1024 * 1024
    const val VIEWED_KEEP_DAYS = 1
    const val UNVIEWED_KEEP_DAYS = 7
    private const val CHUNK = 512 * 1024
    private const val INDEX_KEY = "attachment-cache:index"
    private const val DAY_MS = 24L * 3600 * 1000
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(CachedAttachment.serializer())

    private fun now() = Clock.System.now().toEpochMilliseconds()
    private fun blobKey(id: String, index: Int) = "attachment-cache:blob:$id:$index"

    private fun readIndex(): List<CachedAttachment> =
        LocalCache.get(INDEX_KEY)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    private fun writeIndex(rows: List<CachedAttachment>) = LocalCache.put(INDEX_KEY, json.encodeToString(serializer, rows))

    fun has(attachmentId: String): Boolean = readIndex().any { it.attachmentId == attachmentId }

    fun entries(): List<CachedAttachment> = readIndex()

    fun totalBytes(): Long = readIndex().sumOf { it.size }

    /** Stores [bytes]; false when the file is over the per-file limit (nothing is written then). */
    fun put(taskId: String, attachmentId: String, bytes: ByteArray, at: Long = now()): Boolean {
        if (bytes.isEmpty() || bytes.size > MAX_FILE_BYTES) return false
        remove(attachmentId)
        var index = 0
        var from = 0
        while (from < bytes.size) {
            val to = minOf(from + CHUNK, bytes.size)
            LocalCache.put(blobKey(attachmentId, index++), Base64.encode(bytes.copyOfRange(from, to)))
            from = to
        }
        writeIndex(readIndex() + CachedAttachment(attachmentId, taskId, bytes.size.toLong(), at))
        sweep(at)
        return true
    }

    /** The cached bytes, or null on a miss or a damaged entry (which is then forgotten). Marks it viewed. */
    fun get(attachmentId: String, at: Long = now()): ByteArray? {
        val row = readIndex().firstOrNull { it.attachmentId == attachmentId } ?: return null
        val out = ByteArray(row.size.toInt())
        var written = 0
        var index = 0
        while (written < out.size) {
            val chunk = LocalCache.get(blobKey(attachmentId, index++))?.let { runCatching { Base64.decode(it) }.getOrNull() }
            if (chunk == null || chunk.isEmpty() || written + chunk.size > out.size) {
                remove(attachmentId)
                return null
            }
            chunk.copyInto(out, written)
            written += chunk.size
        }
        if (row.viewedAt == 0L) writeIndex(readIndex().map { if (it.attachmentId == attachmentId) it.copy(viewedAt = at) else it })
        return out
    }

    fun remove(attachmentId: String) {
        val row = readIndex().firstOrNull { it.attachmentId == attachmentId }
        if (row != null) dropBlobs(row)
        writeIndex(readIndex().filterNot { it.attachmentId == attachmentId })
    }

    fun clear() {
        readIndex().forEach { dropBlobs(it) }
        writeIndex(emptyList())
    }

    private fun dropBlobs(row: CachedAttachment) {
        val count = ((row.size + CHUNK - 1) / CHUNK).toInt()
        for (i in 0 until count) LocalCache.remove(blobKey(row.attachmentId, i))
    }

    /** Applies the retention rules. Cheap enough to call on every write and every start. */
    fun sweep(at: Long = now()) {
        val rows = readIndex()
        if (rows.isEmpty()) return
        val keep = rows.filter { row ->
            val age = if (row.viewedAt > 0) at - row.viewedAt > VIEWED_KEEP_DAYS * DAY_MS else at - row.cachedAt > UNVIEWED_KEEP_DAYS * DAY_MS
            !age
        }.sortedByDescending { it.cachedAt }.toMutableList()
        // Over the caps: the oldest cached go first.
        var total = keep.sumOf { it.size }
        while (keep.size > MAX_FILES || total > MAX_BYTES) {
            total -= keep.removeAt(keep.lastIndex).size
        }
        val kept = keep.map { it.attachmentId }.toSet()
        if (kept.size == rows.size) return
        rows.filter { it.attachmentId !in kept }.forEach { dropBlobs(it) }
        writeIndex(rows.filter { it.attachmentId in kept })
    }
}
