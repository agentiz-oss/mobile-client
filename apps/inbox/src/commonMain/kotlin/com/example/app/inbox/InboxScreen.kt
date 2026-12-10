package com.example.app.inbox

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.CircleCheck
import com.composables.icons.lucide.CircleDot
import com.composables.icons.lucide.CircleMinus
import com.composables.icons.lucide.CircleX
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitPullRequestArrow
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.KeyRound
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.MessageSquare
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.ApprovalAnswer
import com.example.app.data.ApprovalDto
import com.example.app.data.AttachmentDto
import com.example.app.data.InboxActionDto
import com.example.app.data.InboxItemDto
import com.example.app.data.InteractionDto
import com.example.app.data.LocalStore
import com.example.app.host.scoped
import com.example.app.data.ProposalDto
import com.example.app.data.Session
import com.example.app.format.formatRemaining
import com.example.app.format.formatWaiting
import com.example.app.i18n.strings
import com.example.app.screens.ApprovalDecisionSection
import com.example.app.screens.DecisionDockHost
import com.example.app.screens.ClosedInteractionNote
import com.example.app.screens.InboxNotifySection
import com.example.app.screens.InteractionCard
import com.example.app.screens.ProposalReviewSection
import com.example.app.ui.LocalAgentizHost
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.SwipeAction
import com.example.app.ui.SwipeableRow
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.AppSections
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.SectionItem
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.palette
import cx.m42.superizer.kit.textColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * How often the list re-checks while it is the screen being looked at. A question answered in the
 * panel has to leave this list on its own, and nothing pushes that to the client.
 */
private const val INBOX_POLL_MS = 5000L

/** The two sections of the inbox: what is waiting, and everything that happened. [id] is what is saved. */
internal enum class InboxTab(val id: String) {
    Actionable("actionable"),
    Feed("feed"),
    ;

    companion object {
        fun of(id: String?): InboxTab? = entries.firstOrNull { it.id == id }
    }
}

/**
 * Everything that needs a person, in one place.
 *
 * The app used to have two doors onto overlapping content — «Вопросы», which could answer a
 * question but knew nothing about reviews, and «Активности», whose "требуют действия" block could
 * only navigate away to a run's page. A reader had to know in advance which door their kind of
 * waiting was behind. Here every kind is one row, and the row is where it gets decided: it states
 * what is being asked and the facts to decide on ([InboxItemDto.headline] / `facts`, both spelled by
 * the server), and its buttons open the answer form or the review block in place — the list keeps
 * its position, which is what makes a queue of five things dischargeable in one sitting.
 *
 * Only the second section is the immutable journal ([ActivityFeed]). The first is computed from
 * live entities on every poll, so a row disappears the moment somebody else deals with it, wherever
 * they did it from.
 */
