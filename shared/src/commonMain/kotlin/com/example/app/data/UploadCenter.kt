package com.example.app.data

import com.example.app.platform.PickedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64
import kotlin.time.Clock

/** Lifecycle of one queued file. Plain strings on disk so an older build can still read the index. */
object UploadState {
    const val QUEUED = "queued"
    const val UPLOADING = "uploading"

    /** The last attempt hit a network or server hiccup; the queue retries by itself with a growing pause. */
    const val WAITING = "waiting"

    /** Refused for good (too large, task gone, no access) — only a person's «Повторить» tries again. */
    const val FAILED = "failed"
    const val DONE = "done"
}

/**
 * One file in the «Загрузки» queue. [sent] is what the server has confirmed, so a progress bar is
 * truthful after a restart; the bytes themselves sit in [UploadCenter]'s blob rows until done.
 */
@Serializable
data class UploadJob(
    val id: String,
    val taskId: String,
    val taskTitle: String,
    val fileName: String,
    val mimeType: String? = null,
    val size: Long,
    val state: String = UploadState.QUEUED,
    val sent: Long = 0,
    /** The server's resumable session; null until the first successful `startUpload`. */
    val uploadId: String? = null,
    val attachmentId: String? = null,
    val error: String? = null,
    val attempts: Int = 0,
    val createdAt: Long = 0,
    /** When it reached `done` or `failed`; the retention clock starts here. 0 = still in progress. */
    val finishedAt: Long = 0,
)

/**
 * The upload queue: files go in, the queue pushes them to the server in the background for as long
 * as the app runs and picks up exactly where it stopped when the app is opened again.
 *
 * **Durability.** The bytes are copied into [LocalCache] as 1 MB base64 blobs at enqueue time — the
 * picked file's own handle (a revocable content Uri, a security-scoped iOS URL) cannot be trusted to
 * outlive the process, and doing it through the cache needs no per-platform file code and works on
 * every target. The index of jobs is one JSON row. Blobs are deleted when a job finishes or is removed.
 *
 * **Resumption.** The server holds the truth about how much of a file arrived (`offset`); the client
 * never assumes. Before sending after any interruption it asks, and any 409 or a swept session
 * (404) is answered by re-asking or by opening a new session — never by failing the file.
 *
 * One file at a time on purpose: a phone connection shared between files makes each of them finish
 * later and die more often than the same bytes sent in turn.
 */
object UploadCenter {
    private const val INDEX_KEY = "uploads:index"
    const val CHUNK_BYTES = 1_048_576

    /** A finished (or failed) entry is dropped from the list, with its bytes, this long after it ended. */
    const val RETENTION_DAYS = 10
    private const val RETENTION_MS = RETENTION_DAYS * 24L * 3600 * 1000
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(UploadJob.serializer())

    private val _jobs = MutableStateFlow<List<UploadJob>>(emptyList())
    val jobs: StateFlow<List<UploadJob>> = _jobs.asStateFlow()

    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var runner: Job? = null
    private var loaded = false

    /** How many files are not finished — the mark beside the menu entry. */
    val pending: Int get() = _jobs.value.count { it.state != UploadState.DONE && it.state != UploadState.FAILED }

