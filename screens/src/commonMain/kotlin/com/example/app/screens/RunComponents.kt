package com.example.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronDown
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.CircleAlert
import com.composables.icons.lucide.List
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.TriangleAlert
import com.example.app.data.DiffDto
import com.example.app.data.InteractionDto
import com.example.app.data.LogEntryDto
import com.example.app.data.RunDto
import com.example.app.data.RunInstructionDto
import com.example.app.data.RunUsageDto
import com.example.app.data.StageDto
import com.example.app.diff.FileDiff
import com.example.app.diff.UnifiedPatchParser
import com.example.app.format.formatCostUsd
import com.example.app.format.formatLogTimestamp
import com.example.app.format.formatTimestamp
import com.example.app.format.formatTokens
import com.example.app.format.stageUsage
import com.example.app.format.totalTokens
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.i18n.strings
import com.example.app.ui.ACTIVE_RUN_STATES
import com.example.app.ui.MetaChip
import com.example.app.ui.statusTone
import cx.m42.superizer.kit.Alert
import cx.m42.superizer.kit.AlertVariant
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.DarkKitColors
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.IconTile
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.SectionTitle
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Terminal
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.byWindow
import cx.m42.superizer.kit.color
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.softColor
import cx.m42.superizer.kit.textColor
import cx.m42.superizer.kit.textStyles
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * The task a run belongs to, as the way into it.
 *
 * A run reached from the board, the activity feed or a notification is otherwise a dead end:
 * everything the run itself does not carry — the description the agent was given, the discussion,
 * the other attempts — lives on the task, and the only route there was the project list.
 *
 * [taskTitle] and [projectName] come from the server and are both absent against one that predates
 * them (and in a run cached by an older build). The row is shown regardless: the destination exists
 * either way, and only its label is the poorer for it.
 */
@Composable
fun TaskLinkRow(taskTitle: String?, projectName: String?, onClick: () -> Unit) {
    val title = taskTitle?.takeIf { it.isNotBlank() }
    Panel(modifier = Modifier.fillMaxWidth().testTag("run:task-link"), onClick = onClick) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        ) {
            IconTile(Lucide.List, Tone.Brand)
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val context = listOfNotNull(
                    strings.runTaskWord,
                    projectName?.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Text(text = context, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = title ?: strings.runOpenTask,
                    style = Kit.textStyles.label,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
        }
    }
}

/**
 * What the run was asked to do, above what it answered.
 *
 * A run's page used to open with the task's *title* and go straight to the agent's output, which
 * for a task called "выполни" left no way to tell what the run was about at all. The server
 * resolves the instruction to the comment the run was triggered from, or to the task's description
 * when there was no such comment ([RunInstructionDto.source] says which), so this block is the
 * question the whole page is an answer to.
 *
 * Folded past a few lines: an instruction can be a page of prose, and pushing the result off the
 * screen to show it in full would trade one unreadable page for another.
 */
@Composable
fun InstructionCard(instruction: RunInstructionDto) {
    var expanded by remember(instruction.body) { mutableStateOf(false) }
    val long = instruction.body.length > INSTRUCTION_FOLD_CHARS

    val origin = listOfNotNull(
        if (instruction.source == "comment") strings.runInstructionFromComment
        else strings.runInstructionFromTask,
        instruction.authorName?.takeIf { it.isNotBlank() },
        formatTimestamp(instruction.createdAt),
    ).joinToString(" · ")

    Panel(
        modifier = Modifier.fillMaxWidth().testTag("run:instruction"),
        title = strings.runInstructionTitle,
        description = origin,
        gap = Kit.spacing.sm,
    ) {
        val shown = if (long && !expanded) instruction.body.take(INSTRUCTION_FOLD_CHARS).trimEnd() + "…" else instruction.body
        MarkdownText(text = shown)
        if (long) {
            Button(
                text = if (expanded) strings.runInstructionCollapse else strings.runInstructionExpand,
                onClick = { expanded = !expanded },
                modifier = Modifier.testTag("run:instruction-toggle"),
                variant = ButtonVariant.Link,
                size = ButtonSize.Sm,
            )
        }
    }
}