@Composable
internal fun InboxScreen(
    session: Session,
    onOpenTask: (projectId: String, projectName: String?, taskId: String) -> Unit,
    onOpenRun: (projectId: String, projectName: String?, taskId: String, runId: String) -> Unit,
    /**
     * The question a tapped notification asked for: its card is opened, and if it is not waiting
     * any more it is fetched by id and shown as closed — a push tapped ten minutes late must end
     * in an explanation, not in a list that silently does not contain it.
     */
    focusInteractionId: String? = null,
    tab: InboxTab = InboxTab.Actionable,
    onSelectTab: (InboxTab) -> Unit = {},
    /** The full notification matrix, from the panel a row opens for its own event type. */
    onOpenNotifications: (() -> Unit)? = null,
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val host = LocalAgentizHost.current
    val active = LocalFrameActive.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current
    // The poll outlives a token renewal; it must read the session of the latest composition.
    val currentSession by rememberUpdatedState(session)
    val projectScope by host.projectScope.collectAsState()
    // The project in force: the rows, the tabs' counts and the empty state all come from it.
    val summary = host.summary.collectAsState().value.scoped(projectScope)

    // Seeded from the last poll that succeeded, so the screen opens on the list it showed last
    // instead of a skeleton — this is the screen a tapped notification lands on. What was cached
    // may already have been dealt with; the first poll (immediate) corrects it, and nothing is ever
    // decided from the seed: every button calls the server, which refuses a decided question.
    var items by remember { mutableStateOf(LocalStore.loadInbox()) }
    // Dismissed rows are off the list until asked for. The count comes with every summary, so the
    // switch can exist without ever fetching them.
    var showDismissed by remember { mutableStateOf(false) }
    // The chip picked above the list («Решения совета»); null — every group.
    var groupFilter by remember { mutableStateOf<String?>(null) }
    var dismissedCount by remember { mutableStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    // One row open at a time, and one action in flight at a time: a slow answer must not be
    // sendable twice while the neighbouring rows stay usable.
    var expandedId by remember { mutableStateOf<String?>(null) }
    var expandedMode by remember { mutableStateOf<String?>(null) }
    var expandedInteraction by remember { mutableStateOf<InteractionDto?>(null) }
    var expandedProposal by remember { mutableStateOf<ProposalDto?>(null) }
    var expandedApproval by remember { mutableStateOf<ApprovalDto?>(null) }
    var expandLoading by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }

    // The question in focus — from the notification, or from a feed row tapped since. Opened once;
    // after that the reader may close it like any other row.
    var focus by remember { mutableStateOf(focusInteractionId) }
    var focusOpened by remember { mutableStateOf(false) }
    // Set only while the focused question is no longer pending.
    var closedFocus by remember { mutableStateOf<InteractionDto?>(null) }

    suspend fun load() {
        try {
            val token = currentSession.token
            val answer = api.activitySummary(token, includeDismissed = showDismissed)
            items = answer.items
            dismissedCount = answer.dismissedCount
            // Only the live list is cached: a hidden row must not be what the app opens on.
            if (!showDismissed) LocalStore.saveInbox(answer.items)
            val wanted = focus
            closedFocus = when {
                wanted == null || answer.items.any { it.interactionId == wanted } -> null
                // Fetched once: a closed question does not reopen, and the poll runs every 5 s.
                closedFocus?.id == wanted -> closedFocus
                // Best effort: a question the server will not hand over is simply not shown, never
                // an error on the list.
                else -> try {
                    api.interaction(token, wanted)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        } finally {
            refreshing = false
        }
    }

    // One loop for the first load, the retry, the pull, the switch of hidden rows and the watch:
    // restarted by any of them, so two requests never race over the same state. It stops while a
    // task or run page covers the list, and coming back restarts it — the immediate refresh a
    // reader returning from a decision expects. The feed is not live, so neither is this behind it.
    LaunchedEffect(api, active, reloadKey, showDismissed, tab) {
        if (!active) return@LaunchedEffect
        while (true) {
            load()
            if (tab != InboxTab.Actionable) break
            delay(INBOX_POLL_MS)
        }
    }

    /**
     * Opening a row fetches the entity behind it — the question with its schema, the proposal with
     * its diff and target branch, the approval as it stands now. Deliberately lazy: the list renders
     * from the summary alone, and a screen polling every five seconds must not also poll payloads
     * nobody has opened.
     */
    fun expand(item: InboxItemDto, mode: String?) {
        if (expandedId == item.id && expandedMode == mode) {
            expandedId = null
            expandedMode = null
            return
        }
        expandedId = item.id
        expandedMode = mode
        expandedInteraction = null
        expandedProposal = null
        expandedApproval = null
        // The notification panel is about the row's *type*, not the entity behind it — nothing to
        // fetch, and the policy it edits is loaded by the panel itself.
        if (mode == "notify") {
            expandLoading = false
            return
        }
        expandLoading = true
        scope.launch {
            val token = currentSession.token
            try {
                when {
                    item.interactionId != null -> expandedInteraction = api.interaction(token, item.interactionId!!)
                    item.proposalId != null ->
                        expandedProposal = api.proposals(token).firstOrNull { it.id == item.proposalId }
                    // Fetched by id so the person acts on what the server says now, not on what the
                    // list said when it was drawn.
                    item.approvalId != null -> expandedApproval = api.approval(token, item.approvalId!!)
                }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                expandLoading = false
            }
        }
    }

    /** Every decision ends the same way: close the row, reload, let the list re-decide what is left. */
    fun submit(item: InboxItemDto, call: suspend () -> Unit) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            try {
                call()
                // Dropped locally at once. The reload confirms it, but the row must not sit there
                // decided-and-still-asking in the meantime.
                items = items?.filterNot { it.id == item.id }
                expandedId = null
                expandedMode = null
                error = null
                // The menu mark and the section badges are the host's numbers.
                host.refreshSummary()
                load()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                busyId = null
            }
        }
    }

    fun act(item: InboxItemDto, action: InboxActionDto) {
        val token = currentSession.token
        val taskId = item.taskId
        val runId = item.runId
        when (action.key) {
            "answer", "approve", "reject" -> expand(item, action.key)
            // «Прочитал, разбираться не буду». Nothing about the run or the task changes — the row
            // just stops being in this reader's list, and the same failure again is a new row.
            "dismiss" -> submit(item) { api.dismissInboxItem(token, item.id) }
            "restore" -> submit(item) { api.restoreInboxItem(token, item.id) }
            // The two that need no form: another attempt, and applying the held diff.
            "rerun" -> if (taskId != null) submit(item) { api.runTask(token, taskId) }
            "apply_diff" -> if (taskId != null && runId != null) submit(item) { api.applyRunDiff(token, taskId, runId) }
            "open_run" -> if (taskId != null && runId != null) onOpenRun(item.projectId, item.projectName, taskId, runId)
            // No in-app browser: a pull request lives in the provider's UI, which is where the
            // decision about it is actually made.
            "open_url" -> item.url?.let { url -> runCatching { uriHandler.openUri(url) } }
            else -> Unit
        }
    }

    // A notification's question is opened as soon as it is in the list — from the cached seed
    // already, so the form is on screen before the first poll answers.
    LaunchedEffect(items, focus) {
        val wanted = focus ?: return@LaunchedEffect
        if (focusOpened) return@LaunchedEffect
        val row = items?.firstOrNull { it.interactionId == wanted } ?: return@LaunchedEffect
        focusOpened = true
        if (expandedId != row.id) expand(row, "answer")
    }

    // A wide window always has a decision open on the right: the first one at the start, and the next
    // one when the open row leaves the list (answered, approved, hidden) — never an empty pane beside a full list.
    val wide = LocalWindowClass.current == WindowClass.Expanded
    val shown = items?.scoped(projectScope)
    LaunchedEffect(wide, tab, shown?.map { it.id }, expandedId) {
        if (wide && tab == InboxTab.Actionable && !shown.isNullOrEmpty() && shown.none { it.id == expandedId }) expand(shown.first(), null)
    }

    val words = inboxWords()
    AppSections(
        items = listOf(
            SectionItem(
                id = InboxTab.Actionable.id,
                label = words.sectionActionable,
                icon = Lucide.Inbox,
                badge = summary.actionableCount.takeIf { it > 0 }?.toString(),
            ),
            SectionItem(
                id = InboxTab.Feed.id,
                label = strings.inboxTabFeed,
                icon = Lucide.History,
                badge = summary.unseen.takeIf { it > 0 }?.toString(),
            ),
        ),
        selected = tab.id,
        onSelect = { id -> InboxTab.of(id)?.let(onSelectTab) },
    ) {
        when (tab) {
            InboxTab.Feed -> ActivityFeed(
                session = session,
                onOpenInteraction = { interactionId ->
                    // Staying in the app: the question's own row is one section away, and pushing a
                    // second screen for it would rebuild the same list.
                    focus = interactionId
                    focusOpened = false
                    onSelectTab(InboxTab.Actionable)
                },
                onOpenRun = onOpenRun,
            )

            InboxTab.Actionable -> InboxList(
                items = items?.scoped(projectScope),
                selectedGroup = groupFilter,
                onSelectGroup = { groupFilter = it },
                error = error,
                refreshing = refreshing,
                showDismissed = showDismissed,
                dismissedCount = dismissedCount,
                closedFocus = closedFocus,
                onRefresh = {
                    refreshing = true
                    reloadKey++
                },
                onRetry = { reloadKey++ },
                onToggleDismissed = { showDismissed = !showDismissed },
                selectedId = expandedId,
                onSelect = { picked -> if (expandedId != picked.id) expand(picked, null) },
            ) { row ->
                val open = expandedId == row.id
                // Two shortcuts behind the row, both of which also exist inside it: drag right for
                // the notification rules (the «пуш …» line opens the same panel), drag left to wave
                // a reminder away (its last button does the same). A gesture nobody discovers must
                // never be the only way to reach something.
                SwipeableRow(
                    start = SwipeAction(
                        label = strings.inboxSwipeNotifications,
                        tone = Tone.Brand,
                        icon = if (row.notify?.push == "off") Lucide.BellOff else Lucide.Bell,
                        onAction = { expand(row, "notify") },
                    ),
                    end = if (row.dismissible && row.dismissedAt == null) {
                        SwipeAction(
                            label = strings.inboxSwipeDismiss,
                            tone = Tone.Muted,
                            icon = Lucide.Check,
                            // The same call the button makes, including the local removal: the
                            // gesture is a shortcut, not a second path.
                            onAction = { submit(row) { api.dismissInboxItem(currentSession.token, row.id) } },
                        )
                    } else {
                        null
                    },
                ) {
                    InboxRow(
                        item = row,
                        busy = busyId == row.id,
                        expanded = open,
                        loadingDetail = open && expandLoading,
                        interaction = if (open) expandedInteraction else null,
                        proposal = if (open) expandedProposal else null,
                        approval = if (open) expandedApproval else null,
                        initialMode = if (open) expandedMode else null,
                        onAction = { action -> act(row, action) },
                        // The row itself goes where the thing lives — its run, or its task when
                        // there is no run; the buttons are for the decision itself.
                        onOpen = {
                            val taskId = row.taskId
                            val runId = row.runId
                            when {
                                taskId != null && runId != null -> onOpenRun(row.projectId, row.projectName, taskId, runId)
                                taskId != null -> onOpenTask(row.projectId, row.projectName, taskId)
                            }
                        },
                        onAnswer = { answerAction, content ->
                            row.interactionId?.let { id ->
                                submit(row) { api.answerInteraction(currentSession.token, id, answerAction, content) }
                            }
                        },
                        onApprove = { revision, branch, message ->
                            row.proposalId?.let { id ->
                                submit(row) { api.approveProposal(currentSession.token, id, revision, branch, message) }
                            }
                        },
                        onReject = { revision ->
                            row.proposalId?.let { id ->
                                submit(row) { api.rejectProposal(currentSession.token, id, revision) }
                            }
                        },
                        onDecideApproval = { answer ->
                            row.approvalId?.let { id ->
                                submit(row) { api.answerApproval(currentSession.token, id, row.taskId, answer) }
                            }
                        },
                        // An agent's files on its request belong to the row's task.
                        fetchFile = row.taskId?.let { taskId ->
                            { file: AttachmentDto -> api.downloadAttachment(currentSession.token, file.taskId ?: taskId, file.id) }
                        },
                        onOpenNotify = { expand(row, "notify") },
                        notifyPanel = {
                            InboxNotifySection(
                                session = session,
                                item = row,
                                // The row's own «пуш …» line is computed by the server, so it only
                                // tells the truth again after a reload.
                                onChanged = { scope.launch { load() } },
                                onOpenAllSettings = onOpenNotifications,
                            )
                        },
                    )
                }
            }
        }
    }
}

