package com.example.app.runs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Calendar
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Timer
import com.example.app.data.RunBoardDto
import com.example.app.host.scoped
import com.example.app.ui.LocalAgentizHost
import com.example.app.data.RunDto
import com.example.app.data.Session
import com.example.app.format.formatDuration
import com.example.app.format.formatTimestamp
import com.example.app.format.tokensBadge
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.i18n.strings
import com.example.app.markdown.markdownToPlainText
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.MetaChip
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.RunStatusBadge
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.StatusIcon
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.DataTable
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.TableColumn
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.kitClickable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/** How often the board re-checks. A run's state changes on its own, so this is a watch, not a load. */
private const val RUNS_POLL_MS = 3000L

/** Opens one run: the project is along for the crumbs only and may be unknown. */
internal typealias OpenRun = (projectId: String, projectName: String?, taskId: String, runId: String) -> Unit

/**
 * What the agents are doing right now, across every project the user owns — the app's counterpart
 * to the dashboard's "Запуски" page.
 *
 * Everything else in the app reaches a run through its task, which means a run can only be found by
 * someone who already knows which task to open. This screen is the one place that answers "is
 * anything running at all", so it keeps polling for as long as it is the screen being looked at —
 * and stops while a run's page covers it ([LocalFrameActive]).
 */
@Composable
fun RunsScreen(
    session: Session,
    onOpenRun: (projectId: String, projectName: String?, taskId: String, runId: String) -> Unit,
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val active = LocalFrameActive.current
    // The loop below outlives a token renewal; it must read the session of the latest composition.
    val currentSession by rememberUpdatedState(session)

    var board by remember { mutableStateOf<RunBoardDto?>(null) }
    val projectScope by LocalAgentizHost.current.projectScope.collectAsState()
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    // One loop for the first load, the retry, the pull and the watch: restarted by any of them, so
    // two requests never race over the same state. Coming back from a run's page restarts it too,
    // which is the immediate refresh a reader returning to the board expects.
    LaunchedEffect(api, active, reloadKey) {
        if (!active) return@LaunchedEffect
        while (true) {
            try {
                board = api.runBoard(currentSession.token)
                error = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = errorText(e)
            }
            refreshing = false
            delay(RUNS_POLL_MS)
        }
    }

    RunBoard(
        board = board?.scoped(projectScope),
        error = error,
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            reloadKey++
        },
        onRetry = { reloadKey++ },
        onOpenRun = onOpenRun,
    )
}

/**
 * The board itself, given its data. A phone gets rows — the state disc, the title over its context,
 * the measurables as chips; a wider window gets a table, because six facts per run in one
 * full-width row is a phone layout stretched.
 */
@Composable
internal fun RunBoard(
    board: RunBoardDto?,
    error: String?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenRun: OpenRun,
) {
    if (board == null) {
        Page(PageWidth.Default, scroll = false) {
            BoardHeader(activeCount = null)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 5, rowHeight = 72.dp)
            }
        }
        return
    }
    PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        // The page scrolls rather than a lazy list: the board is capped on the server, so a section
        // never grows past what a screen or two of rows costs.
        Page(PageWidth.Default, Modifier.testTag("runs:board")) {
            BoardHeader(activeCount = board.active.size)

            // A failed refresh keeps the board and says it is not updating.
            if (error != null) StaleNotice(message = error, onRetry = onRetry)

            Panel(
                modifier = Modifier.fillMaxWidth().testTag("runs:active"),
                title = strings.runsActiveHeader(board.active.size),
                flush = true,
            ) {
                if (board.active.isEmpty()) {
                    Text(
                        text = strings.runsIdle,
                        modifier = Modifier.fillMaxWidth().padding(Kit.spacing.lg).testTag("runs:idle"),
                        variant = TextVariant.Muted,
                        textAlign = TextAlign.Center,
                    )
                } else {
                    RunList(board.active, live = true, onOpenRun = onOpenRun)
                }
            }

            if (board.recent.isNotEmpty()) {
                Panel(
                    modifier = Modifier.fillMaxWidth().testTag("runs:recent"),
                    title = strings.runsRecent,
                    flush = true,
                ) {
                    RunList(board.recent, live = false, onOpenRun = onOpenRun)
                }
            }
        }
    }
}

@Composable
private fun BoardHeader(activeCount: Int?) {
    Box(Modifier.testTag("runs:header")) {
        ScreenHeader(
            title = strings.runsTitle,
            description = activeCount?.takeIf { it > 0 }?.let(strings::runsRunningNow),
        )
    }
}