    private fun load() {
        if (loaded) return
        loaded = true
        val stored = LocalCache.get(INDEX_KEY)?.let { runCatching { json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()
        // A process killed mid-chunk leaves «uploading»; nothing is uploading now.
        _jobs.value = stored.map { if (it.state == UploadState.UPLOADING) it.copy(state = UploadState.QUEUED) else it }
        sweepExpired()
    }

    /** Drops entries that ended more than [RETENTION_DAYS] ago. Unfinished ones are never touched. */
    fun sweepExpired(now: Long = Clock.System.now().toEpochMilliseconds()) {
        load()
        val expired = _jobs.value.filter { job ->
            val ended = if (job.finishedAt > 0) job.finishedAt else if (job.state == UploadState.DONE || job.state == UploadState.FAILED) job.createdAt else 0L
            ended > 0 && now - ended > RETENTION_MS
        }
        if (expired.isEmpty()) return
        expired.forEach { removeBlobs(it.id, it.size) }
        val ids = expired.map { it.id }.toSet()
        _jobs.value = _jobs.value.filterNot { it.id in ids }
        save()
    }

    private fun save() = LocalCache.put(INDEX_KEY, json.encodeToString(serializer, _jobs.value))

    private fun update(id: String, change: (UploadJob) -> UploadJob) {
        _jobs.value = _jobs.value.map { if (it.id == id) change(it) else it }
        save()
    }

    private fun now() = Clock.System.now().toEpochMilliseconds()

    private fun blobKey(id: String, index: Int) = "uploads:blob:$id:$index"

    /** Copies [file] into the durable store and queues it for [taskId]. Returns the new job. */
    fun enqueue(taskId: String, taskTitle: String, file: PickedFile): UploadJob {
        load()
        val id = "u" + Clock.System.now().toEpochMilliseconds().toString(36) + (0..99999).random().toString(36)
        val size = file.bytes.size.toLong()
        var job = UploadJob(
            id = id, taskId = taskId, taskTitle = taskTitle, fileName = file.fileName,
            mimeType = file.mimeType, size = size, createdAt = Clock.System.now().toEpochMilliseconds(),
        )
        if (size == 0L) {
            job = job.copy(state = UploadState.FAILED, error = "empty", finishedAt = job.createdAt)
        } else {
            try {
                var index = 0
                var from = 0
                while (from < file.bytes.size) {
                    val to = minOf(from + CHUNK_BYTES, file.bytes.size)
                    LocalCache.put(blobKey(id, index++), Base64.encode(file.bytes.copyOfRange(from, to)))
                    from = to
                }
            } catch (e: Throwable) {
                removeBlobs(id, size)
                job = job.copy(state = UploadState.FAILED, error = e.message ?: "storage", finishedAt = job.createdAt)
            }
        }
        _jobs.value = _jobs.value + job
        save()
        wake.trySend(Unit)
        return job
    }

    fun retry(id: String) {
        load()
        update(id) { it.copy(state = UploadState.QUEUED, error = null, attempts = 0, finishedAt = 0) }
        wake.trySend(Unit)
    }

    /** Removes a job and its bytes; a half-sent file's server session is cancelled by [run]'s next pass. */
    fun remove(id: String, session: Session? = null, scope: CoroutineScope? = null) {
        load()
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        _jobs.value = _jobs.value.filterNot { it.id == id }
        save()
        removeBlobs(id, job.size)
        val uploadId = job.uploadId
        if (session != null && scope != null && uploadId != null && job.state != UploadState.DONE) {
            scope.launch {
                val api = AgentizApi(session.serverUrl)
                try { runCatching { api.cancelUpload(session.token, job.taskId, uploadId) } } finally { api.close() }
            }
        }
    }

    fun clearFinished() {
        load()
        _jobs.value.filter { it.state == UploadState.DONE }.forEach { removeBlobs(it.id, it.size) }
        _jobs.value = _jobs.value.filterNot { it.state == UploadState.DONE }
        save()
    }

    private fun removeBlobs(id: String, size: Long) {
        val count = ((size + CHUNK_BYTES - 1) / CHUNK_BYTES).toInt()
        for (i in 0 until count) LocalCache.remove(blobKey(id, i))
    }

    /** `size` bytes from [offset] on, assembled from blobs; null if a blob is missing (cache wiped). */
    private fun readFrom(job: UploadJob, offset: Long, max: Int): ByteArray? {
        val index = (offset / CHUNK_BYTES).toInt()
        val blob = LocalCache.get(blobKey(job.id, index)) ?: return null
        val bytes = Base64.decode(blob)
        val inner = (offset - index.toLong() * CHUNK_BYTES).toInt()
        return bytes.copyOfRange(inner, minOf(bytes.size, inner + max))
    }

    /**
     * Starts the background loop. [session] is read afresh for every request, because the token is
     * renewed in place; null (signed out) pauses the queue without losing a byte. Idempotent.
     */
    fun start(scope: CoroutineScope, session: () -> Session?) {
        load()
        if (runner?.isActive == true) return
        runner = scope.launch {
            wake.trySend(Unit)
            while (true) {
                sweepExpired()
                val next = _jobs.value.firstOrNull { it.state == UploadState.QUEUED || it.state == UploadState.WAITING }
                if (next == null) {
                    wake.receive()
                    continue
                }
                val current = session()
                if (current == null) {
                    delay(5_000)
                    continue
                }
                process(next, current, session)
            }
        }
    }

    fun stop() {
        runner?.cancel()
        runner = null
    }

    private suspend fun process(first: UploadJob, firstSession: Session, session: () -> Session?) {
        val api = AgentizApi(firstSession.serverUrl)
        try {
            var job = first
            update(job.id) { it.copy(state = UploadState.UPLOADING, error = null) }
            var uploadId = job.uploadId
            var offset: Long
            if (uploadId == null) {
                val started = api.startUpload(token(session), job.taskId, job.fileName, job.mimeType, job.size)
                uploadId = started.uploadId
                offset = started.offset
                update(job.id) { it.copy(uploadId = started.uploadId) }
            } else {
                offset = try {
                    api.uploadStatus(token(session), job.taskId, uploadId).offset
                } catch (e: ApiException) {
                    if (e.status != 404) throw e
                    // The server dropped the session (a week without a chunk): begin again, bytes are still here.
                    val fresh = api.startUpload(token(session), job.taskId, job.fileName, job.mimeType, job.size)
                    uploadId = fresh.uploadId
                    update(job.id) { it.copy(uploadId = fresh.uploadId, sent = 0) }
                    fresh.offset
                }
            }
            job = _jobs.value.first { it.id == job.id }
            while (offset < job.size) {
                if (_jobs.value.none { it.id == job.id }) return // removed meanwhile
                val bytes = readFrom(job, offset, CHUNK_BYTES)
                    ?: throw ApiException(0, "stored bytes are gone")
                val result = try {
                    api.uploadChunk(token(session), job.taskId, uploadId!!, offset, bytes)
                } catch (e: ApiException) {
                    if (e.status != 409) throw e
                    api.uploadStatus(token(session), job.taskId, uploadId!!)
                }
                offset = result.offset
                update(job.id) { it.copy(sent = result.offset, attempts = 0) }
                if (result.attachmentId != null) {
                    offset = job.size
                    update(job.id) { it.copy(attachmentId = result.attachmentId) }
                }
            }
            removeBlobs(job.id, job.size)
            update(job.id) { it.copy(state = UploadState.DONE, sent = job.size, error = null, finishedAt = now()) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ApiException) {
            // 0 = local, 401 = the session is gone (the host signs out), 4xx other than the transient
            // ones = this file will never be accepted.
            val permanent = e.status in 400..499 && e.status !in setOf(401, 404, 408, 409, 429)
            fail(first.id, e.message, permanent || e.status == 0)
        } catch (e: Throwable) {
            fail(first.id, e.message, false)
        } finally {
            api.close()
        }
    }

    private suspend fun fail(id: String, message: String?, permanent: Boolean) {
        val job = _jobs.value.firstOrNull { it.id == id } ?: return
        if (permanent) {
            update(id) { it.copy(state = UploadState.FAILED, error = message, finishedAt = now()) }
            return
        }
        val attempts = job.attempts + 1
        update(id) { it.copy(state = UploadState.WAITING, error = message, attempts = attempts) }
        // 5 s, 15 s, 45 s … capped at 5 min: patient on a bad line, quick when it was a blip.
        val pause = minOf(300_000L, 5_000L * (1L shl minOf(attempts - 1, 6)))
        delay(pause)
    }

    private fun token(session: () -> Session?): String =
        session()?.token ?: throw ApiException(401, "signed out")
}
