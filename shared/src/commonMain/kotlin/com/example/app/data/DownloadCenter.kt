package com.example.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

object DownloadState {
    const val QUEUED = "queued"
    const val DOWNLOADING = "downloading"
    const val DONE = "done"
    const val FAILED = "failed"
}

/** One file the person asked to have on the device. [total] is 0 until the server says how big it is. */
data class DownloadJob(
    val attachmentId: String,
    val taskId: String,
    val fileName: String,
    val size: Long,
    val state: String = DownloadState.QUEUED,
    val received: Long = 0,
    val total: Long = 0,
    val error: String? = null,
)

/**
 * The «Скачать» button's queue: files go in, they are fetched one at a time into [AttachmentCache]
 * and the screens show the progress. It lives on its own process-wide scope, not on a screen's, so
 * leaving the task does not stop it — and [keepAlive] is how a platform keeps the *process* alive
 * while it runs (Android: a foreground service with a progress notification; iOS: a background-task
 * assertion). What neither can do is survive the process being killed; whatever was not finished
 * is simply not in the cache and is fetched on open, as always.
 *
 * Not persisted on purpose: a download is something a person is waiting on, and a list that
 * reappears after a restart with old ids is more confusing than a button pressed again.
 */
object DownloadCenter {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _jobs = MutableStateFlow<List<DownloadJob>>(emptyList())
    val jobs: StateFlow<List<DownloadJob>> = _jobs.asStateFlow()

    /** Called with true when work starts and false when the queue is empty again. Set once by the platform. */
    var keepAlive: (Boolean) -> Unit = {}

    /**
     * The fetch itself, streamed: pieces go to [sink] (false = refuse, the cache is full or the file
     * is too big). Replaced by tests.
     */
    var fetch: suspend (job: DownloadJob, sink: (ByteArray, Int) -> Boolean, onProgress: (Long, Long) -> Unit) -> Unit =
        { job, sink, onProgress ->
            val session = loadSession() ?: throw ApiException(401, "no session")
            AgentizApi(session.serverUrl).downloadAttachmentStreaming(
                session.token, job.taskId, job.attachmentId, AttachmentCache.maxFileBytes, sink, onProgress,
            )
        }

    private var runner: Job? = null

    /** Files still to do — what the notification and the button count. */
    val active: Int get() = _jobs.value.count { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING }

    fun job(attachmentId: String): DownloadJob? = _jobs.value.firstOrNull { it.attachmentId == attachmentId }

    /** Adds files not already queued or on the device. A failed one is queued again. */
    fun enqueue(taskId: String, files: List<AttachmentDto>) {
        val fresh = files.filter { f ->
            val known = job(f.id)
            (known == null || known.state == DownloadState.FAILED) && !AttachmentCache.has(f.id)
        }
        if (fresh.isEmpty()) return
        val ids = fresh.map { it.id }.toSet()
        _jobs.value = _jobs.value.filterNot { it.attachmentId in ids } + fresh.map {
            DownloadJob(it.id, it.taskId ?: taskId, it.fileName, it.sizeBytes)
        }
        start()
    }

    fun retry(attachmentId: String) {
        _jobs.value = _jobs.value.map {
            if (it.attachmentId == attachmentId && it.state == DownloadState.FAILED) it.copy(state = DownloadState.QUEUED, received = 0, error = null) else it
        }
        start()
    }

    /** Drops what has not started and stops the one running. Finished entries stay for the screen to read. */
    fun cancelAll() {
        _jobs.value = _jobs.value.filter { it.state == DownloadState.DONE || it.state == DownloadState.FAILED }
        runner?.cancel()
    }

    /** Forgets finished and failed entries (the cache keeps the files). */
    fun clearFinished() {
        _jobs.value = _jobs.value.filter { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING }
    }

    private fun update(id: String, change: (DownloadJob) -> DownloadJob) {
        _jobs.value = _jobs.value.map { if (it.attachmentId == id) change(it) else it }
    }

    private fun start() {
        if (runner?.isActive == true) return
        runner = scope.launch {
            keepAlive(true)
            try {
                while (true) {
                    val next = _jobs.value.firstOrNull { it.state == DownloadState.QUEUED } ?: break
                    update(next.attachmentId) { it.copy(state = DownloadState.DOWNLOADING) }
                    val writer = AttachmentCache.beginWrite(next.taskId, next.attachmentId)
                    try {
                        var got = 0L
                        fetch(next, { bytes, length -> writer.append(bytes, length).also { if (it) got += length } }) { received, total ->
                            update(next.attachmentId) { it.copy(received = received, total = total) }
                        }
                        if (writer.finish()) {
                            update(next.attachmentId) { it.copy(state = DownloadState.DONE, received = got, total = got) }
                        } else {
                            update(next.attachmentId) { it.copy(state = DownloadState.FAILED, error = "too-big") }
                        }
                    } catch (cancel: CancellationException) {
                        writer.abort()
                        // cancelAll() already dropped the queue; whatever was mid-flight goes with it.
                        update(next.attachmentId) { it.copy(state = DownloadState.FAILED, error = "cancelled") }
                        throw cancel
                    } catch (e: Throwable) {
                        writer.abort()
                        update(next.attachmentId) { it.copy(state = DownloadState.FAILED, error = e.message ?: "error") }
                    }
                }
            } finally {
                keepAlive(false)
            }
        }
    }
}