/** Where an instruction is cut when folded — a few paragraphs, not a screenful. */
private const val INSTRUCTION_FOLD_CHARS = 400

/**
 * The full record of one pipeline run: its stages, its log trace and the worker's final answer.
 *
 * The page is ordered by how much a reader needs each part: what happened (cost, a failure's
 * reason), then what is being asked of them (a pending question), then what the agent actually
 * wrote, and only then the machinery — the log and the raw worker payload, both folded. The trace
 * used to sit in the middle of the page, between the stages and their summary, which put a
 * scrollbox of debug lines between a person and the two paragraphs they came to read.
 *
 * [onAnswerInteraction] is what makes a paused run actionable from its own page — without it the
 * questions are still shown, but read-only, which is all a finished run's history needs.
 *
 * One column of sections, meant to sit in a page (or in the main column of a record); the parts
 * that are wider than prose by nature — the diff, the log — take whatever width that gives them.
 */
@Composable
fun RunResult(
    run: RunDto,
    interactionBusyId: String? = null,
    onAnswerInteraction: ((InteractionDto, String, JsonObject?) -> Unit)? = null,
) {
    // Which folded sections the reader has opened. Keyed by the run, so opening the log on one run
    // does not open it on the next one shown in the same slot.
    val opened = remember(run.id) { mutableStateMapOf<String, Boolean>() }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("run:result"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.xl),
    ) {
        Section {
            SectionTitle(strings.runResultTitle)
            // No status badge here: the page heads itself with a fact strip that already says
            // «Статус», and the two sat one under the other. The spend stays, because it is the
            // breakdown that strip has no room for — the in/out/cache split and the price estimate.
            run.usage?.takeIf { totalTokens(it) > 0 }?.let { usage -> UsageStrip(usage) }

            // Directly under the heading, not at the foot of the page: the reason is the first
            // thing wanted from a failed run, and it used to be below every stage and log.
            run.errorMessage?.takeIf { it.isNotBlank() }?.let { failure -> FailureBlock(failure) }
        }

        if (run.interactions.isNotEmpty()) {
            Section {
                SectionTitle(strings.runQuestionsTitle)
                run.interactions.forEach { interaction ->
                    if (interaction.status == "pending" && onAnswerInteraction != null) {
                        InteractionCard(
                            interaction = interaction,
                            busy = interactionBusyId == interaction.id,
                            onAnswer = { action, content -> onAnswerInteraction(interaction, action, content) },
                        )
                    } else {
                        AnsweredInteractionRow(interaction)
                    }
                }
            }
        }

        if (run.stages.isNotEmpty()) {
            Section {
                SectionTitle(strings.runStagesTitle)
                run.stages.forEachIndexed { index, stage -> StageCard(index, stage) }
            }
        }

        // The worker builds this by gluing the stages' own text together, so on the common
        // single-stage pipeline it is the paragraph directly above it, once more. Shown only when
        // it says something the stages did not — never dropped when there is any doubt, because on
        // a run whose stages left no prose it is the only account of what happened.
        val summary = run.resultSummary?.takeIf { it.isNotBlank() }
        if (summary != null && !summaryRepeatsStages(summary, run.stages)) {
            Section {
                SectionTitle(strings.runWorkerSummaryTitle)
                Panel(modifier = Modifier.fillMaxWidth().testTag("run:summary")) {
                    MarkdownText(text = summary)
                }
            }
        }

        run.diff?.let { diff -> DiffSection(diff) }

        if (run.logs.isNotEmpty()) {
            val open = opened[LOG_SECTION] == true
            val live = run.status in ACTIVE_RUN_STATES
            CollapsibleSection(
                title = strings.runLogTitle,
                note = logCountLabel(run.logs.size),
                expanded = open,
                onToggle = { opened[LOG_SECTION] = !open },
                tag = "run:log-toggle",
                // Folded, a running run would show no sign of life at all — the log is the only
                // thing moving while a stage works. Its newest line stays out, and only while
                // that is true.
                folded = if (live) {
                    {
                        Box(Modifier.testTag("run:log-tail")) {
                            LogLine(run.logs.last(), pageLogInk(), showTime = false)
                        }
                    }
                } else {
                    null
                },
            ) {
                LogTrace(logs = run.logs, live = live)
            }
        }

        run.workerResult?.let { result ->
            val open = opened[WORKER_RESULT_SECTION] == true
            CollapsibleSection(
                title = strings.runRawResultTitle,
                note = "JSON",
                expanded = open,
                onToggle = { opened[WORKER_RESULT_SECTION] = !open },
                tag = "run:raw-toggle",
            ) {
                // Worker result schemas may evolve independently. Show the complete JSON the server
                // persisted rather than silently dropping fields the client does not know yet — as a
                // tree, because "complete" here regularly means hundreds of lines.
                JsonViewer(element = result, rootLabel = strings.runRawResultLabel)
            }
        }
    }
}

