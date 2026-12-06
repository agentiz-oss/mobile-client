package com.example.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.app.data.InteractionDto
import com.example.app.data.LocalStore
import com.example.app.data.RunDto
import com.example.app.format.formatDuration
import com.example.app.format.formatTokens
import com.example.app.format.totalTokens
import com.example.app.i18n.strings
import com.example.app.ui.ACTIVE_RUN_STATES
import com.example.app.ui.Fact
import com.example.app.ui.FactGrid
import com.example.app.ui.FrameScope
import com.example.app.ui.Frames
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.RetryState
import com.example.app.ui.RunStatusBadge
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import com.example.app.ui.runStatusPresentation
import cx.m42.superizer.kit.FactRow
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.WindowClass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** The width of a record's side rail on a wide window (guidelines T2). */
private val RunRailWidth = 320.dp

/**
 * One run, in full: every stage, the complete log trace and the worker's raw result — the detail a
 * run's card in the task's history only summarises.
 *
 * [Frames.RUN_NUMBER] comes from the list the run was opened from purely for the title ("Run #3");
 * the page itself only needs the run's id, so it works just as well reached any other way.
 *
 * "Open the task" uses the project the *loaded run* reports, not the one the frame was built with:
 * a run opened from a notification carries whatever the payload happened to name, and the task it
 * leads to has to be reachable even when that was nothing.
 */
@Composable
fun RunDetailScreen(scope: FrameScope) {
    val runId = scope.frame.arg(Frames.RUN_ID)
    val frameTaskId = scope.frame.arg(Frames.TASK_ID)
    if (runId == null || frameTaskId == null) {
        RetryState(message = strings.runFallbackTitle, onRetry = { scope.nav.back() })
        return
    }
    val runNumber = scope.frame.arg(Frames.RUN_NUMBER)?.toIntOrNull()
    val session = scope.session
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val coroutines = rememberCoroutineScope()

    // A run in a terminal state never changes again on the server, so a cached copy of one is shown
    // as-is with no request at all — reopening a finished run costs nothing.
    val cached = remember(runId) { LocalStore.loadRun(runId) }
    var run by remember(runId) { mutableStateOf(cached) }
    var error by remember(runId) { mutableStateOf<String?>(null) }
    var reloadKey by remember(runId) { mutableStateOf(0) }
    var answeringId by remember(runId) { mutableStateOf<String?>(null) }

    suspend fun load() {
        try {
            val loaded = api.run(session.token, frameTaskId, runId)
            run = loaded
            LocalStore.saveRun(loaded)
            error = null
        } catch (e: Throwable) {
            error = errorText(e)
        }
    }

    /**
     * Answers a question this run is paused on. The reload only records that it was answered — the
     * run leaves `waiting_input` once the worker collects the answer, which the poll below catches.
     */
    fun answer(interaction: InteractionDto, action: String, content: JsonObject?) {
        if (answeringId != null) return
        answeringId = interaction.id
        coroutines.launch {
            try {
                api.answerInteraction(session.token, interaction.id, action, content)
                scope.host.refreshSummary()
                load()
            } catch (e: Throwable) {
                error = errorText(e)
            } finally {
                answeringId = null
            }
        }
    }

    LaunchedEffect(frameTaskId, runId, reloadKey) {
        // A cached run is only trustworthy without a refetch once it is terminal: a run cached while
        // still pending or running would otherwise freeze on the state it happened to be saved in.
        if (reloadKey == 0 && cached != null && cached.status !in ACTIVE_RUN_STATES) return@LaunchedEffect
        load()
    }

    val title = runNumber?.let { strings.runNumberTitle(it) } ?: strings.runFallbackTitle
    LaunchedEffect(title) { scope.nav.retitle(scope.frame, title) }

    // A run opened while it is still going keeps updating on its own page — the reader should not
    // have to bounce back to the task to see the log grow. Not while another frame covers it.
    val frameActive = LocalFrameActive.current
    val active = run?.status in ACTIVE_RUN_STATES
    LaunchedEffect(frameTaskId, runId, active, frameActive) {
        while (active && frameActive) {
            delay(2000)
            load()
        }
    }

    fun openTask(loaded: RunDto) {
        val taskId = loaded.taskId?.takeIf { it.isNotBlank() } ?: frameTaskId
        // Came here from that very task: back to it, not a second copy of it on the stack.
        val index = scope.nav.find(Frames.TASK) { it.arg(Frames.TASK_ID) == taskId }
        if (index >= 0) {
            scope.nav.backTo(index)
        } else {
            scope.nav.open(
                Frames.task(
                    projectId = loaded.projectId ?: scope.frame.arg(Frames.PROJECT_ID),
                    projectName = loaded.projectName ?: scope.frame.arg(Frames.PROJECT_NAME),
                    taskId = taskId,
                    title = loaded.taskTitle?.takeIf { it.isNotBlank() },
                ),
            )
        }
    }

    val current = run
    Page(PageWidth.Default, scroll = current != null) {
        ScreenHeader(
            title = title,
            description = current?.taskTitle?.takeIf { it.isNotBlank() },
            badge = if (current != null) {
                { RunStatusBadge(current.status, Modifier.testTag("run:status")) }
            } else {
                null
            },
        )
        when {
            current == null && error != null -> RetryState(message = error!!, onRetry = { reloadKey++ })
            current == null -> RunSkeleton()
            else -> {
                val taskLink: @Composable () -> Unit = {
                    TaskLinkRow(
                        taskTitle = current.taskTitle,
                        projectName = current.projectName,
                        onClick = { openTask(current) },
                    )
                }
                val stale: @Composable () -> Unit = {
                    error?.let { StaleNotice(it, onRetry = { reloadKey++ }) }
                }
                // Above the facts, the instruction and the result: if this run is stuck on a
                // person, that is the only thing on the page worth doing, and the decision is made
                // right here rather than in a block further down that has to be recognised.
                val actionRequired: @Composable () -> Unit = {
                    if (current.actionRequired.isNotEmpty()) {
                        ActionRequiredSection(
                            session = session,
                            items = current.actionRequired,
                            onChanged = { reloadKey++ },
                        )
                    }
                }
                // What the agent was actually asked. The task's *name* says nothing for a task
                // started from a one-word comment, and the answer is unreadable without the question.
                val instruction: @Composable () -> Unit = {
                    current.instruction?.let { InstructionCard(it) }
                }
                val result: @Composable () -> Unit = {
                    RunResult(run = current, interactionBusyId = answeringId, onAnswerInteraction = ::answer)
                }

                if (LocalWindowClass.current == WindowClass.Expanded) {
                    Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.xl)) {
                        Column(
                            Modifier.weight(1f).testTag("run:main"),
                            verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
                        ) {
                            stale()
                            actionRequired()
                            instruction()
                            result()
                        }
                        Column(
                            Modifier.width(RunRailWidth).testTag("run:rail"),
                            verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
                        ) {
                            RunFactsRail(current)
                            taskLink()
                        }
                    }
                } else {
                    stale()
                    // First on a phone, above even a decision: reading a run starts with knowing
                    // which task it belongs to, and this is the only line that says.
                    taskLink()
                    actionRequired()
                    // The headline numbers as one strip, the way GitHub heads a workflow run with
                    // Status / Duration — the prose below is for whoever reads past them.
                    Panel(modifier = Modifier.fillMaxWidth().testTag("run:facts"), flush = true) {
                        FactGrid(runFacts(current))
                    }
                    instruction()
                    result()
                }
            }
        }
    }
}

