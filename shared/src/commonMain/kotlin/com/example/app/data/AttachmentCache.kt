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
    /** Chunks are in [BlobStore] (a file each) rather than in [LocalCache] — decided when it was written. */
    val disk: Boolean = false,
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

    /** What a silent push may fetch inside its short window, and the ceiling without a disk. */
    const val MAX_FILE_BYTES = 25L * 1024 * 1024
    const val MAX_BYTES = 150L * 1024 * 1024
    private const val DISK_MAX_FILE_BYTES = 150L * 1024 * 1024
    private const val DISK_MAX_BYTES = 1024L * 1024 * 1024

    /** Per-file ceiling for what a person asked to download: a disk takes a video, a key/value row does not. */
    val maxFileBytes: Long get() = if (BlobStore.supported) DISK_MAX_FILE_BYTES else MAX_FILE_BYTES
    private val maxTotalBytes: Long get() = if (BlobStore.supported) DISK_MAX_BYTES else MAX_BYTES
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
        if (bytes.isEmpty() || bytes.size > maxFileBytes) return false
        val writer = beginWrite(taskId, attachmentId)
        writer.append(bytes, bytes.size)
        return writer.finish(at)
    }

    /**
     * A file written as it arrives: [append] chunks, then [finish]. Memory stays at one chunk
     * whatever the size, which is what lets a 100 MB video be downloaded on a phone. Nothing is
     * visible to [has]/[get] until [finish]; [abort] (or a refused [finish]) removes what was written.
     */
    class Writer internal constructor(private val taskId: String, private val id: String, private val disk: Boolean) {
        private val pending = ByteArray(CHUNK)
        private var filled = 0
        private var chunks = 0
        private var total = 0L
        private var failed = false

        private fun flush() {
            if (filled == 0) return
            val part = pending.copyOf(filled)
            val ok = if (disk) BlobStore.put(blobKey(id, chunks), part) else {
                LocalCache.put(blobKey(id, chunks), Base64.encode(part))
                true
            }
            if (!ok) failed = true
            chunks++
            filled = 0
        }

        /** Returns false when the file went over the ceiling or the disk refused it; the caller should [abort]. */
        fun append(bytes: ByteArray, length: Int): Boolean {
            var at = 0
            while (at < length && !failed) {
                val take = minOf(length - at, CHUNK - filled)
                bytes.copyInto(pending, filled, at, at + take)
                filled += take
                at += take
                total += take
                if (total > maxFileBytes) failed = true
                if (filled == CHUNK) flush()
            }
            return !failed
        }

        fun finish(at: Long = now()): Boolean {
            if (!failed) flush()
            if (failed || total == 0L) {
                abort()
                return false
            }
            writeIndex(readIndex().filterNot { it.attachmentId == id } + CachedAttachment(id, taskId, total, at, disk = disk))
            sweep(at)
            return true
        }

        fun abort() {
            for (i in 0 until chunks) if (disk) BlobStore.remove(blobKey(id, i)) else LocalCache.remove(blobKey(id, i))
            chunks = 0
            filled = 0
        }
    }

    fun beginWrite(taskId: String, attachmentId: String): Writer {
        remove(attachmentId)
        return Writer(taskId, attachmentId, disk = BlobStore.supported)
    }

    /** The cached bytes, or null on a miss or a damaged entry (which is then forgotten). Marks it viewed. */
    fun get(attachmentId: String, at: Long = now()): ByteArray? {
        val row = readIndex().firstOrNull { it.attachmentId == attachmentId } ?: return null
        val out = ByteArray(row.size.toInt())
        var written = 0
        var index = 0
        while (written < out.size) {
            val key = blobKey(attachmentId, index++)
            val chunk = if (row.disk) BlobStore.get(key) else LocalCache.get(key)?.let { runCatching { Base64.decode(it) }.getOrNull() }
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
        for (i in 0 until count) {
            if (row.disk) BlobStore.remove(blobKey(row.attachmentId, i)) else LocalCache.remove(blobKey(row.attachmentId, i))
        }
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
        while (keep.size > MAX_FILES || total > maxTotalBytes) {
            total -= keep.removeAt(keep.lastIndex).size
        }
        val kept = keep.map { it.attachmentId }.toSet()
        if (kept.size == rows.size) return
        rows.filter { it.attachmentId !in kept }.forEach { dropBlobs(it) }
        writeIndex(rows.filter { it.attachmentId in kept })
    }
}