private const val LOG_SECTION = "logs"
private const val WORKER_RESULT_SECTION = "workerResult"

/** A heading and what belongs under it, closer to each other than to the next section. */
@Composable
private fun Section(content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        content()
    }
}

/** The run's spend as chips: the total first and filled, the split and the estimate after it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun UsageStrip(usage: RunUsageDto) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().testTag("run:usage"),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Pill(strings.tokensTotal(formatTokens(totalTokens(usage))))
        MetaChip(strings.tokensInput(formatTokens(usage.inputTokens)))
        MetaChip(strings.tokensOutput(formatTokens(usage.outputTokens)))
        MetaChip(strings.tokensCache(formatTokens(usage.cacheReadTokens + usage.cacheWriteTokens)))
        usage.estimatedCostUsd?.takeIf { it > 0 }?.let { MetaChip(formatCostUsd(it)) }
    }
}

/**
 * Why the run failed, in the server's own words. Not a kit `Notice`: that needs a title and an
 * action, and this is one sentence whose only job is to be seen first and be copyable.
 */
@Composable
private fun FailureBlock(message: String) {
    val shape = Kit.shapes.lg
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("run:error")
            .clip(shape)
            .background(Tone.Danger.softColor())
            .padding(Kit.spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        Icon(Lucide.CircleAlert, contentDescription = null, size = 18.dp, tint = Tone.Danger.textColor())
        SelectionContainer(modifier = Modifier.weight(1f)) {
            Text(text = message, variant = TextVariant.Small, color = Tone.Danger.textColor())
        }
    }
}

/**
 * Whether «Итог воркера» would only repeat the stages above it.
 *
 * The worker's summary is `"- " + each stage's text`, joined by newlines
 * (`worker/src/agentiz_worker/main.py`), so the two are the same words in the same order and differ
 * only by that bullet and by where the lines break. Compared with both removed: anything the worker
 * added of its own — a line no stage produced, a summary written instead of the stages' text —
 * leaves a difference and the section is shown.
 */
fun summaryRepeatsStages(summary: String, stages: List<StageDto>): Boolean {
    val responses = stages.mapNotNull { agentResponse(it) }
    if (responses.isEmpty()) return false
    return skeleton(summary) == skeleton(responses.joinToString(""))
}

/** The text with everything the joining could have changed taken out: bullets and whitespace. */
private fun skeleton(text: String): String =
    text.filterNot { it.isWhitespace() || it == '-' || it == '*' || it == '•' }

/** What the agent said at the end of a stage, if it said anything. */
fun agentResponse(stage: StageDto): String? = (stage.output as? JsonObject)
    ?.get("agentResponse")
    ?.jsonPrimitive
    ?.contentOrNull
    ?.takeIf { it.isNotBlank() }