/** The top of both sections: the destination's name and how many things wait. */
@Composable
internal fun InboxHeader(waiting: Int?) {
    Box(Modifier.testTag("inbox:header")) {
        ScreenHeader(
            title = strings.inboxTitle,
            description = waiting?.takeIf { it > 0 }?.let(strings::inboxNeedAction),
        )
    }
}

/**
 * The actionable section, given its state: a skeleton until the first answer (or the cached seed),
 * a retry when that first answer failed, and afterwards the list — which a failed refresh keeps,
 * saying in one line that it is not updating.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InboxList(
    items: List<InboxItemDto>?,
    error: String?,
    refreshing: Boolean,
    showDismissed: Boolean,
    dismissedCount: Int,
    closedFocus: InteractionDto?,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onToggleDismissed: () -> Unit,
    /** The row open in the wide window's right pane; null — none yet. Ignored on a phone, where rows open in place. */
    selectedId: String? = null,
    onSelect: (InboxItemDto) -> Unit = {},
    /** The chip in force — a group key the server wrote on the rows; null shows every row. */
    selectedGroup: String? = null,
    onSelectGroup: (String?) -> Unit = {},
    row: @Composable (InboxItemDto) -> Unit,
) {
    // Chips are counted from the very rows below them, never from a separate number, so a chip and
    // the list it filters cannot disagree. A filter whose group has emptied out falls back to all.
    val allItems = items
    val groups = allItems.orEmpty().mapNotNull { it.group }.groupingBy { it.key }.eachCount()
    val activeGroup = selectedGroup?.takeIf { it in groups }
    // Newest on top: what has just arrived is what gets read first, and the old ones sink below it.
    @Suppress("NAME_SHADOWING")
    val items = allItems
        ?.let { list -> if (activeGroup == null) list else list.filter { it.group?.key == activeGroup } }
        ?.sortedByDescending { it.waitingSince.orEmpty() }
    if (items == null) {
        Page(PageWidth.Default, scroll = false) {
            InboxHeader(waiting = null)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 4, rowHeight = 96.dp)
            }
        }
        return
    }
    val words = inboxWords()
    // An open answer's send is pinned to the bottom of the screen, not left at the end of a form
    // that may be a screen or two below the row it opened under.
    DecisionDockHost(Modifier.fillMaxSize()) {
        PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
            // The page scrolls rather than a lazy list: what waits on one person is a screen or two of
            // rows, and a lazy list cannot sit inside a Panel's card.
            Page(PageWidth.Default, Modifier.testTag("inbox:list")) {
                InboxHeader(waiting = items.count { it.dismissedAt == null })

                if (groups.size > 1) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().testTag("inbox:groups"),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Chip(strings.requestGroupAll, activeGroup == null, { onSelectGroup(null) }, count = allItems.orEmpty().size)
                        allItems.orEmpty().mapNotNull { it.group }.distinctBy { it.key }.forEach { group ->
                            Chip(
                                group.label,
                                activeGroup == group.key,
                                { onSelectGroup(if (activeGroup == group.key) null else group.key) },
                                modifier = Modifier.testTag("inbox:group-${group.key}"),
                                count = groups[group.key],
                            )
                        }
                    }
                }

                if (error != null) StaleNotice(message = error, onRetry = onRetry)

                closedFocus?.let { closed ->
                    Box(Modifier.fillMaxWidth().testTag("inbox:closed-focus")) { ClosedInteractionNote(closed) }
                }

                when {
                    // A wide window reads a decision beside the list it came from, as a mail client does:
                    // the list on the left is only what and when, the pane on the right is the whole row
                    // with its buttons — the same composable a phone expands in place.
                    items.isNotEmpty() && LocalWindowClass.current == WindowClass.Expanded -> Row(
                        Modifier.fillMaxWidth().testTag("inbox:split"),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Panel(modifier = Modifier.weight(2f), flush = true) {
                            items.forEachIndexed { index, item ->
                                if (index > 0) Separator()
                                key(item.id) { InboxSummaryRow(item, selected = item.id == selectedId) { onSelect(item) } }
                            }
                        }
                        Panel(modifier = Modifier.weight(3f).testTag("inbox:detail"), flush = true) {
                            val chosen = items.firstOrNull { it.id == selectedId }
                            if (chosen != null) key(chosen.id) { row(chosen) }
                        }
                    }
                    // A phone gets a plain list from edge to edge — no card around it and no page
                    // gutters at its sides: the rows carry their own padding.
                    items.isNotEmpty() -> Column(Modifier.fillMaxWidth().bleed(PHONE_GUTTER)) {
                        items.forEachIndexed { index, item ->
                            if (index > 0) Separator()
                            key(item.id) { row(item) }
                        }
                    }
                    closedFocus != null -> Unit
                    showDismissed -> EmptyState(
                        icon = Lucide.Inbox,
                        title = words.dismissedEmptyTitle,
                        description = words.dismissedEmptyText,
                        modifier = Modifier.testTag("inbox:empty-dismissed"),
                    )
                    else -> EmptyState(
                        icon = Lucide.Inbox,
                        title = words.emptyTitle,
                        description = strings.inboxEmpty,
                        modifier = Modifier.testTag("inbox:empty"),
                    )
                }
            }
        }
    }
}

