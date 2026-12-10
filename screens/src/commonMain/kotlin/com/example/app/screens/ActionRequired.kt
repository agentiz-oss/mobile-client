package com.example.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Bell
import com.composables.icons.lucide.BellOff
import com.composables.icons.lucide.Clock
import com.composables.icons.lucide.Lucide
import com.example.app.data.ApprovalAnswer
import com.example.app.data.ApprovalDto
import com.example.app.data.AttachmentDto
import com.example.app.data.InboxActionDto
import com.example.app.data.InboxItemDto
import com.example.app.data.InteractionDto
import com.example.app.data.ProposalDto
import com.example.app.data.Session
import com.example.app.format.formatRemaining
import com.example.app.format.formatWaiting
import com.example.app.i18n.strings
import com.example.app.ui.LocalAgentizHost
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalContentColor
import cx.m42.superizer.kit.SectionTitle
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.color
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.softColor
import cx.m42.superizer.kit.textColor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * "What has to be done" — the block a run's and a task's screen lead with.
 *
 * The inbox answers "what is waiting for me at all"; this answers the same question for the one
 * thing the reader already has open, and it is the only place on those screens where the decision
 * is made. A run used to state its predicament as a status word ("waiting for review") with the
 * actual controls further down the page, past the result, in a block a first-time reader does not
 * recognise as a decision — and for the states with no obvious remedy (a review of an empty diff, a
 * run that just failed) there was nothing at all.
 *
 * Everything it renders — the badge, the sentence explaining what each button does, the buttons —
 * comes from the server's projection (`InboxItem`), so the client never invents its own account of
 * a server-side state machine. What lives here is only the dispatch: which endpoint a key calls,
 * and which of them expand a form in place instead.
 *
 * Test tags: `action:section`, `action:error`, and those of [ActionRequiredCard].
 */