/** "3 строки" — a count a person reads, so the folded log says how much is behind it. */
fun logCountLabel(count: Int): String = strings.logLines(count)

/**
 * A section that is a header until it is asked for: the log and the raw worker payload are both
 * reference material, and both are long enough to be the whole screen when they are not.
 * [folded] is what stays under the header while it is closed.
 */
@Composable
private fun CollapsibleSection(
    title: String,
    note: String?,
    expanded: Boolean,
    onToggle: () -> Unit,
    tag: String,
    folded: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(tag)
                .kitClickable(shape = Kit.shapes.md, onClick = onToggle)
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = Kit.spacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            Icon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                size = 16.dp,
                tint = Kit.colors.mutedForeground,
            )
            Text(text = title, variant = TextVariant.Large)
            if (note != null) Text(text = note, variant = TextVariant.Muted)
        }
        if (expanded) content() else folded?.invoke()
    }
}

/**
 * «Изменения» — what the run did to the code, rendered from the same unified patch the dashboard
 * shows. Wording and badge order follow `AgentizRunDetail.tsx` so the two clients read alike; what
 * the web has and this deliberately does not is the apply/approve buttons (a separate feature with
 * its own rights).
 *
 * The side-by-side form needs a wide window, so its switch exists only on `Expanded`, where it is
 * also the default; narrower, the diff is unified and there is nothing to choose.
 */
@Composable
fun DiffSection(diff: DiffDto) {
    // Parsed once per patch, not per recomposition — a live run polls every two seconds.
    val files = remember(diff.patch) {
        diff.patch?.let { UnifiedPatchParser.parse(it) } ?: emptyList()
    }
    // Files a reader has toggled; anything untouched falls back to "only the first is open", so
    // a ten-file patch does not unroll into one endless page.
    val toggled = remember(diff.patch) { mutableStateMapOf<Int, Boolean>() }
    val palette = DiffPalette.current()

    val wide = LocalWindowClass.current == WindowClass.Expanded
    // The reader's own choice of layout; null until they make one. Not keyed to the patch: it is a
    // way of reading, and it should survive the next poll and the next run.
    var splitChoice by remember { mutableStateOf<Boolean?>(null) }
    val split = wide && (splitChoice ?: true)

    Column(
        modifier = Modifier.fillMaxWidth().testTag("diff:section"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        SectionTitle(
            title = strings.diffTitle,
            action = if (wide && files.isNotEmpty()) {
                {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Chip(diffWords.unified, selected = !split, onClick = { splitChoice = false }, modifier = Modifier.testTag("diff:layout-unified"))
                        Chip(diffWords.split, selected = split, onClick = { splitChoice = true }, modifier = Modifier.testTag("diff:layout-split"))
                    }
                }
            } else {
                null
            },
        )

        val stats = diff.stats
        val fileCount = stats?.files ?: files.size
        val insertions = stats?.insertions ?: files.sumOf { it.additions }
        val deletions = stats?.deletions ?: files.sumOf { it.deletions }
        BasicText(
            text = buildAnnotatedString {
                append(strings.diffFrom(diff.baseSha?.take(12) ?: "—", fileCount))
                withStyle(SpanStyle(color = palette.addedText)) { append("+$insertions") }
                append(" ")
                withStyle(SpanStyle(color = palette.deletedText)) { append("−$deletions") }
                val appliedAt = formatTimestamp(diff.appliedAt)
                append(
                    if (appliedAt != null) {
                        strings.diffApplied(appliedAt, diff.appliedCommitSha?.take(12) ?: "")
                    } else {
                        strings.diffNotPushed
                    },
                )
            },
            style = Kit.typography.muted.copy(color = Kit.colors.mutedForeground),
            modifier = Modifier.testTag("diff:summary"),
        )

        if (diff.truncated) {
            Alert(
                title = strings.diffTruncated,
                modifier = Modifier.testTag("diff:truncated"),
                variant = AlertVariant.Warning,
                icon = Lucide.TriangleAlert,
            )
        }

        if (files.isEmpty() && diff.patch != null) {
            Text(text = strings.diffEmpty, variant = TextVariant.Muted, modifier = Modifier.testTag("diff:empty"))
        }

        files.forEachIndexed { index, file ->
            FileDiffCard(
                index = index,
                file = file,
                expanded = toggled[index] ?: (index == 0),
                onToggle = { toggled[index] = !(toggled[index] ?: (index == 0)) },
                split = split,
                palette = palette,
            )
        }
    }
}

