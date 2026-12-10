package com.example.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.GitBranch
import com.composables.icons.lucide.GitCommitHorizontal
import com.composables.icons.lucide.Lucide
import com.example.app.data.ApprovalAnswer
import com.example.app.data.ApprovalDto
import com.example.app.data.AttachmentDto
import com.example.app.platform.PickedFile
import com.example.app.platform.rememberFilePicker
import com.composables.icons.lucide.Paperclip
import cx.m42.superizer.kit.ChoiceTile
import com.example.app.i18n.strings
import com.example.app.ui.StatusIcon
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Input
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.textColor

/**
 * The decision block of a workflow's human gate: accept the work, or send it back with a reason.
 *
 * Deliberately not the proposal block next door, because the question is a different one. A
 * proposal asks "commit this diff?" and holds a worker's directory while nobody answers; this asks
 * "is what was asked for done?" and holds only the flow — it can wait for days, and the two
 * outcomes are two ports of a graph rather than two git operations. Which is also why neither
 * button here is a destructive one: a rejection destroys nothing, it starts the next round.
 *
 * Three rules of the surface, all of them the server's and none invented here:
 *
 * * **a rejection needs a text.** The endpoint refuses one without it (HTTP 400), because that
 *   text is handed to the agent verbatim as its next instruction — "rejected" with no reason sends
 *   it to redo the task from scratch. So the button stays disabled until something is typed,
 *   rather than letting the person discover the rule from an error;
 * * **the facts are shown, the prose is not.** Verdict, branch, commit — the same facts the inbox
 *   row carries. The agent's summary is on the run screen, one tap away, and is not repeated here
 *   as several screens of reasoning;
 * * **the links are what the graph attached** — a preview stand, a board, an external report. They
 *   open in the system browser: whatever is behind them is not part of this app.
 *
 * Test tags: `approval:section`, `approval:decided`, `approval:facts`, `approval:message`,
 * `approval:verdict-reason`, `approval:link-<index>`, `approval:approve`, `approval:reject`,
 * `approval:explain`, `approval:comment`, `approval:submit`, `approval:back`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ApprovalDecisionSection(
    approval: ApprovalDto,
    busy: Boolean,
    /** Which half to open with — the card that opened this block already asked the question once. */
    initialMode: String? = null,
    /**
     * What the agent attached for people to look at — screenshots, recordings of the variants it
     * asks about. The inbox passes its row's `request.files`; an approval that carries them itself
     * is the fallback.
     */
    files: List<AttachmentDto> = approval.files,
    /** Downloads one of [files]; null means they cannot be fetched here, and then they are not shown. */
    fetchFile: (suspend (AttachmentDto) -> ByteArray)? = null,
    /**
     * Whether a request repeats who asks and what. False where the page already shows that text
     * right above — the task page, whose description is the question: opening «Ответить» there
     * used to print the same screenful a second time, and push the options out of sight.
     */
    showQuestion: Boolean = true,
    onDecide: (ApprovalAnswer) -> Unit,
) {
    val onApprove: (String?) -> Unit = { onDecide(ApprovalAnswer("approved", it)) }
    val onReject: (String) -> Unit = { onDecide(ApprovalAnswer("rejected", it)) }
    val uriHandler = LocalUriHandler.current
    if (approval.status != "pending") {
        Row(
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.testTag("approval:decided"),
        ) {
            StatusIcon(approval.status)
            Text(
                text = when (approval.status) {
                    "approved" -> strings.approvalApproved
                    "rejected" -> strings.approvalRejected
                    "cancelled" -> strings.approvalCancelled
                    else -> strings.approvalDecided
                },
                variant = TextVariant.Muted,
            )
        }
        return
    }

    var mode by remember(approval.id, initialMode) {
        mutableStateOf(initialMode?.takeIf { it == "approve" || it == "reject" })
    }
    var comment by remember(approval.id) { mutableStateOf("") }

    val attachedFiles: @Composable () -> Unit = {
        if (fetchFile != null && files.isNotEmpty()) RequestFiles(approval.id, files, fetchFile)
    }

    if (approval.isRequest) {
        RequestDecision(approval, busy, mode, { mode = it }, attachedFiles, showQuestion, onDecide)
        return
    }

    // No card and no title of its own: the block opens under the row that already names it, and a
    // frame inside the row's frame read as one box stacked in another.
    Column(
        modifier = Modifier.fillMaxWidth().testTag("approval:section"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        val verdict = approval.runVerdict
        val branch = approval.runBranch?.takeIf { it.isNotBlank() }
        val commit = approval.runCommitSha?.takeIf { it.isNotBlank() }
        if (verdict != null || branch != null || commit != null) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("approval:facts"),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                verdict?.let { Pill(strings.approvalVerdict(passed = it == "pass"), if (it == "pass") Tone.Success else Tone.Danger) }
                branch?.let { Pill(strings.approvalBranch(it), Tone.Muted, icon = Lucide.GitBranch) }
                commit?.let { Pill(strings.approvalCommit(it.take(12)), Tone.Muted, icon = Lucide.GitCommitHorizontal) }
            }
        }
        approval.message?.takeIf { it.isNotBlank() }?.let { message ->
            FoldedText(message, Modifier.testTag("approval:message"), toggleTag = "approval:message-toggle")
        }
        attachedFiles()
        // Only for a `fail`: on a `pass` this is the agent explaining why it is happy, which is
        // prose, and prose does not belong on the surface where a decision is made.
        approval.runVerdictReason?.takeIf { it.isNotBlank() && approval.runVerdict == "fail" }?.let { reason ->
            Text(
                text = reason,
                variant = TextVariant.Small,
                color = Tone.Warn.textColor(),
                modifier = Modifier.testTag("approval:verdict-reason"),
            )
        }
        if (approval.links.isNotEmpty()) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                approval.links.forEachIndexed { index, link ->
                    Button(
                        text = link.label.ifBlank { link.url },
                        onClick = { runCatching { uriHandler.openUri(link.url) } },
                        variant = ButtonVariant.Outline,
                        size = ButtonSize.Sm,
                        leadingIcon = Lucide.ExternalLink,
                        modifier = Modifier.testTag("approval:link-$index"),
                    )
                }
            }
        }

        when (mode) {
            "approve" -> {
                Text(strings.approvalApproveExplain, variant = TextVariant.Muted, modifier = Modifier.testTag("approval:explain"))
                Field(label = strings.approvalCommentLabel) {
                    Input(
                        value = comment,
                        onValueChange = { comment = it },
                        label = strings.approvalCommentLabel,
                        enabled = !busy,
                        singleLine = false,
                        minLines = 2,
                        modifier = Modifier.testTag("approval:comment"),
                    )
                }
                DecisionButtons(
                    submit = if (busy) strings.sending else strings.approvalApproveSubmit,
                    busy = busy,
                    submitEnabled = !busy,
                    onSubmit = { onApprove(comment.trim().takeIf { it.isNotBlank() }) },
                    onBack = { mode = null },
                    tagPrefix = "approval",
                )
            }

            "reject" -> {
                Text(strings.approvalRejectExplain, variant = TextVariant.Muted, modifier = Modifier.testTag("approval:explain"))
                Field(label = strings.approvalRemarksLabel) {
                    Input(
                        value = comment,
                        onValueChange = { comment = it },
                        placeholder = strings.approvalRemarksPlaceholder,
                        label = strings.approvalRemarksLabel,
                        enabled = !busy,
                        singleLine = false,
                        minLines = 3,
                        modifier = Modifier.testTag("approval:comment"),
                    )
                }
                DecisionButtons(
                    submit = if (busy) strings.sending else strings.approvalRejectSubmit,
                    busy = busy,
                    // The server refuses an empty reason; refusing it here means the person never
                    // meets that error.
                    submitEnabled = !busy && comment.isNotBlank(),
                    onSubmit = { onReject(comment.trim()) },
                    onBack = { mode = null },
                    tagPrefix = "approval",
                )
            }

            else -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                Button(
                    text = strings.approvalApprove,
                    onClick = { mode = "approve" },
                    enabled = !busy,
                    modifier = Modifier.testTag("approval:approve"),
                )
                Button(
                    text = strings.approvalReject,
                    onClick = { mode = "reject" },
                    variant = ButtonVariant.Outline,
                    enabled = !busy,
                    modifier = Modifier.testTag("approval:reject"),
                )
            }
        }
    }
}

