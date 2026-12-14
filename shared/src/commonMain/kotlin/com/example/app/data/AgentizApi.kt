package com.example.app.data

import com.example.app.i18n.strings
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.patch
import io.ktor.client.request.prepareGet
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.client.statement.readRawBytes
import io.ktor.http.contentLength
import io.ktor.utils.io.readAvailable
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

/** A non-2xx response from the mobile API, carrying the server's `message` when there is one. */
class ApiException(val status: Int, message: String) : Exception(message)

/**
 * Thin client over the `app-agentiz-mobile-api` layer. One instance owns one [HttpClient]; the
 * base origin is fixed at construction so the login screen can point the app at any server.
 */
class AgentizApi(baseUrl: String = platformDefaultBaseUrl()) {

    /** Absolute prefix of every call, e.g. `https://agentiz.m42.cx/api/agentiz/mobile/v1`. */
    private val root = baseUrl.trimEnd('/') + BASE_PATH

    private val client = HttpClient {
        // Handle error status codes ourselves so we can surface the server's message.
        expectSuccess = false
        // No defaults: every other call keeps its engine's timeouts exactly as before. Installed
        // only so a single request (an attachment fetched from a worker) can ask for longer ones.
        install(HttpTimeout)
        install(ContentNegotiation) {
            json(Json {
                ignoreUnknownKeys = true
                isLenient = true
            })
        }
    }

    /** Exchanges admin credentials for a bearer token. Throws [ApiException] on bad credentials. */
    suspend fun login(login: String, password: String): LoginResponse =
        client.post("$root/auth/login") {
            contentType(ContentType.Application.Json)
            setBody(LoginRequest(login = login, password = password))
        }.decodeOrThrow()

    /**
     * The token's user as the server sees it *now* — most importantly a fresh timezone offset:
     * the stored session keeps the offset from login day, and DST or a profile edit moves it.
     *
     * The whole response is returned rather than just the user, because the server renews a session
     * that is past half its life here: [MeResponse.token], when present, is the credential the next
     * launch has to use.
     */
    suspend fun me(token: String): MeResponse =
        client.get("$root/auth/me") {
            bearerAuth(token)
        }.decodeOrThrow()