/** One file of the patch: a header that folds the body, so a long patch stays a list of names. */
@Composable
private fun FileDiffCard(
    index: Int,
    file: FileDiff,
    expanded: Boolean,
    onToggle: () -> Unit,
    split: Boolean,
    palette: DiffPalette,
) {
    val shape = Kit.shapes.lg
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Kit.colors.card)
            .border(1.dp, Kit.colors.border, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("diff:file-$index")
                .background(Kit.colors.muted)
                .kitClickable(onClick = onToggle)
                .defaultMinSize(minHeight = 44.dp)
                .padding(horizontal = Kit.spacing.md, vertical = Kit.spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            Icon(
                if (expanded) Lucide.ChevronDown else Lucide.ChevronRight,
                contentDescription = null,
                size = 16.dp,
                tint = Kit.colors.mutedForeground,
            )
            Text(text = file.path, variant = TextVariant.Mono, modifier = Modifier.weight(1f))
            Text(text = "+${file.additions}", variant = TextVariant.Small, color = palette.addedText)
            Text(text = "−${file.deletions}", variant = TextVariant.Small, color = palette.deletedText)
        }
        if (expanded) {
            Separator()
            SelectionContainer {
                DiffViewer(
                    fileDiff = file,
                    modifier = Modifier.padding(vertical = 2.dp).testTag("diff:body-$index"),
                    palette = palette,
                    split = split,
                )
            }
        }
    }
}

/**
 * One stage: who ran it, how it ended, what it spent — and, in full, what the agent wrote.
 *
 * A panel of its own: a pipeline of three stages used to run together into one column of prose with
 * a status word floating in it, and the agent's own text is the part of this page most worth
 * reading.
 */
@Composable
private fun StageCard(index: Int, stage: StageDto) {
    Panel(modifier = Modifier.fillMaxWidth().testTag("run:stage-$index"), gap = Kit.spacing.md) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(text = stage.role, style = Kit.textStyles.label.copy(fontWeight = FontWeight.SemiBold))
                // The stage's own spend (last attempt) and the model it actually ran on — the
                // dashboard shows the same pair beside each stage, from the same `output.usage` block.
                val usage = remember(stage.output) { stageUsage(stage.output) }
                if (usage != null && totalTokens(usage) > 0) {
                    Text(
                        text = listOfNotNull(strings.tokensShort(formatTokens(totalTokens(usage))), usage.model)
                            .joinToString(" · "),
                        variant = TextVariant.Muted,
                        modifier = Modifier.testTag("run:stage-usage-$index"),
                    )
                }
            }
            StatusBadge(strings.stageState(stage.status) ?: stage.status, statusTone(stage.status))
        }

        stage.errorMessage?.takeIf { it.isNotBlank() }?.let { message ->
            Text(text = message, variant = TextVariant.Small, color = Tone.Danger.textColor())
        }

        val output = stage.output
        val response = remember(output) { agentResponse(stage) }
        if (response != null) {
            // What the agent said at the end of the stage — its whole report, Markdown and all.
            MarkdownText(text = response)
        } else if (output != null) {
            // No prose from the agent — whatever the stage did leave behind, foldable.
            JsonViewer(element = output, rootLabel = strings.runStageOutputLabel)
        }
    }
}