/** One line of the wide list: the glyph, what is asked, the kind of waiting and how long it has been. */
@Composable
private fun InboxSummaryRow(item: InboxItemDto, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) Kit.palette.brandSoft else Color.Transparent)
            .kitClickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("inbox:summary-${item.id}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(kindIcon(item.kind), contentDescription = null, size = 18.dp, tint = kindTone(item).textColor())
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(item.headline.ifBlank { item.taskTitle.orEmpty() }, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val where = listOfNotNull(item.projectName?.takeIf { it.isNotBlank() }, item.taskTitle?.takeIf { it.isNotBlank() && it != item.headline })
            if (where.isNotEmpty()) Text(where.joinToString(" · "), variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (item.badge.isNotBlank()) Pill(item.badge, kindTone(item))
                formatWaiting(item.waitingSince)?.let { Text(it, variant = TextVariant.Muted, maxLines = 1) }
            }
        }
    }
}

/** Broken things are red, things waiting for a person are the "needs you" blue, the rest neutral. */
private fun kindTone(item: InboxItemDto): Tone = when {
    item.dismissedAt != null -> Tone.Muted
    item.kind in BROKEN_KINDS -> Tone.Danger
    item.kind in ASKING_KINDS -> Tone.Running
    else -> Tone.Neutral
}