@Composable
private fun RunList(runs: List<RunDto>, live: Boolean, onOpenRun: OpenRun) {
    when (LocalWindowClass.current) {
        WindowClass.Compact -> Column(Modifier.fillMaxWidth()) {
            runs.forEachIndexed { index, run ->
                // The hairline starts at the text, past the state disc and the gap after it: a seam
                // between rows, not a strike through the discs.
                if (index > 0) Separator(inset = Kit.spacing.lg + StatusDisc + Kit.spacing.md)
                RunBoardRow(run = run, live = live, onOpenRun = onOpenRun)
            }
        }
        WindowClass.Medium -> RunTable(runs, live = live, full = false, onOpenRun = onOpenRun)
        WindowClass.Expanded -> RunTable(runs, live = live, full = true, onOpenRun = onOpenRun)
    }
}

private val StatusDisc = 20.dp

/**
 * A run with no task id cannot be opened — the app loads a run through its task — so such a row
 * stays readable and goes nowhere.
 */
private fun opener(run: RunDto, onOpenRun: OpenRun): (() -> Unit)? =
    run.taskId?.let { taskId -> { onOpenRun(run.projectId ?: "", run.projectName, taskId, run.id) } }

private fun runTitle(run: RunDto): String = run.taskTitle?.takeIf { it.isNotBlank() } ?: strings.runFallbackTitle

/** "Project · trigger" — where the run belongs and what started it. */
private fun runContext(run: RunDto): String = listOfNotNull(
    run.projectName?.takeIf { it.isNotBlank() },
    run.trigger.takeIf { it.isNotBlank() },
).joinToString(" · ")

/** When a live run started, when a finished one ended; the creation moment when neither is known. */
private fun runStamp(run: RunDto, live: Boolean): String? =
    formatTimestamp(if (live) run.startedAt ?: run.createdAt else run.finishedAt ?: run.createdAt)

private fun pendingLabel(run: RunDto): String? = when {
    run.pendingInteractions <= 0 -> null
    run.pendingInteractions == 1 -> strings.runWaitingAnswer
    else -> strings.runWaitingAnswerCount(run.pendingInteractions)
}

/** The one line of prose a row carries, and whether it is an error. */
private class RunTail(val text: String, val failed: Boolean)

/**
 * A live run is summarised by its newest log line; a finished one by what it concluded — the error
 * when there is one, the result otherwise. The two are what the reader is asking in each case.
 * A capped preview of agent text: the markup comes off instead of being rendered.
 */
private fun runTail(run: RunDto, live: Boolean): RunTail? {
    val failed = !live && run.errorMessage?.isNotBlank() == true
    val raw = if (live) {
        run.lastLog?.message?.takeIf { it.isNotBlank() }
    } else {
        run.errorMessage?.takeIf { it.isNotBlank() } ?: run.resultSummary?.takeIf { it.isNotBlank() }
    }
    return raw?.let { RunTail(markdownToPlainText(it), failed) }
}