    /**
     * Writes the reader's language into their admin profile (`UserAP.locale`).
     *
     * A whole endpoint for one field because that field is the *setting*: the panel reads the same
     * column, so a language chosen on the phone has to end up where the panel will find it, not in
     * a copy only this device knows about. The updated user comes back, which is what lets the
     * caller store a session that already agrees with the server.
     */
    suspend fun setLocale(token: String, locale: String): UserDto =
        client.put("$root/auth/locale") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(SetLocaleRequest(locale = locale))
        }.decodeOrThrow<MeResponse>().user

    /**
     * Mints a short-lived, one-use WebView URL for the Agentiz Assistant.
     *
     * The mobile bearer token is used only for this exchange.  Loading the returned URL lets the
     * server install its HttpOnly Adminizer session cookie, so neither the bearer nor a dashboard
     * cookie is ever put into the WebView URL or exposed to page JavaScript.
     */
    suspend fun assistantWebviewSession(token: String): AssistantWebviewSessionDto =
        client.post("$root/assistant/webview-session") {
            bearerAuth(token)
        }.decodeOrThrow()

    /** Projects owned by the token's user. */
    suspend fun projects(token: String): List<ProjectDto> =
        client.get("$root/projects") {
            bearerAuth(token)
        }.decodeOrThrow<ProjectsResponse>().data

    /** Tasks of one project, newest first. */
    suspend fun tasks(token: String, projectId: String): List<TaskDto> =
        client.get("$root/projects/$projectId/tasks") {
            bearerAuth(token)
        }.decodeOrThrow<TasksResponse>().data

    suspend fun createTask(
        token: String,
        projectId: String,
        title: String,
        description: String?,
        tags: List<String> = emptyList(),
    ): TaskDto =
        client.post("$root/projects/$projectId/tasks") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateTaskRequest(title = title, description = description, tags = tags))
        }.decodeOrThrow<TaskResponse>().data

    /** One task with its latest run and the whole comment thread. */
    suspend fun task(token: String, taskId: String): TaskDetailDto =
        client.get("$root/tasks/$taskId") {
            bearerAuth(token)
        }.decodeOrThrow<TaskDetailResponse>().data

    /**
     * Queues a pipeline run. The server answers as soon as the job is enqueued, not when it
     * finishes — a worker executes it out of band, so the caller polls [task] for the outcome.
     */
    suspend fun runTask(token: String, taskId: String, choice: RunTaskRequest = RunTaskRequest()): RunRefDto =
        client.post("$root/tasks/$taskId/run") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(choice)
        }.decodeOrThrow<RunRefResponse>().data

    /**
     * What this task's launch may choose, and what it gets untouched. Loaded once with the task
     * rather than on every poll: it changes only when an operator edits the pipeline or a worker's
     * runners.
     */
    suspend fun runOptions(token: String, taskId: String): RunOptionsDto =
        client.get("$root/tasks/$taskId/run-options") {
            bearerAuth(token)
        }.decodeOrThrow<RunOptionsResponse>().data

    /** Compact run history, newest first. Use [run] to load a run's trace. */
    suspend fun runs(token: String, taskId: String): List<RunDto> =
        client.get("$root/tasks/$taskId/runs") {
            bearerAuth(token)
        }.decodeOrThrow<RunsResponse>().data

    /**
     * Every run in flight across all the user's projects, plus the ones that finished most
     * recently. Polled while the board is open — a run's state changes without the app asking.
     */
    suspend fun runBoard(token: String): RunBoardDto =
        client.get("$root/runs") {
            bearerAuth(token)
        }.decodeOrThrow<RunBoardResponse>().data

    /** Full result, stages and log of one historical run. */
    suspend fun run(token: String, taskId: String, runId: String): RunDto =
        client.get("$root/tasks/$taskId/runs/$runId") {
            bearerAuth(token)
        }.decodeOrThrow<RunResponse>().data

    /**
     * Applies a diff the pipeline held back for approval. Same call the panel's button makes; a
     * second press comes back as a 409 rather than a second commit.
     */
    suspend fun applyRunDiff(token: String, taskId: String, runId: String) {
        client.post("$root/tasks/$taskId/runs/$runId/apply") {
            bearerAuth(token)
        }.decodeOrThrow<ApplyDiffResponse>()
    }

    /** Requests cancellation of a queued or running run. */
    suspend fun cancelRun(token: String, taskId: String, runId: String): RunDto =
        client.post("$root/tasks/$taskId/runs/$runId/cancel") {
            bearerAuth(token)
        }.decodeOrThrow<RunResponse>().data

    /**
     * Every question an agent is currently waiting on, across all the user's projects. Each one has
     * a run parked in `waiting_input` behind it, so this is polled rather than fetched once.
     */
    suspend fun pendingInteractions(token: String): List<InteractionDto> =
        client.get("$root/interactions") {
            bearerAuth(token)
        }.decodeOrThrow<InteractionsResponse>().data

    /**
     * Answers one question and lets its run continue. `accept` carries the filled-in form, which the
     * server validates against the question's own `requestedSchema` — a mismatch comes back as an
     * [ApiException] naming the offending fields. `decline` and `cancel` carry nothing.
     */
    suspend fun answerInteraction(
        token: String,
        interactionId: String,
        action: String,
        content: JsonObject? = null,
    ): InteractionDto =
        client.post("$root/interactions/$interactionId/answer") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(AnswerInteractionRequest(action = action, content = if (action == "accept") content else null))
        }.decodeOrThrow<InteractionResponse>().data

    /**
     * One question by id — what a tapped notification opens. Separate from [pendingInteractions]
     * because minutes can pass between the push and the tap: by then the question may be answered
     * and gone from the list, and the app still has to show what happened to it.
     */
    suspend fun interaction(token: String, interactionId: String): InteractionDto =
        client.get("$root/interactions/$interactionId") {
            bearerAuth(token)
        }.decodeOrThrow<InteractionResponse>().data

    /**
     * Tells the server where to send this install's notifications. Idempotent and keyed by the push
     * token, so it is safe to call on every launch and on every token refresh.
     */
    suspend fun registerDevice(
        token: String,
        pushToken: String,
        platform: String,
        appVersion: String? = null,
        deviceName: String? = null,
    ): RegisterDeviceResponse =
        client.post("$root/devices") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(
                RegisterDeviceRequest(
                    token = pushToken,
                    platform = platform,
                    appVersion = appVersion,
                    deviceName = deviceName,
                ),
            )
        }.decodeOrThrow()

    /**
     * Signing out: this phone stops being reachable for the current user's questions. The token
     * travels in the body rather than the path — an FCM registration token is opaque and long, and
     * a URL is only a safe place for it as long as it happens to need no escaping.
     */
    suspend fun unregisterDevice(token: String, pushToken: String) {
        client.delete("$root/devices") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(UnregisterDeviceRequest(token = pushToken))
        }
    }

    suspend fun addComment(token: String, taskId: String, body: String): CommentDto =
        client.post("$root/tasks/$taskId/comments") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(CreateCommentRequest(body = body))
        }.decodeOrThrow<CommentResponse>().data

    /** Files attached to a task, in upload order. The task detail already carries these too. */
    suspend fun attachments(token: String, taskId: String): List<AttachmentDto> =
        client.get("$root/tasks/$taskId/attachments") {
            bearerAuth(token)
        }.decodeOrThrow<AttachmentsResponse>().data

    /**
     * Uploads one file as a raw body, with its name in the query.
     *
     * Not multipart on purpose: the server reads the body straight through, so there is no
     * boundary encoding to get wrong and no extra dependency on either side. One call per file
     * also means a failed photo fails alone, which on a phone connection is the common case.
     */
    suspend fun uploadAttachment(
        token: String,
        taskId: String,
        fileName: String,
        mimeType: String?,
        bytes: ByteArray,
    ): AttachmentDto =
        client.post("$root/tasks/$taskId/attachments?fileName=${fileName.encodeURLParameter()}") {
            bearerAuth(token)
            contentType(mimeType?.let { runCatching { ContentType.parse(it) }.getOrNull() } ?: ContentType.Application.OctetStream)
            setBody(bytes)
        }.decodeOrThrow<AttachmentResponse>().data

    /**
     * Resumable upload (server: `lib/resumableUploads.ts`). A session is opened once, then chunks are
     * appended at the offset the server holds; after any failure [uploadStatus] says where to go on.
     */
    suspend fun startUpload(token: String, taskId: String, fileName: String, mimeType: String?, size: Long): UploadStateDto =
        client.post("$root/tasks/$taskId/uploads") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(StartUploadRequest(fileName = fileName, mimeType = mimeType, size = size))
        }.decodeOrThrow<UploadStateResponse>().data

    suspend fun uploadStatus(token: String, taskId: String, uploadId: String): UploadStateDto =
        client.get("$root/tasks/$taskId/uploads/$uploadId") {
            bearerAuth(token)
        }.decodeOrThrow<UploadStateResponse>().data

    /** Appends [bytes] at [offset]. A 409 means the server is at another offset: ask [uploadStatus]. */
    suspend fun uploadChunk(token: String, taskId: String, uploadId: String, offset: Long, bytes: ByteArray): UploadStateDto =
        client.patch("$root/tasks/$taskId/uploads/$uploadId?offset=$offset") {
            bearerAuth(token)
            contentType(ContentType.Application.OctetStream)
            setBody(bytes)
            timeout { socketTimeoutMillis = ATTACHMENT_IDLE_TIMEOUT_MS }
        }.decodeOrThrow<UploadStateResponse>().data

    suspend fun cancelUpload(token: String, taskId: String, uploadId: String) {
        client.delete("$root/tasks/$taskId/uploads/$uploadId") { bearerAuth(token) }
    }

    /**
     * The bytes of one attachment — what the thumbnail and the full-screen viewer both render.
     *
     * A file that lives on a worker may not be on the server yet, and then the server fetches it
     * from the worker before it answers — up to half a minute of silence on the socket. The engines'
     * own idle timeouts (OkHttp: 10 s) would cut that off, so this call carries its own, longer ones.
     * A worker that is offline or refuses comes back as 502/504 with the server's `message`, which is
     * what the exception carries; the status alone says nothing a person could act on.
     */
    suspend fun downloadAttachment(token: String, taskId: String, attachmentId: String): ByteArray {
        // A file a silent push already brought is opened without the network; a miss is normal.
        AttachmentCache.get(attachmentId)?.let { return it }
        val response = client.get("$root/tasks/$taskId/attachments/$attachmentId") {
            bearerAuth(token)
            // The idle gap only: a long recording on a slow connection may take minutes in
            // total, and that is a transfer making progress, not a hang.
            timeout { socketTimeoutMillis = ATTACHMENT_IDLE_TIMEOUT_MS }
        }
        if (!response.status.isSuccess()) {
            val serverMessage = runCatching { response.body<ErrorResponse>().message }.getOrNull()?.takeIf { it.isNotBlank() }
            throw ApiException(response.status.value, serverMessage ?: strings.fileUploadFailed(response.status.value))
        }
        return response.readRawBytes()
    }

    /**
     * The same bytes as [downloadAttachment], read as a stream so a long download can report how far
     * it got: [onProgress] gets (received, total) with `total` 0 when the server did not say. The
     * cache is not consulted — the caller asked for a fresh download. A file over [maxBytes] is
     * refused as soon as its length is known, before anything is read.
     */
    suspend fun downloadAttachmentWithProgress(
        token: String,
        taskId: String,
        attachmentId: String,
        maxBytes: Long,
        onProgress: (received: Long, total: Long) -> Unit,
    ): ByteArray {
        val statement = client.prepareGet("$root/tasks/$taskId/attachments/$attachmentId") {
            bearerAuth(token)
            timeout { socketTimeoutMillis = ATTACHMENT_IDLE_TIMEOUT_MS }
        }
        return statement.execute { response ->
            if (!response.status.isSuccess()) {
                val serverMessage = runCatching { response.body<ErrorResponse>().message }.getOrNull()?.takeIf { it.isNotBlank() }
                throw ApiException(response.status.value, serverMessage ?: strings.fileUploadFailed(response.status.value))
            }
            val total = response.contentLength() ?: 0L
            if (total > maxBytes) throw ApiException(413, strings.downloadTooBig)
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(64 * 1024)
            val chunks = ArrayList<ByteArray>()
            var received = 0L
            while (true) {
                val read = channel.readAvailable(buffer, 0, buffer.size)
                if (read < 0) break
                if (read == 0) continue
                received += read
                if (received > maxBytes) throw ApiException(413, strings.downloadTooBig)
                chunks += buffer.copyOf(read)
                onProgress(received, total)
            }
            val out = ByteArray(received.toInt())
            var at = 0
            for (chunk in chunks) {
                chunk.copyInto(out, at)
                at += chunk.size
            }
            out
        }
    }

    suspend fun deleteAttachment(token: String, taskId: String, attachmentId: String) {
        val response = client.delete("$root/tasks/$taskId/attachments/$attachmentId") {
            bearerAuth(token)
        }
        if (!response.status.isSuccess()) {
            val serverMessage = runCatching { response.body<ErrorResponse>().message }.getOrNull()
            throw ApiException(response.status.value, serverMessage ?: strings.fileDeleteFailed)
        }
    }

    /**
     * Every worker of the installation with the harness limits it runs under. Not scoped to the
     * caller's projects — a worker belongs to the deployment, and "почему ничего не идёт" cannot be
     * asked from a project's side.
     */
    suspend fun workers(token: String): List<WorkerDto> =
        client.get("$root/workers") {
            bearerAuth(token)
        }.decodeOrThrow<WorkersResponse>().data

    /** The same limits seen from the accounts they belong to, with the workers spending each one. */
    suspend fun harnessSubscriptions(token: String): List<HarnessSubscriptionDto> =
        client.get("$root/subscriptions") {
            bearerAuth(token)
        }.decodeOrThrow<SubscriptionsResponse>().data

    /**
     * One page of the activity feed, newest first. [before] is the `nextBefore` cursor of the
     * previous page; null starts from the top.
     */
    suspend fun activities(token: String, before: String? = null, limit: Int? = null): ActivitiesPageDto =
        client.get("$root/activities") {
            bearerAuth(token)
            url {
                before?.let { parameters.append("before", it) }
                limit?.let { parameters.append("limit", it.toString()) }
            }
        }.decodeOrThrow<ActivitiesResponse>().data

    /**
     * Everything actionable right now (questions, reviews, held diffs) plus the unseen counter —
     * the drawer badge, the app badge and the activities screen's top section, in one request.
     */
    suspend fun activitySummary(token: String, includeDismissed: Boolean = false): ActivitySummaryDto =
        client.get("$root/activities/summary") {
            bearerAuth(token)
            if (includeDismissed) url { parameters.append("includeDismissed", "true") }
        }.decodeOrThrow<ActivitySummaryResponse>().data

    /**
     * «Прочитал, разбираться не буду» — hides one inbox row for this reader.
     *
     * Only rows the server marks `dismissible` (a failed run, an opened PR — the ones nothing in
     * Agentiz will ever close by itself); anything holding a worker's directory comes back as 409.
     * Nothing about the task or the run changes, and the same failure happening again is a new row.
     */
    suspend fun dismissInboxItem(token: String, itemId: String) {
        client.post("$root/activities/inbox/dismiss") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(InboxItemRequest(itemId = itemId))
        }.decodeOrThrow<InboxDismissalResponse>()
    }

    /** The undo of the above, so a mis-swipe costs a tap. */
    suspend fun restoreInboxItem(token: String, itemId: String) {
        client.post("$root/activities/inbox/restore") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(InboxItemRequest(itemId = itemId))
        }.decodeOrThrow<InboxDismissalResponse>()
    }

    /** "Ленту видел" — moves the per-user mark the unseen badge counts against. */
    suspend fun markActivitiesSeen(token: String) {
        client.post("$root/activities/seen") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(MarkSeenRequest())
        }.decodeOrThrow<MarkSeenResponse>()
    }

    /** Workspace proposals of the user's projects that need a decision (or hold a directory). */
    suspend fun proposals(token: String, holding: Boolean = false): List<ProposalDto> =
        client.get("$root/proposals") {
            bearerAuth(token)
            if (holding) url { parameters.append("holding", "true") }
        }.decodeOrThrow<ProposalsResponse>().data

    /**
     * Approves one proposal revision: the pinned worker commits and pushes the reviewed diff. A
     * stale revision or a status that moved on comes back as an [ApiException] with HTTP 409 —
     * refetch and let the user look again, the server never applies a decision to something they
     * did not see.
     */
    suspend fun approveProposal(
        token: String,
        proposalId: String,
        revision: Int,
        targetBranch: String? = null,
        commitMessage: String? = null,
    ): ProposalDto =
        client.post("$root/proposals/$proposalId/approve") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(ApproveProposalRequest(revision = revision, targetBranch = targetBranch, commitMessage = commitMessage))
        }.decodeOrThrow<ProposalResponse>().data

    /** Rejects one proposal revision: the worker resets the workspace and drops the reservation. */
    suspend fun rejectProposal(token: String, proposalId: String, revision: Int): ProposalDto =
        client.post("$root/proposals/$proposalId/reject") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(RejectProposalRequest(revision = revision))
        }.decodeOrThrow<ProposalResponse>().data

    /**
     * Decisions waiting on this person — the human gate of a workflow.
     *
     * Scoped per request on the server, by the token the request itself names: a decision somebody
     * else has to make is not in this list, and asking for it by id answers **404**, never 403.
     */
    suspend fun approvals(token: String): List<ApprovalDto> =
        client.get("$root/approvals") {
            bearerAuth(token)
        }.decodeOrThrow<ApprovalsResponse>().data

    suspend fun approval(token: String, approvalId: String): ApprovalDto? =
        client.get("$root/approvals/$approvalId") {
            bearerAuth(token)
        }.decodeOrThrow<ApprovalResponse>().data

    /** Accepts the work: the flow continues down the `approved` port. A comment is optional here. */
    suspend fun approveApproval(
        token: String,
        approvalId: String,
        comment: String? = null,
        option: String? = null,
        attachmentIds: List<String> = emptyList(),
    ): ApprovalDto? =
        client.post("$root/approvals/$approvalId/approve") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(DecideApprovalRequest(comment = comment, option = option, attachmentIds = attachmentIds))
        }.decodeOrThrow<ApprovalResponse>().data

    /**
     * Sends the work back. The text is **required** and the server refuses a rejection without one
     * (HTTP 400): it reaches the agent as its next instruction, and "отклонено" with no reason
     * sends it to redo the task from scratch.
     */
    suspend fun rejectApproval(
        token: String,
        approvalId: String,
        comment: String,
        attachmentIds: List<String> = emptyList(),
    ): ApprovalDto? =
        client.post("$root/approvals/$approvalId/reject") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(DecideApprovalRequest(comment = comment, attachmentIds = attachmentIds))
        }.decodeOrThrow<ApprovalResponse>().data

    /**
     * One decision on an approval, files included: they go up first, onto the request's task, and
     * are then named in the decision — the same two calls the panel makes.
     */
    suspend fun answerApproval(
        token: String,
        approvalId: String,
        taskId: String?,
        answer: ApprovalAnswer,
    ): ApprovalDto? {
        val ids = if (answer.files.isEmpty()) emptyList() else {
            requireNotNull(taskId) { "approval has no task to attach files to" }
            answer.files.map { uploadAttachment(token, taskId, it.fileName, it.mimeType, it.bytes).id }
        }
        return if (answer.decision == "approved") {
            approveApproval(token, approvalId, answer.comment, answer.option, ids)
        } else {
            rejectApproval(token, approvalId, answer.comment ?: "", ids)
        }
    }

    /** The notification policy, cut down to the caller's projects and their pipelines. */
    suspend fun notificationPolicy(token: String): NotificationPolicyDto =
        client.get("$root/notification-policy") {
            bearerAuth(token)
        }.decodeOrThrow<NotificationPolicyResponse>().data

    /**
     * Replaces `defaults` and the caller's own project/pipeline entries; entries of other owners
     * survive untouched on the server. Last-write-wins between two simultaneous editors.
     */
    suspend fun updateNotificationPolicy(
        token: String,
        defaults: JsonObject? = null,
        projects: JsonObject? = null,
        pipelines: JsonObject? = null,
    ): NotificationPolicyDto =
        client.put("$root/notification-policy") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(UpdateNotificationPolicyRequest(defaults = defaults, projects = projects, pipelines = pipelines))
        }.decodeOrThrow<NotificationPolicyResponse>().data

    /** Releases the underlying engine; call when the client is no longer needed. */
    fun close() = client.close()

    private suspend inline fun <reified T> HttpResponse.decodeOrThrow(): T {
        if (status.isSuccess()) return body()
        val serverMessage = runCatching { body<ErrorResponse>().message }.getOrNull()
        throw ApiException(status.value, serverMessage ?: "Request failed (HTTP ${status.value})")
    }

    companion object {
        const val BASE_PATH = "/api/agentiz/mobile/v1"

        /** A worker fetch is promised within ~30 s of silence; the rest is headroom. */
        private const val ATTACHMENT_IDLE_TIMEOUT_MS = 90_000L
    }
}