private fun runFacts(run: RunDto): List<Fact> = buildList {
    val (label, tone) = runStatusPresentation(run.status)
    add(Fact(strings.runFactStatus, label, tone))
    formatDuration(run.startedAt, run.finishedAt)?.let { add(Fact(strings.runFactDuration, it)) }
    run.usage?.let(::totalTokens)?.takeIf { it > 0 }?.let { add(Fact(strings.runFactTokens, formatTokens(it))) }
}

/** The rail's form of the same facts: one per row, the status as its badge. */
@Composable
private fun RunFactsRail(run: RunDto) {
    Panel(modifier = Modifier.fillMaxWidth().testTag("run:facts"), gap = Kit.spacing.md) {
        FactRow(strings.runFactStatus, trailing = { RunStatusBadge(run.status) })
        formatDuration(run.startedAt, run.finishedAt)?.let { FactRow(strings.runFactDuration, it) }
        run.usage?.let(::totalTokens)?.takeIf { it > 0 }?.let { FactRow(strings.runFactTokens, formatTokens(it)) }
    }
}

/** Loading in the shape of a run: the task link and facts, then the result's blocks. */
@Composable
private fun RunSkeleton() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg)) {
        Skeleton(Modifier.fillMaxWidth().height(64.dp))
        Skeleton(Modifier.fillMaxWidth().height(56.dp))
        SkeletonRows(rows = 3)
    }
}