@Composable
private fun TailText(tail: RunTail, maxLines: Int) {
    Text(
        text = tail.text,
        variant = TextVariant.Muted,
        color = if (tail.failed) Kit.colors.destructive else Kit.colors.mutedForeground,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * One run as a row of the board on a phone, laid out the way GitHub's app lists workflow runs: the
 * state disc leading, the title over its context line, the measurables worn as chips under them,
 * and a chevron only when the row goes somewhere.
 */
@Composable
private fun RunBoardRow(run: RunDto, live: Boolean, onOpenRun: OpenRun) {
    val open = opener(run, onOpenRun)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (open != null) Modifier.kitClickable(onClick = open) else Modifier)
            .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
            .testTag("runs:row-${run.id}"),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        // Top-aligned beside the title rather than centred in the row: a row grows with its
        // preview text, and the disc belongs to the run's name, not to the middle of the prose.
        Box(Modifier.padding(top = 2.dp)) { StatusIcon(run.status, size = StatusDisc) }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Column {
                Text(text = runTitle(run), maxLines = 2, overflow = TextOverflow.Ellipsis)
                val context = runContext(run)
                if (context.isNotBlank()) {
                    Text(text = context, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val duration = formatDuration(run.startedAt, run.finishedAt)
                if (!live && duration != null) MetaChip(duration, Lucide.Timer)
                runStamp(run, live)?.let { MetaChip(it, Lucide.Calendar) }
                tokensBadge(run.usage)?.let { MetaChip(it) }
            }

            stageProgress(run)?.let { Text(text = it, variant = TextVariant.Muted) }

            // The one "needs you" mark of a row: the run is parked on a question.
            pendingLabel(run)?.let { Pill(it, Tone.Running, Modifier.testTag("runs:pending-${run.id}")) }

            runTail(run, live)?.let { TailText(it, maxLines = 3) }
        }

        if (open != null) {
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

/**
 * The same runs as a table. [full] is the desktop's set of columns; a tablet folds the project into
 * the task's cell, the stage into the status and the tokens under the time, so nothing a phone row
 * says is missing from either.
 */
@Composable
private fun RunTable(runs: List<RunDto>, live: Boolean, full: Boolean, onOpenRun: OpenRun) {
    val words = runsWords()
    val columns = buildList<TableColumn<RunDto>> {
        add(
            TableColumn(strings.runTaskWord, weight = 2.4f) { run ->
                Column(
                    Modifier.padding(vertical = Kit.spacing.sm).testTag("runs:row-${run.id}"),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(text = runTitle(run), variant = TextVariant.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!full) {
                        val context = runContext(run)
                        if (context.isNotBlank()) {
                            Text(text = context, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    runTail(run, live)?.let { TailText(it, maxLines = 2) }
                }
            },
        )
        if (full) {
            add(
                TableColumn(words.project, weight = 1.1f) { run ->
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        run.projectName?.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, variant = TextVariant.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        run.trigger.takeIf { it.isNotBlank() }?.let {
                            Text(text = it, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
            )
        }
        add(
            TableColumn(strings.runFactStatus, weight = 1.2f) { run ->
                Column(
                    Modifier.padding(vertical = Kit.spacing.sm),
                    verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
                ) {
                    RunStatusBadge(run.status)
                    pendingLabel(run)?.let { Pill(it, Tone.Running, Modifier.testTag("runs:pending-${run.id}")) }
                    if (!full) stageProgress(run)?.let { Text(text = it, variant = TextVariant.Muted, maxLines = 2) }
                }
            },
        )
        if (full) {
            add(
                TableColumn(words.stage, weight = 1.2f) { run ->
                    stageProgress(run)?.let {
                        Text(text = it, variant = TextVariant.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                },
            )
        }
        // A live run has no duration yet: the column would be a column of blanks.
        if (!live) {
            add(
                TableColumn(strings.runFactDuration, weight = 0.8f) { run ->
                    formatDuration(run.startedAt, run.finishedAt)?.let {
                        Text(text = it, variant = TextVariant.Small, maxLines = 1)
                    }
                },
            )
        }
        add(
            TableColumn(if (live) words.started else words.finished, weight = 1f) { run ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    runStamp(run, live)?.let { Text(text = it, variant = TextVariant.Small, maxLines = 1) }
                    if (!full) tokensBadge(run.usage)?.let { Text(text = it, variant = TextVariant.Muted, maxLines = 1) }
                }
            },
        )
        if (full) {
            add(
                TableColumn(strings.runFactTokens, weight = 0.7f, alignEnd = true) { run ->
                    tokensBadge(run.usage)?.let { Text(text = it, variant = TextVariant.Small, maxLines = 1) }
                },
            )
        }
    }
    DataTable(
        rows = runs,
        columns = columns,
        modifier = Modifier.testTag(if (live) "runs:table-active" else "runs:table-recent"),
        onRow = { run -> opener(run, onOpenRun)?.invoke() },
    )
}

/** "2/4 · reviewer идёт" — how far a run got, in one line. Null when the board sent no stages. */
internal fun stageProgress(run: RunDto): String? {
    if (run.stages.isEmpty()) return null
    val done = run.stages.count { it.status == "succeeded" || it.status == "skipped" }
    val current = run.stages.firstOrNull { it.status == "running" || it.status == "waiting_input" }
        ?: run.stages.firstOrNull { it.status == "failed" }
    val label = current?.let { stage ->
        "${stage.role} ${strings.stageState(stage.status) ?: stage.status}"
    }
    return listOfNotNull("$done/${run.stages.size}", label).joinToString(" · ")
}

/**
 * The column titles the table needs and the shared tables do not have (a phone row needs none).
 * Kept here rather than added to the shared tables while several modules are being ported at once.
 */
private interface RunsWords {
    val project: String
    val stage: String
    val started: String
    val finished: String
}

private object RunsWordsRu : RunsWords {
    override val project = "Проект"
    override val stage = "Этап"
    override val started = "Начат"
    override val finished = "Завершён"
}

private object RunsWordsEn : RunsWords {
    override val project = "Project"
    override val stage = "Stage"
    override val started = "Started"
    override val finished = "Finished"
}

private object RunsWordsEs : RunsWords {
    override val project = "Proyecto"
    override val stage = "Etapa"
    override val started = "Inicio"
    override val finished = "Fin"
}

private fun runsWords(): RunsWords = when (AppLocale.lang) {
    Lang.Ru -> RunsWordsRu
    Lang.En -> RunsWordsEn
    Lang.Es -> RunsWordsEs
}