private val BROKEN_KINDS = setOf("push_failed", "reset_failed", "run_failed", "harness_auth")
private val ASKING_KINDS = setOf("question", "pr", "approval")

/** The glyph in the row's gutter: what kind of attention this is, before any word is read. */
private fun kindIcon(kind: String): ImageVector = when (kind) {
    "question" -> Lucide.MessageSquare
    // A decision, not a breakage: the same check the two buttons under it lead to.
    "approval" -> Lucide.CircleCheck
    // The only row with no button of its own: it is fixed in a browser on the worker machine, so
    // it is marked as what it needs rather than as another generic failure.
    "harness_auth" -> Lucide.KeyRound
    "push_failed", "reset_failed" -> Lucide.TriangleAlert
    "run_failed" -> Lucide.CircleX
    "review", "pr" -> Lucide.GitPullRequestArrow
    "no_changes" -> Lucide.CircleMinus
    "held_diff" -> Lucide.GitBranch
    else -> Lucide.CircleDot
}

/**
 * One thing to decide, laid out the way GitHub's mobile inbox lays out a notification: a leading
 * gutter with the type glyph, then — top to bottom in the order a person needs it — whose task this
 * is, what is being asked, the kind of attention and the facts to decide on. The row's own tap goes
 * to the run behind it while the buttons decide it in place.
 *
 * Nothing here is the agent's prose: an earlier version led with the first sentence of the agent's
 * output, which reads like an explanation and is not one.
 *
 * Test tags: `inbox:row-<id>` (the tappable part), `inbox:context`, `inbox:age`, `inbox:headline`,
 * `inbox:badge`, `inbox:facts`, `inbox:explain`, `inbox:deadline`, `inbox:notify`, `inbox:hidden`,
 * `inbox:do-<action key>`, `inbox:detail-loading`, `inbox:decided`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InboxRow(
    item: InboxItemDto,
    busy: Boolean = false,
    expanded: Boolean = false,
    loadingDetail: Boolean = false,
    interaction: InteractionDto? = null,
    proposal: ProposalDto? = null,
    approval: ApprovalDto? = null,
    initialMode: String? = null,
    onAction: (InboxActionDto) -> Unit,
    onOpen: () -> Unit,
    onAnswer: (action: String, content: JsonObject?) -> Unit = { _, _ -> },
    onApprove: (revision: Int, targetBranch: String?, commitMessage: String?) -> Unit = { _, _, _ -> },
    onReject: (revision: Int) -> Unit = {},
    /** The human gate: `approved`/`rejected` plus the text, which is mandatory for a rejection. */
    onDecideApproval: (ApprovalAnswer) -> Unit = {},
    /** Downloads one of the files an agent attached to its request; null hides them. */
    fetchFile: (suspend (AttachmentDto) -> ByteArray)? = null,
    /** The «пуш …» line's tap: the visible half of the swipe-right gesture. */
    onOpenNotify: (() -> Unit)? = null,
    /** Rendered in place of the entity's form when this row is expanded on its notification rules. */
    notifyPanel: (@Composable () -> Unit)? = null,
) {
    val tone = kindTone(item)
    // Opaque, so the swipe panel behind the row shows only where the row has moved away from it.
    val surface = if (LocalWindowClass.current == WindowClass.Expanded) Kit.colors.card else Kit.colors.background
    Column(Modifier.fillMaxWidth().background(surface)) {
        // Only this part is the way to the run: the expanded form below is full of gaps between its
        // fields, and a tap in one of them must not navigate away from a half-typed answer.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .kitClickable(onClick = onOpen)
                .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
                .testTag("inbox:row-${item.id}"),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        ) {
            Box(Modifier.padding(top = 2.dp)) {
                Icon(
                    kindIcon(item.kind),
                    contentDescription = null,
                    size = 18.dp,
                    tint = when (tone) {
                        Tone.Danger -> Tone.Danger.textColor()
                        Tone.Running -> Kit.palette.brand
                        else -> Kit.colors.mutedForeground
                    },
                )
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                ) {
                    val context = listOfNotNull(
                        item.projectName?.takeIf { it.isNotBlank() },
                        item.taskTitle?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    Text(
                        text = context.ifBlank { item.badge },
                        variant = TextVariant.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).testTag("inbox:context"),
                    )
                    formatWaiting(item.waitingSince)?.let { age ->
                        Text(text = age, variant = TextVariant.Muted, modifier = Modifier.testTag("inbox:age"))
                    }
                }

                Text(
                    text = item.headline,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("inbox:headline"),
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
                ) {
                    if (item.badge.isNotBlank()) StatusBadge(item.badge, tone, Modifier.testTag("inbox:badge"))
                    item.facts?.takeIf { it.isNotBlank() }?.let { facts ->
                        Text(
                            text = facts,
                            variant = TextVariant.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("inbox:facts"),
                        )
                    }
                }

                // Two lines of "что это значит и что сделают кнопки". The list is scannable without
                // it only for a question; «ревью, 0 файлов, [Отклонить]» is not a choice anybody can
                // make from three words. The full text is on the run's own page.
                item.explain?.takeIf { it.isNotBlank() }?.let { explain ->
                    Text(
                        text = explain,
                        variant = TextVariant.Muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("inbox:explain"),
                    )
                }

                formatRemaining(item.expiresAt)?.let { left ->
                    // The run is cancelled when this passes, so it is a consequence, not a footnote.
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Lucide.Clock, contentDescription = null, size = 14.dp, tint = Tone.Warn.textColor())
                        Text(
                            text = strings.answerAwaitedFor(left),
                            variant = TextVariant.Small,
                            color = Tone.Warn.textColor(),
                            modifier = Modifier.testTag("inbox:deadline"),
                        )
                    }
                }

                // Where this row stands in the notification settings, and the way into them. On the
                // row rather than only on a settings screen: "почему мне про это написали (или не
                // написали)" is asked here, about this event, and the answer is one tap away.
                item.notify?.let { notify ->
                    val off = notify.push == "off"
                    val color = if (off) Tone.Warn.textColor() else Kit.colors.mutedForeground
                    Row(
                        modifier = Modifier
                            .then(
                                if (onOpenNotify != null) {
                                    Modifier.kitClickable(shape = Kit.shapes.sm, onClick = onOpenNotify)
                                } else {
                                    Modifier
                                },
                            )
                            .testTag("inbox:notify"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(if (off) Lucide.BellOff else Lucide.Bell, contentDescription = null, size = 14.dp, tint = color)
                        Text(
                            text = if (onOpenNotify != null) strings.notifyConfigure(notify.label) else notify.label,
                            variant = TextVariant.Small,
                            color = color,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                item.dismissedAt?.let {
                    Text(text = strings.inboxHiddenMark, variant = TextVariant.Muted, modifier = Modifier.testTag("inbox:hidden"))
                }

                if (item.actions.isNotEmpty()) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().padding(top = Kit.spacing.xs),
                        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    ) {
                        item.actions.forEach { action ->
                            Button(
                                // «Понятно» whatever the server calls it: the row is read and leaves
                                // the list — nothing is kept aside under «скрытые».
                                text = if (action.key == "dismiss") strings.inboxSwipeDismiss else action.label,
                                onClick = { onAction(action) },
                                enabled = !busy,
                                loading = busy && action.style == "primary",
                                size = ButtonSize.Sm,
                                // The server's `danger` marks the way to a loss (a reject), but this
                                // button only opens the confirming step — the destructive fill
                                // belongs to that step, not to the door to it.
                                variant = if (action.style == "primary") ButtonVariant.Default else ButtonVariant.Outline,
                                modifier = Modifier.testTag("inbox:do-${action.key}"),
                            )
                        }
                    }
                }
            }
        }

        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = Kit.spacing.lg, end = Kit.spacing.lg, bottom = Kit.spacing.lg),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
            ) {
                Separator()
                when {
                    initialMode == "notify" && notifyPanel != null -> notifyPanel()
                    loadingDetail -> Column(
                        modifier = Modifier.testTag("inbox:detail-loading"),
                        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    ) {
                        repeat(2) { Skeleton(Modifier.fillMaxWidth().height(40.dp)) }
                    }
                    interaction != null -> InteractionCard(interaction = interaction, busy = busy, onAnswer = onAnswer)
                    proposal != null -> ProposalReviewSection(
                        proposal = proposal,
                        busy = busy,
                        initialMode = initialMode?.takeIf { it == "approve" || it == "reject" },
                        onApprove = onApprove,
                        onReject = onReject,
                    )
                    approval != null -> ApprovalDecisionSection(
                        approval = approval,
                        busy = busy,
                        initialMode = initialMode?.takeIf { it == "approve" || it == "reject" },
                        files = item.request?.files.orEmpty().ifEmpty { approval.files },
                        fetchFile = fetchFile,
                        onDecide = onDecideApproval,
                    )
                    // The entity is gone: somebody dealt with it between the list and the tap.
                    else -> Text(
                        text = strings.inboxAlreadyDecided,
                        variant = TextVariant.Muted,
                        modifier = Modifier.testTag("inbox:decided"),
                    )
                }
            }
        }
    }
}

/** The page's side gutter on a phone (Kit's `Page` on a compact window), which the list spans over. */
private val PHONE_GUTTER = 16.dp

/** Widens the content by [gutter] on each side, so it reaches the screen's edges through the page's padding. */
private fun Modifier.bleed(gutter: Dp): Modifier = layout { measurable, constraints ->
    val extra = gutter.roundToPx() * 2
    val maxWidth = if (constraints.hasBoundedWidth) constraints.maxWidth + extra else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = maxWidth, maxWidth = maxWidth))
    layout(constraints.maxWidth, placeable.height) { placeable.place(-gutter.roundToPx(), 0) }
}