@Composable
fun ActionRequiredSection(
    session: Session,
    items: List<InboxItemDto>,
    /** Where "open the run" goes. Absent on the run screen — the server drops that action there. */
    onOpenRun: (InboxItemDto) -> Unit = {},
    /** Called after anything is decided: the host reloads and the item disappears on its own. */
    onChanged: () -> Unit,
    modifier: Modifier = Modifier,
    /** False where the page already shows a request's question — see [ApprovalDecisionSection]. */
    showRequestText: Boolean = true,
) {
    if (items.isEmpty()) return
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val host = LocalAgentizHost.current
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    var expandedId by remember { mutableStateOf<String?>(null) }
    var expandedMode by remember { mutableStateOf<String?>(null) }
    var interaction by remember { mutableStateOf<InteractionDto?>(null) }
    var proposal by remember { mutableStateOf<ProposalDto?>(null) }
    var approval by remember { mutableStateOf<ApprovalDto?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }
    var busyId by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    /** Same laziness as the inbox: the entity behind a row is fetched when the row is opened. */
    fun expand(item: InboxItemDto, mode: String) {
        if (expandedId == item.id && expandedMode == mode) {
            expandedId = null
            return
        }
        expandedId = item.id
        expandedMode = mode
        interaction = null
        proposal = null
        approval = null
        // The notification panel loads its own policy; there is no entity of the row to wait for.
        if (mode == "notify") {
            loadingDetail = false
            return
        }
        loadingDetail = true
        scope.launch {
            try {
                when {
                    item.interactionId != null -> interaction = api.interaction(session.token, item.interactionId!!)
                    item.proposalId != null -> proposal = api.proposals(session.token).firstOrNull { it.id == item.proposalId }
                    // A decision has no entity to load beside it: the request itself is the entity,
                    // and it is fetched by id like the other two rather than reconstructed from the
                    // row, so the person decides on what the server currently says.
                    item.approvalId != null -> approval = api.approval(session.token, item.approvalId!!)
                }
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                loadingDetail = false
            }
        }
    }

    fun submit(item: InboxItemDto, call: suspend () -> Unit) {
        if (busyId != null) return
        busyId = item.id
        scope.launch {
            try {
                call()
                expandedId = null
                expandedMode = null
                error = null
                // The counters beside the apps count this row; they must not wait for their own poll.
                host.refreshSummary()
                onChanged()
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
        val taskId = item.taskId
        val runId = item.runId
        when (action.key) {
            "answer", "approve", "reject" -> expand(item, action.key)
            // Same exit as in the inbox: a reminder nobody will ever resolve can be closed by
            // reading it, here too, or the row would come back the moment the screen reloads.
            "dismiss" -> submit(item) { api.dismissInboxItem(session.token, item.id) }
            "restore" -> submit(item) { api.restoreInboxItem(session.token, item.id) }
            "rerun" -> if (taskId != null) submit(item) { api.runTask(session.token, taskId) }
            "apply_diff" -> if (taskId != null && runId != null) {
                submit(item) { api.applyRunDiff(session.token, taskId, runId) }
            }
            "open_run" -> onOpenRun(item)
            "open_url" -> item.url?.let { runCatching { uriHandler.openUri(it) } }
            else -> Unit
        }
    }

    Column(
        modifier = modifier.fillMaxWidth().testTag("action:section"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        SectionTitle(
            if (items.size == 1) strings.actionRequiredTitle
            else strings.actionRequiredTitleCount(items.size),
        )
        error?.let { message ->
            Text(
                text = message,
                variant = TextVariant.Small,
                color = Kit.colors.destructive,
                modifier = Modifier.testTag("action:error"),
            )
        }
        items.forEach { item ->
            val open = expandedId == item.id
            ActionRequiredCard(
                item = item,
                busy = busyId == item.id,
                expanded = open,
                loadingDetail = open && loadingDetail,
                interaction = if (open) interaction else null,
                proposal = if (open) proposal else null,
                approval = if (open) approval else null,
                mode = if (open) expandedMode else null,
                showRequestText = showRequestText,
                fetchFile = item.taskId?.let { taskId ->
                    { file: AttachmentDto -> api.downloadAttachment(session.token, file.taskId ?: taskId, file.id) }
                },
                onAction = { action -> act(item, action) },
                onAnswer = { answerAction, content ->
                    val interactionId = item.interactionId
                    if (interactionId != null) {
                        submit(item) { api.answerInteraction(session.token, interactionId, answerAction, content) }
                    }
                },
                onApprove = { revision, branch, message ->
                    val proposalId = item.proposalId
                    if (proposalId != null) {
                        submit(item) { api.approveProposal(session.token, proposalId, revision, branch, message) }
                    }
                },
                onReject = { revision ->
                    val proposalId = item.proposalId
                    if (proposalId != null) {
                        submit(item) { api.rejectProposal(session.token, proposalId, revision) }
                    }
                },
                onDecideApproval = { answer ->
                    val approvalId = item.approvalId
                    if (approvalId != null) {
                        submit(item) { api.answerApproval(session.token, approvalId, item.taskId, answer) }
                    }
                },
                onOpenNotify = { expand(item, "notify") },
                notifyPanel = {
                    InboxNotifySection(
                        session = session,
                        item = item,
                        onChanged = onChanged,
                        onOpenAllSettings = host::openNotifications,
                    )
                },
            )
        }
    }
}

/**
 * One thing to settle, as a card rather than as an inbox row: here it is not one of a list of
 * twenty but the reason the reader is on this page, so it gets the tint of its severity, the whole
 * explanation instead of a clamped line, and its buttons right under that explanation.
 *
 * Something broken (a failed push or reset, a failed run, a worker that is signed out) wears the
 * danger tone; everything else wears the "this needs a person" one.
 *
 * Test tags: `action:card-<item id>`, `action:badge`, `action:waiting`, `action:headline`,
 * `action:facts`, `action:explain`, `action:deadline`, `action:notify`, `action:do-<action key>`,
 * `action:detail-loading`, `action:decided` — plus those of the block it expands into.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionRequiredCard(
    item: InboxItemDto,
    busy: Boolean = false,
    expanded: Boolean = false,
    loadingDetail: Boolean = false,
    interaction: InteractionDto? = null,
    proposal: ProposalDto? = null,
    approval: ApprovalDto? = null,
    mode: String? = null,
    showRequestText: Boolean = true,
    onAction: (InboxActionDto) -> Unit,
    onAnswer: (action: String, content: JsonObject?) -> Unit = { _, _ -> },
    onApprove: (revision: Int, targetBranch: String?, commitMessage: String?) -> Unit = { _, _, _ -> },
    onReject: (revision: Int) -> Unit = {},
    /** The human gate: `approved`/`rejected` plus the text, which is mandatory for a rejection. */
    onDecideApproval: (ApprovalAnswer) -> Unit = {},
    /** Downloads one of the files an agent attached to its request; null hides them. */
    fetchFile: (suspend (AttachmentDto) -> ByteArray)? = null,
    onOpenNotify: (() -> Unit)? = null,
    notifyPanel: (@Composable () -> Unit)? = null,
) {
    val broken = item.kind == "push_failed" || item.kind == "reset_failed" || item.kind == "run_failed" ||
        item.kind == "harness_auth"
    val tone = if (broken) Tone.Danger else Tone.Running
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Kit.shapes.xl)
            .background(Kit.colors.card)
            .background(tone.softColor())
            .border(1.dp, tone.color(), Kit.shapes.xl)
            .padding(Kit.spacing.lg)
            .testTag("action:card-${item.id}"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        CompositionLocalProvider(LocalContentColor provides Kit.colors.onCard) {
            Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                ) {
                    StatusBadge(item.badge, tone, Modifier.testTag("action:badge"))
                    formatWaiting(item.waitingSince)?.let { age ->
                        Text(strings.waitingFor(age), variant = TextVariant.Muted, modifier = Modifier.testTag("action:waiting"))
                    }
                }
                Text(item.headline, variant = TextVariant.Large, modifier = Modifier.testTag("action:headline"))
                item.facts?.takeIf { it.isNotBlank() }?.let { facts ->
                    Text(facts, variant = TextVariant.Muted, modifier = Modifier.testTag("action:facts"))
                }
            }
            // The sentence that turns a state into a choice. Never clamped here: this is the page
            // the reader opened *because* something is wrong with it.
            item.explain?.takeIf { it.isNotBlank() }?.let { explain ->
                Text(explain, modifier = Modifier.testTag("action:explain"))
            }
            formatRemaining(item.expiresAt)?.let { left ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                ) {
                    Icon(Lucide.Clock, contentDescription = null, size = 16.dp, tint = Tone.Warn.textColor())
                    Text(
                        text = strings.answerAwaitedFor(left),
                        variant = TextVariant.Small,
                        color = Tone.Warn.textColor(),
                        modifier = Modifier.testTag("action:deadline"),
                    )
                }
            }
            if (item.actions.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                ) {
                    item.actions.forEach { action ->
                        Button(
                            // «Понятно», as in the inbox: read, and off the list.
                            text = if (action.key == "dismiss") strings.inboxSwipeDismiss else action.label,
                            onClick = { onAction(action) },
                            enabled = !busy,
                            loading = busy && action.style == "primary",
                            // The server's `danger` marks the way that leads to a loss (a reject),
                            // but the button here only opens the confirming step — the destructive
                            // fill belongs to that step, not to the door to it.
                            variant = if (action.style == "primary") ButtonVariant.Default else ButtonVariant.Outline,
                            modifier = Modifier.testTag("action:do-${action.key}"),
                        )
                    }
                }
            }
            // The same line the inbox row carries: how this event is delivered, and the way to
            // change it. One wording, one panel, wherever the row is drawn.
            item.notify?.let { notify ->
                val off = notify.push == "off"
                val color = if (off) Tone.Warn.textColor() else Kit.colors.mutedForeground
                Row(
                    modifier = Modifier
                        .then(if (onOpenNotify != null) Modifier.kitClickable(shape = Kit.shapes.sm, onClick = onOpenNotify) else Modifier)
                        .testTag("action:notify"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                ) {
                    Icon(if (off) Lucide.BellOff else Lucide.Bell, contentDescription = null, size = 16.dp, tint = color)
                    Text(
                        text = if (onOpenNotify != null) strings.notifyConfigure(notify.label) else notify.label,
                        variant = TextVariant.Small,
                        color = color,
                    )
                }
            }
            if (expanded) {
                Separator()
                when {
                    mode == "notify" && notifyPanel != null -> notifyPanel()
                    loadingDetail -> Column(
                        modifier = Modifier.testTag("action:detail-loading"),
                        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    ) {
                        repeat(2) { Skeleton(Modifier.fillMaxWidth().height(40.dp)) }
                    }
                    interaction != null -> InteractionCard(interaction = interaction, busy = busy, onAnswer = onAnswer)
                    proposal != null -> ProposalReviewSection(
                        proposal = proposal,
                        busy = busy,
                        initialMode = mode?.takeIf { it == "approve" || it == "reject" },
                        onApprove = onApprove,
                        onReject = onReject,
                    )
                    approval != null -> ApprovalDecisionSection(
                        approval = approval,
                        busy = busy,
                        initialMode = mode?.takeIf { it == "approve" || it == "reject" },
                        files = item.request?.files.orEmpty().ifEmpty { approval.files },
                        fetchFile = fetchFile,
                        showQuestion = showRequestText,
                        onDecide = onDecideApproval,
                    )
                    else -> Text(strings.actionAlreadyDecided, variant = TextVariant.Muted, modifier = Modifier.testTag("action:decided"))
                }
            }
        }
    }
}