/**
 * An agent's question to people — who asks, the question, the answers to pick from, and what may
 * go with the answer (text, files, a voice note as an audio file). Everything the server needs is
 * in one [ApprovalAnswer]; uploading the picked files is the API's job.
 *
 * Test tags: `request:section`, `request:asked-by`, `request:question`, `request:option-<key>`,
 * `request:answer`, `request:reject`, `request:comment`, `request:attach`, `request:attached`,
 * plus the shared `approval:submit` / `approval:back`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RequestDecision(
    approval: ApprovalDto,
    busy: Boolean,
    mode: String?,
    onMode: (String?) -> Unit,
    attachedFiles: @Composable () -> Unit,
    showQuestion: Boolean,
    onDecide: (ApprovalAnswer) -> Unit,
) {
    val recommended = approval.options.firstOrNull { it.recommended }?.key
    var option by remember(approval.id) { mutableStateOf(recommended) }
    var comment by remember(approval.id) { mutableStateOf("") }
    var files by remember(approval.id) { mutableStateOf<List<PickedFile>>(emptyList()) }
    val picker = rememberFilePicker(onPicked = { picked -> if (!busy) files = files + picked })
    val allowsFiles = approval.answerKinds.any { it == "files" || it == "voice" }

    // Flat and untitled, like the gate above: the row this opens under already shows the title.
    Column(
        modifier = Modifier.fillMaxWidth().testTag("request:section"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        if (showQuestion) {
            approval.askedBy?.takeIf { it.isNotBlank() }?.let {
                Text(strings.requestAskedBy(it), variant = TextVariant.Muted, modifier = Modifier.testTag("request:asked-by"))
            }
            // A long one is folded — the options and the answer field are what «Ответить» opened
            // this for.
            (approval.question ?: approval.message)?.takeIf { it.isNotBlank() }?.let {
                FoldedText(it, Modifier.testTag("request:question"), toggleTag = "request:question-toggle")
            }
        }
        // Above the options: the variants are what the question is about, and a person picks one
        // after looking, not before.
        attachedFiles()

        when (mode) {
            "approve" -> {
                if (approval.options.isNotEmpty()) {
                    Text(strings.requestPickOption, variant = TextVariant.Small)
                    Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
                        approval.options.forEach { entry ->
                            ChoiceTile(
                                selected = option == entry.key,
                                onClick = { if (!busy) option = entry.key },
                                modifier = Modifier.fillMaxWidth().testTag("request:option-${entry.key}"),
                                padding = Kit.spacing.md,
                            ) {
                                Column {
                                    Text(entry.label)
                                    val note = listOfNotNull(entry.hint, if (entry.recommended) strings.requestRecommended else null)
                                    if (note.isNotEmpty()) Text(note.joinToString(" · "), variant = TextVariant.Muted)
                                }
                            }
                        }
                    }
                } else {
                    Text(strings.requestAnswerExplain, variant = TextVariant.Muted)
                }
                val label = if (approval.options.isEmpty()) strings.requestAnswerLabel else strings.requestCommentLabel
                Field(label = label) {
                    Input(
                        value = comment,
                        onValueChange = { comment = it },
                        label = label,
                        enabled = !busy,
                        singleLine = false,
                        minLines = 2,
                        modifier = Modifier.testTag("request:comment"),
                    )
                }
                if (allowsFiles) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    ) {
                        Button(
                            text = if (approval.answerKinds.contains("files")) strings.requestAttachFile else strings.requestAttachVoice,
                            onClick = { picker.pickFiles() },
                            variant = ButtonVariant.Outline,
                            size = ButtonSize.Sm,
                            leadingIcon = Lucide.Paperclip,
                            enabled = !busy,
                            modifier = Modifier.testTag("request:attach"),
                        )
                        if (files.isNotEmpty()) {
                            Pill(strings.requestAttached(files.size), Tone.Muted, modifier = Modifier.testTag("request:attached"))
                            Button(
                                text = strings.requestClearFiles,
                                onClick = { files = emptyList() },
                                variant = ButtonVariant.Ghost,
                                size = ButtonSize.Sm,
                                enabled = !busy,
                            )
                        }
                    }
                    if (approval.answerKinds.contains("voice")) Text(strings.requestVoiceHint, variant = TextVariant.Muted)
                }
                // The send names the answer it sends: «Да, принять» under a list of variants read as
                // one more confirmation of the same thing, not as the answer itself.
                val chosen = approval.options.firstOrNull { it.key == option }?.label?.takeIf { it.isNotBlank() }
                DecisionButtons(
                    submit = when {
                        busy -> strings.sending
                        chosen != null -> strings.requestSendOption(chosen)
                        else -> strings.approvalApproveSubmit
                    },
                    busy = busy,
                    submitEnabled = !busy && if (approval.options.isNotEmpty()) option != null
                        else comment.isNotBlank() || files.isNotEmpty(),
                    onSubmit = {
                        onDecide(ApprovalAnswer("approved", comment.trim().takeIf { it.isNotBlank() }, option, files))
                    },
                    onBack = { onMode(null) },
                    tagPrefix = "approval",
                )
            }

            "reject" -> {
                Field(label = strings.approvalRemarksLabel) {
                    Input(
                        value = comment,
                        onValueChange = { comment = it },
                        label = strings.approvalRemarksLabel,
                        enabled = !busy,
                        singleLine = false,
                        minLines = 3,
                        modifier = Modifier.testTag("request:comment"),
                    )
                }
                DecisionButtons(
                    submit = if (busy) strings.sending else strings.approvalRejectSubmit,
                    busy = busy,
                    submitEnabled = !busy && comment.isNotBlank(),
                    onSubmit = { onDecide(ApprovalAnswer("rejected", comment.trim())) },
                    onBack = { onMode(null) },
                    tagPrefix = "approval",
                )
            }

            else -> FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                Button(
                    text = strings.requestAnswer,
                    onClick = { onMode("approve") },
                    enabled = !busy,
                    modifier = Modifier.testTag("request:answer"),
                )
                Button(
                    text = strings.approvalReject,
                    onClick = { onMode("reject") },
                    variant = ButtonVariant.Outline,
                    enabled = !busy,
                    modifier = Modifier.testTag("request:reject"),
                )
            }
        }
    }
}

/**
 * The last step of a decision made in place: the one button that sends it, and the way back to the
 * question. Shared by the approval and the proposal blocks, tagged `<prefix>:submit` / `<prefix>:back`.
 * [destructive] is for the one submit that takes something away — resetting a worker's directory.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DecisionButtons(
    submit: String,
    busy: Boolean,
    submitEnabled: Boolean,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
    tagPrefix: String,
    destructive: Boolean = false,
) {
    // Read by the docked bar on every recomposition of its own: it is registered once.
    val submitText by rememberUpdatedState(submit)
    val isBusy by rememberUpdatedState(busy)
    val canSubmit by rememberUpdatedState(submitEnabled)
    val submitAction by rememberUpdatedState(onSubmit)
    val backAction by rememberUpdatedState(onBack)
    val buttons: @Composable (docked: Boolean) -> Unit = { docked ->
        Row(
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                text = submitText,
                onClick = { submitAction() },
                variant = if (destructive) ButtonVariant.Destructive else ButtonVariant.Default,
                enabled = canSubmit,
                loading = isBusy,
                // In the bar the send takes the width: its label may name the chosen answer.
                modifier = (if (docked) Modifier.weight(1f, fill = false) else Modifier).testTag("$tagPrefix:submit"),
            )
            Button(
                text = strings.back,
                onClick = { backAction() },
                variant = ButtonVariant.Ghost,
                enabled = !isBusy,
                modifier = Modifier.testTag("$tagPrefix:back"),
            )
        }
    }
    // Pinned to the bottom of the screen when the screen has a dock: on a long form the send was
    // a scroll away from wherever the reader happened to be. In place otherwise.
    if (!Docked { buttons(true) }) buttons(false)
}

/**
 * The agent's files on its question, as the task screen shows a task's: a strip of cards, and the
 * same viewer on a tap — with «Поделиться», because a variant is often decided in a chat with
 * other people, and without «Удалить», because these are the agent's.
 *
 * Tags: `request:files`, plus the gallery's and the viewer's own.
 */
