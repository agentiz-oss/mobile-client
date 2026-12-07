package com.example.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import com.example.app.data.ApiException
import com.example.app.data.AttachmentDto
import com.example.app.i18n.strings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Where one attachment's bytes are, as the viewer draws it. */
sealed interface AttachmentLoad {
    /** Nobody asked yet. */
    data object Idle : AttachmentLoad

    /** On the wire — possibly a server waiting on a worker; the viewer says which. */
    data object Loading : AttachmentLoad

    class Loaded(val bytes: ByteArray) : AttachmentLoad

    /**
     * The download failed. [workerUnavailable] is a 502/504 — the worker that holds the file is
     * offline or refused it — and [message] is the server's own words for that, shown as they are.
     */
    class Failed(val message: String, val workerUnavailable: Boolean) : AttachmentLoad
}

/**
 * One screen's attachment bytes: fetched once, shared by every thumbnail and the viewer, and never
 * fetched twice at the same time — a worker file can keep the server busy for half a minute, and a
 * thumbnail plus a viewer opened on it would otherwise start that trip twice.
 *
 * A failure is remembered, not retried by itself: a thumbnail that failed falls back to its glyph,
 * and the viewer shows the message with a «Повторить» that calls [retry].
 */
@Stable
class AttachmentLoader internal constructor(
    private val scope: CoroutineScope,
    private val fetch: suspend (AttachmentDto) -> ByteArray,
    private val describe: (Throwable) -> String,
) {
    private val states = mutableStateMapOf<String, AttachmentLoad>()
    private val inFlight = mutableMapOf<String, CompletableDeferred<ByteArray?>>()

    fun state(attachment: AttachmentDto): AttachmentLoad = states[attachment.id] ?: AttachmentLoad.Idle

    /** Bytes for a thumbnail: null on failure, which the card turns into its glyph. */
    suspend fun bytesOf(attachment: AttachmentDto): ByteArray? {
        when (val current = states[attachment.id]) {
            is AttachmentLoad.Loaded -> return current.bytes
            is AttachmentLoad.Failed -> return null
            else -> Unit
        }
        inFlight[attachment.id]?.let { return it.await() }
        val pending = CompletableDeferred<ByteArray?>()
        inFlight[attachment.id] = pending
        states[attachment.id] = AttachmentLoad.Loading
        val result = try {
            fetch(attachment).also { states[attachment.id] = AttachmentLoad.Loaded(it) }
        } catch (e: CancellationException) {
            // The screen went away mid-download: not a failure anybody should be shown, and the
            // next screen to ask starts afresh.
            states.remove(attachment.id)
            inFlight.remove(attachment.id)
            pending.complete(null)
            throw e
        } catch (e: Throwable) {
            states[attachment.id] = AttachmentLoad.Failed(
                message = describe(e),
                workerUnavailable = e is ApiException && (e.status == 502 || e.status == 504),
            )
            null
        }
        pending.complete(result)
        inFlight.remove(attachment.id)
        return result
    }

    /** Starts the download unless it is done, running, or already failed. */
    fun request(attachment: AttachmentDto) {
        if (states[attachment.id] != null) return
        scope.launch { bytesOf(attachment) }
    }

    /** Forgets a failure and asks again. */
    fun retry(attachment: AttachmentDto) {
        if (states[attachment.id] is AttachmentLoad.Failed) states.remove(attachment.id)
        request(attachment)
    }

    /** Drops what is known about a file — after it was deleted. */
    fun forget(attachmentId: String) {
        states.remove(attachmentId)
    }
}

/**
 * An [AttachmentLoader] for one screen. [key] is what the bytes belong to (a task id): a new key is
 * a new, empty loader. [describe] turns a failure into the line the viewer shows; by default the
 * server's message, which for a worker file is the one that says why the worker could not help.
 */
@Composable
fun rememberAttachmentLoader(
    key: Any?,
    describe: (Throwable) -> String = ::attachmentErrorText,
    fetch: suspend (AttachmentDto) -> ByteArray,
): AttachmentLoader {
    val scope = rememberCoroutineScope()
    // The fetch closes over the session; a renewed token must reach the next download.
    val currentFetch = rememberUpdatedState(fetch)
    return remember(key, scope) { AttachmentLoader(scope, { currentFetch.value(it) }, describe) }
}

/** The server's words when it sent any, otherwise the generic line. */
fun attachmentErrorText(error: Throwable): String =
    (error as? ApiException)?.message?.takeIf { it.isNotBlank() } ?: strings.networkError(error.message)
