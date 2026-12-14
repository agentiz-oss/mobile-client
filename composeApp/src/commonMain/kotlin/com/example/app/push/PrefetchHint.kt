package com.example.app.push

import com.example.app.data.AgentizApi
import com.example.app.data.AttachmentCache
import com.example.app.data.AttachmentPrefetch
import com.example.app.data.loadSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** True for the silent `type=prefetch` message — never drawn, never routed, only acted on. */
fun isPrefetchHint(data: Map<String, String>): Boolean = data[Push.KEY_TYPE] == "prefetch"

/**
 * Acts on a prefetch hint: signs in with the stored session and pulls the named files into
 * [AttachmentCache]. Returns how many files arrived; 0 on no session, a rejected token or any
 * network trouble — a hint that does nothing costs nothing, the viewer downloads on open anyway.
 *
 * [budgetMs] bounds the whole thing: iOS gives a silent push roughly 30 s, and Android's worker
 * runs inside its own limits — a download cut by the budget simply stays uncached.
 */
suspend fun handlePrefetchHint(data: Map<String, String>, budgetMs: Long = 25_000): Int {
    if (!isPrefetchHint(data)) return 0
    val taskId = data[Push.KEY_TASK]?.takeIf { it.isNotBlank() } ?: return 0
    val files = AttachmentPrefetch.parseFiles(data["files"])
    if (files.isEmpty()) return 0
    val session = loadSession() ?: return 0
    AttachmentCache.sweep()
    val api = AgentizApi(session.serverUrl)
    return withTimeoutOrNull(budgetMs) {
        AttachmentPrefetch.run(taskId, files) { task, id -> api.downloadAttachment(session.token, task, id) }
    } ?: 0
}

private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/**
 * iOS entry: Swift calls this from `didReceiveRemoteNotification` and hands the system's completion
 * back when the work is over (`onDone(true)` = new data arrived). Fields are passed one by one for
 * the same reason as [Push.deliverRouteFields].
 */
fun prefetchHintFromNative(taskId: String?, files: String?, onDone: (Boolean) -> Unit) {
    val data = buildMap {
        put(Push.KEY_TYPE, "prefetch")
        taskId?.let { put(Push.KEY_TASK, it) }
        files?.let { put("files", it) }
    }
    scope.launch { onDone(runCatching { handlePrefetchHint(data) }.getOrDefault(0) > 0) }
}
