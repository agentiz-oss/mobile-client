package com.example.app.inbox

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Lucide
import com.example.app.data.ActivityDto
import com.example.app.host.scopedActivities
import com.example.app.data.Session
import com.example.app.format.formatTimestamp
import com.example.app.i18n.strings
import com.example.app.markdown.markdownToPlainText
import com.example.app.ui.LocalAgentizHost
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.kitClickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * The immutable journal: everything that happened across the user's projects, newest first, paged
 * by the server's cursor.
 *
 * The inbox's second section, next to the things that still need a person. The split is the point:
 * what is *waiting* is computed from live entities and shrinks as it is dealt with, while this only
 * ever grows, and mixing the two is what made "требуют действия" unreadable on the screen this came
 * from.
 *
 * Being on screen marks the feed seen: the section's badge counts rows newer than that mark, and
 * looking at the list is precisely what "seen" means here.
 */
@Composable
internal fun ActivityFeed(
    session: Session,
    /** A question in focus — the inbox opens its row rather than pushing another screen. */
    onOpenInteraction: (interactionId: String) -> Unit,
    /** Anything that lives on a run's page: proposals, held diffs, finished runs. */
    onOpenRun: (projectId: String, projectName: String?, taskId: String, runId: String) -> Unit,
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val host = LocalAgentizHost.current
    val scope = rememberCoroutineScope()
    val currentSession by rememberUpdatedState(session)

    val projectScope by host.projectScope.collectAsState()
    var items by remember { mutableStateOf<List<ActivityDto>>(emptyList()) }
    var nextBefore by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(api, reloadKey) {
        val token = currentSession.token
        try {
            val page = api.activities(token)
            items = page.items
            nextBefore = page.nextBefore
            loaded = true
            error = null
            // Seen means "the list was on screen with fresh rows in it" — after the fetch, so a
            // failed load never silently clears the badge. The badge is the host's number, so it
            // is asked again at once rather than at its next poll.
            try {
                api.markActivitiesSeen(token)
                host.refreshSummary()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        } finally {
            refreshing = false
        }
    }

    fun loadMore() {
        val cursor = nextBefore ?: return
        if (loadingMore) return
        loadingMore = true
        scope.launch {
            try {
                val page = api.activities(currentSession.token, before = cursor)
                // Deduplicated on id: a row created between the two requests shifts the pages, and
                // the list is keyed by id.
                val known = items.mapTo(mutableSetOf()) { it.id }
                items = items + page.items.filter { it.id !in known }
                nextBefore = page.nextBefore
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                loadingMore = false
            }
        }
    }

    FeedPage(
        items = if (loaded) items.scopedActivities(projectScope) else null,
        error = error,
        refreshing = refreshing,
        hasMore = nextBefore != null,
        loadingMore = loadingMore,
        onRefresh = {
            refreshing = true
            reloadKey++
        },
        onRetry = { reloadKey++ },
        onMore = ::loadMore,
        onOpenInteraction = onOpenInteraction,
        onOpenRun = onOpenRun,
    )
}

/** The feed, given its state. [items] null: the first page has not arrived yet. */
@Composable
internal fun FeedPage(
    items: List<ActivityDto>?,
    error: String?,
    refreshing: Boolean,
    hasMore: Boolean,
    loadingMore: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onMore: () -> Unit,
    onOpenInteraction: (interactionId: String) -> Unit,
    onOpenRun: (projectId: String, projectName: String?, taskId: String, runId: String) -> Unit,
) {
    if (items == null) {
        Page(PageWidth.Default, scroll = false) {
            InboxHeader(waiting = null)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 6, rowHeight = 56.dp)
            }
        }
        return
    }
    PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        // A scrolling page rather than a lazy list: the feed grows only by the reader asking for the
        // next page, and its rows are three lines of text each.
        Page(PageWidth.Default, Modifier.testTag("inbox:feed")) {
            InboxHeader(waiting = null)

            if (error != null) StaleNotice(message = error, onRetry = onRetry)

            if (items.isEmpty()) {
                EmptyState(
                    icon = Lucide.History,
                    title = inboxWords().feedEmptyTitle,
                    description = strings.activitiesEmpty,
                    modifier = Modifier.testTag("inbox:feed-empty"),
                )
            } else {
                Panel(modifier = Modifier.fillMaxWidth(), flush = true) {
                    items.forEachIndexed { index, row ->
                        if (index > 0) Separator()
                        key(row.id) {
                            val interactionId = row.interactionId
                            val taskId = row.taskId
                            val runId = row.runId
                            ActivityRow(
                                activity = row,
                                onClick = when {
                                    interactionId != null -> ({ onOpenInteraction(interactionId) })
                                    taskId != null && runId != null ->
                                        ({ onOpenRun(row.projectId, row.projectName, taskId, runId) })
                                    else -> null
                                },
                            )
                        }
                    }
                }
            }

            if (hasMore) {
                Button(
                    text = if (loadingMore) strings.activitiesLoadingMore else strings.activitiesShowMore,
                    onClick = onMore,
                    enabled = !loadingMore,
                    loading = loadingMore,
                    variant = ButtonVariant.Outline,
                    modifier = Modifier.align(Alignment.CenterHorizontally).testTag("inbox:feed-more"),
                )
            }
        }
    }
}

/**
 * One journal row. Actionable kinds are only *emphasised* — whether they still need anything is the
 * first section's business, never this row's.
 */
@Composable
private fun ActivityRow(activity: ActivityDto, onClick: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.kitClickable(onClick = onClick) else Modifier)
            .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
            .testTag("inbox:feed-row-${activity.id}"),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
            ) {
                Text(
                    text = activity.title,
                    color = if (activity.kind == "action_required") Kit.colors.foreground else Kit.colors.mutedForeground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                formatTimestamp(activity.createdAt)?.let { Text(text = it, variant = TextVariant.Muted) }
            }
            val context = listOfNotNull(
                activity.taskTitle?.takeIf { it.isNotBlank() },
                activity.projectName?.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (context.isNotBlank()) {
                Text(text = context, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // A capped preview of text written in Markdown: the markup comes off rather than being
            // rendered inside two lines.
            if (activity.body.isNotBlank() && activity.body != activity.title) {
                Text(
                    text = markdownToPlainText(activity.body),
                    variant = TextVariant.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onClick != null) {
            Icon(
                Lucide.ChevronRight,
                contentDescription = null,
                modifier = Modifier.align(Alignment.CenterVertically),
                size = 16.dp,
                tint = Kit.colors.mutedForeground,
            )
        }
    }
}