@Composable
private fun RequestFiles(
    approvalId: String,
    files: List<AttachmentDto>,
    fetchFile: suspend (AttachmentDto) -> ByteArray,
) {
    val loader = rememberAttachmentLoader(approvalId, fetch = fetchFile)
    var viewing by remember(approvalId) { mutableStateOf<AttachmentDto?>(null) }
    Column(modifier = Modifier.fillMaxWidth().testTag("request:files")) {
        AttachmentGallery(attachments = files, onOpen = { viewing = it }, loadBytes = loader::bytesOf)
    }
    viewing?.let { attachment ->
        AttachmentViewer(attachments = files, initial = attachment, loader = loader, onClose = { viewing = null })
    }
}

/**
 * A text that is cut to its first few paragraphs when long, with «Показать полностью» to unfold it —
 * the same fold as a run's instruction.
 */
@Composable
private fun FoldedText(text: String, modifier: Modifier, toggleTag: String) {
    var expanded by remember(text) { mutableStateOf(false) }
    val long = text.length > DECISION_FOLD_CHARS
    Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs)) {
        Text(if (long && !expanded) text.take(DECISION_FOLD_CHARS).trimEnd() + "…" else text, modifier = modifier)
        if (long) {
            Button(
                text = if (expanded) strings.runInstructionCollapse else strings.runInstructionExpand,
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag(toggleTag),
                variant = ButtonVariant.Link,
                size = ButtonSize.Sm,
            )
        }
    }
}

/** Where a question or a gate's message is cut when folded: a short paragraph, not a screenful. */
private const val DECISION_FOLD_CHARS = 280