/**
 * The run's process trace: a level filter over the lines, and the lines themselves in the kit's
 * terminal block.
 *
 * Which level is being read is deliberately *not* keyed to the run and not remembered anywhere
 * else — it is a way of looking at the page currently open, and a filter still in force when the
 * next run is opened would hide lines nobody asked to hide.
 */
@Composable
private fun LogTrace(logs: List<LogEntryDto>, live: Boolean) {
    var picked by remember { mutableStateOf<String?>(null) }
    val levels = remember(logs) { logLevelCounts(logs) }
    // A level the trace no longer contains cannot stay selected: the log grows while a run is
    // live, and an early page of it may carry levels the tail does not.
    val selected = picked?.takeIf { level -> levels.any { it.first == level } }
    val shown = remember(logs, selected) {
        if (selected == null) logs else logs.filter { it.level == selected }
    }
    // A wide window has room for the moment of every line beside it; a phone gets it on a tap.
    val showTime = LocalWindowClass.current == WindowClass.Expanded

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        // Only the levels this run actually emitted, so the filter never offers a choice that
        // empties the box. A single-level trace gets no filter at all — there is nothing to pick.
        if (levels.size > 1) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Chip(
                    text = strings.logLevelAll,
                    selected = selected == null,
                    onClick = { picked = null },
                    modifier = Modifier.testTag("run:log-level-all"),
                    count = logs.size,
                )
                levels.forEach { (level, count) ->
                    Chip(
                        text = logLevelLabel(level),
                        selected = selected == level,
                        // Tapping the active level returns to "все": the way back has to be where
                        // the way in was, not only on a chip at the far left of a scrolled row.
                        onClick = { picked = if (selected == level) null else level },
                        modifier = Modifier.testTag("run:log-level-$level"),
                        count = count,
                        dot = logLevelTone(level),
                    )
                }
            }
        }

        Terminal(
            title = logCountLabel(shown.size),
            modifier = Modifier.testTag("run:log"),
            live = live,
        ) {
            val ink = terminalLogInk()
            // Keep the process trace selectable: workers can emit details that need to be copied
            // into an issue or a reply. SelectionContainer provides the native copy action on touch
            // devices and Cmd/Ctrl+C support on desktop.
            SelectionContainer {
                Column(
                    // A trace of a few hundred debug lines would otherwise push the rest of the
                    // page out of reach. Capped and given its own scroll, the log stays inspectable
                    // without becoming the whole page; heightIn means a short log still shrinks.
                    // A taller window affords a taller box.
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = byWindow(260.dp, 360.dp, 480.dp))
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    shown.forEach { LogLine(it, ink, showTime) }
                }
            }
        }
    }
}

/** Log levels, most severe first — the order the filter offers them in. */
private val LOG_LEVEL_ORDER = listOf("error", "warn", "info", "debug")

/**
 * The levels present in a trace with how many lines each has, severe first; anything the server
 * starts emitting that this build does not know about follows, alphabetically, rather than being
 * silently unfilterable.
 */
fun logLevelCounts(logs: List<LogEntryDto>): List<Pair<String, Int>> {
    val counts = logs.groupingBy { it.level }.eachCount()
    val known = LOG_LEVEL_ORDER.filter { counts.containsKey(it) }
    val rest = counts.keys.filterNot { it in LOG_LEVEL_ORDER }.sorted()
    return (known + rest).map { level -> level to (counts[level] ?: 0) }
}

/** The level as a person reads it; an unknown level keeps whatever the server called it. */
fun logLevelLabel(level: String): String = strings.logLevel(level) ?: level

/** The tone a level wears on its filter chip. */
private fun logLevelTone(level: String): Tone = when (level) {
    "error" -> Tone.Danger
    "warn" -> Tone.Warn
    "debug" -> Tone.Muted
    else -> Tone.Neutral
}

/**
 * The colours of a log line. Two sets, because a line is drawn in two places: inside the terminal
 * block, which is dark in both themes, and — the newest line of a live run — straight on the page.
 */
private class LogInk(val text: Color, val muted: Color, val error: Color, val warn: Color, val opened: Color)

/** On the terminal's fill the dark set is right whatever the theme, as the terminal's own title is. */
private fun terminalLogInk() = LogInk(
    text = DarkKitColors.foreground,
    muted = DarkKitColors.mutedForeground,
    error = DarkKitColors.destructive,
    warn = DarkKitColors.warning,
    opened = DarkKitColors.accent,
)

@Composable
private fun pageLogInk() = LogInk(
    text = Kit.colors.foreground,
    muted = Kit.colors.mutedForeground,
    error = Tone.Danger.textColor(),
    warn = Tone.Warn.color(),
    opened = Kit.colors.muted,
)

/**
 * One line of the run's process trace — every level, so the "thinking" behind a run is visible.
 *
 * The line is the message and nothing else: the `[debug]` prefix it used to carry cost a third of
 * the width on a phone and told the reader what the coloured disc now does. When it happened and
 * which stage produced it open under the line on a tap — that is per-line detail nobody needs on
 * every line at once, and printing it inline is what made the trace unreadable on a phone. With
 * [showTime] (a wide window) the moment is printed in a column of its own before the message.
 */
@Composable
private fun LogLine(log: LogEntryDto, ink: LogInk, showTime: Boolean) {
    var detailed by remember(log) { mutableStateOf(false) }
    val color = when (log.level) {
        "error" -> ink.error
        "warn", "debug" -> ink.muted
        else -> ink.text
    }
    val dot = when (log.level) {
        "error" -> ink.error
        "warn" -> ink.warn
        else -> ink.muted
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Kit.shapes.sm)
            // No hover or press fill: the kit's is the theme's, and this line also lives on the
            // terminal's always-dark ground. The opened state is the feedback.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = { detailed = !detailed },
            )
            .background(if (detailed) ink.opened else Color.Transparent)
            .padding(horizontal = Kit.spacing.xs, vertical = 2.dp),
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            // The disc sits on the first line of a message that wraps, not in the middle of it.
            Box(modifier = Modifier.padding(top = 6.dp).size(7.dp).clip(Kit.shapes.full).background(dot))
            if (showTime) {
                formatLogTimestamp(log.createdAt)?.let { at ->
                    Text(text = at, style = Kit.textStyles.monoSmall, color = ink.muted, maxLines = 1)
                }
            }
            Text(text = log.message, variant = TextVariant.Mono, color = color, modifier = Modifier.weight(1f))
        }
        if (detailed) {
            Text(
                text = logLineDetail(log),
                style = Kit.textStyles.caption,
                color = ink.muted,
                modifier = Modifier.padding(start = 15.dp, top = 2.dp),
            )
        }
    }
}

/**
 * What a tapped line says about itself: when it was written, at what level, and — on a pipeline of
 * more than one stage — which stage wrote it. A line whose timestamp the server did not send (an
 * older build, a run cached before the field existed) still names its level rather than opening on
 * an empty hint.
 */
fun logLineDetail(log: LogEntryDto): String = listOfNotNull(
    formatLogTimestamp(log.createdAt),
    logLevelLabel(log.level),
    log.stageRole?.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** The two names of the diff's layout switch; the shared tables predate the side-by-side form. */
private interface DiffWords {
    val unified: String
    val split: String
}

private object DiffWordsRu : DiffWords {
    override val unified = "В одну колонку"
    override val split = "В две колонки"
}

private object DiffWordsEn : DiffWords {
    override val unified = "Unified"
    override val split = "Side by side"
}

private object DiffWordsEs : DiffWords {
    override val unified = "Unificado"
    override val split = "En paralelo"
}

private val diffWords: DiffWords
    get() = when (AppLocale.lang) {
        Lang.Ru -> DiffWordsRu
        Lang.En -> DiffWordsEn
        Lang.Es -> DiffWordsEs
    }
