package com.example.app.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.History
import com.composables.icons.lucide.Network
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Send
import com.composables.icons.lucide.Square
import com.example.app.data.AttachmentDto
import com.example.app.data.CommentDto
import com.example.app.data.InteractionDto
import com.example.app.data.LocalStore
import com.example.app.data.RunDto
import com.example.app.data.RunOptionsDto
import com.example.app.data.RunTaskRequest
import com.example.app.data.TaskDependenciesDto
import com.example.app.data.TaskDependencyDto
import com.example.app.data.TaskDetailDto
import com.example.app.data.TaskDto
import com.example.app.format.formatTimestamp
import com.example.app.format.tokensBadge
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.i18n.strings
import com.example.app.markdown.markdownToPlainText
import com.example.app.platform.PickedFile
import com.example.app.platform.rememberFilePicker
import com.example.app.ui.ACTIVE_RUN_STATES
import com.example.app.ui.FrameScope
import com.example.app.ui.Frames
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.RetryState
import com.example.app.ui.RunStatusBadge
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.StatusIcon
import com.example.app.ui.TaskStatusBadge
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import com.example.app.ui.statusTone
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Card
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.FactRow
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Input
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/**
 * Pipeline states that mean the worker is still holding the task. `waiting_input` is one of them:
 * the run is paused on a question rather than finished, and answering it resumes the very same run.
 */
private val ACTIVE_TASK_STATES = setOf("queued", "running", "waiting_input")

/** The width of a record's side rail on a wide window (guidelines T2). */
private val RailWidth = 320.dp

/**
 * One task: what it is, what its last pipeline run concluded, and the discussion around it.
 *
 * A run is executed by a worker out of band, so "run" only enqueues it. While the task sits in an
 * active state the screen re-polls on a timer — that is what turns the queued run into a visible
 * result and the agent's report into a new comment without the reader doing anything. The timer
 * stops while another frame covers this one ([LocalFrameActive]); coming back refreshes once,
 * because the reader may have just answered or approved something on the run's page.
 */
@Composable
fun TaskDetailScreen(scope: FrameScope) {
    val taskId = scope.frame.arg(Frames.TASK_ID)
    if (taskId == null) {
        RetryState(message = strings.taskFallbackTitle, onRetry = { scope.nav.back() })
        return
    }
    val projectId = scope.frame.arg(Frames.PROJECT_ID)
    val projectName = scope.frame.arg(Frames.PROJECT_NAME)
    val session = scope.session
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val coroutines = rememberCoroutineScope()

    // Seeded from disk before the first network round-trip, so a task the reader has already opened
    // repaints instantly instead of showing a skeleton again. `cachedNonce` is the comment count the
    // cache was written with — a fresh fetch that comes back with the same count changed nothing in
    // the thread worth persisting again.
    val cached = remember(taskId) { LocalStore.loadTaskDetail(taskId) }
    var detail by remember(taskId) { mutableStateOf(cached?.detail) }
    var cachedNonce by remember(taskId) { mutableStateOf(cached?.commentNonce) }
    var runs by remember(taskId) { mutableStateOf(LocalStore.loadRuns(taskId)) }
    var cancellingRunId by remember(taskId) { mutableStateOf<String?>(null) }
    var error by remember(taskId) { mutableStateOf<String?>(null) }
    var reloadKey by remember(taskId) { mutableStateOf(0) }
    // Which action holds the screen: one at a time, as before, but only the pressed button spins.
    var busyAction by remember(taskId) { mutableStateOf<BusyAction?>(null) }
    val busy = busyAction != null
    var comment by remember(taskId) { mutableStateOf("") }
    // Answering is tracked apart from `busy`: a question is answered *while* a run is in flight, so
    // gating it on the same flag as "run" would leave it permanently disabled.
    var answeringId by remember(taskId) { mutableStateOf<String?>(null) }
    // Attachment bytes already fetched, keyed by attachment id. The screen re-polls every two
    // seconds while a run is active, so without this every tick would re-download every thumbnail.
    val attachmentLoader = rememberAttachmentLoader(taskId, describe = errorText) { attachment ->
        api.downloadAttachment(session.token, taskId, attachment.id)
    }
    var uploadLabel by remember(taskId) { mutableStateOf<String?>(null) }
    var viewing by remember(taskId) { mutableStateOf<AttachmentDto?>(null) }
    // Files chosen for the comment being written, not yet sent: they travel with it on "send", so
    // abandoning the comment abandons them too.
    val commentFiles = remember(taskId) { mutableStateListOf<PickedFile>() }
    // Loaded once beside the task, not on every poll tick: what a launch may choose changes only when
    // an operator edits the pipeline or a worker's runners. Null = not loaded (or the server is older
    // than this endpoint), and the launch options simply do not appear.
    var runOptions by remember(taskId) { mutableStateOf<RunOptionsDto?>(null) }
    var runChoice by remember(taskId) { mutableStateOf(RunChoice()) }
    var runOptionsExpanded by remember(taskId) { mutableStateOf(false) }

    suspend fun load() {
        try {
            val loadedDetail = api.task(session.token, taskId)
            val loadedRuns = api.runs(session.token, taskId)
            detail = loadedDetail
            runs = loadedRuns
            // A poll tick that comes back with the same comment count changed nothing worth
            // persisting again, so an active run's every-2s refresh is not also an every-2s write.
            if (loadedDetail.comments.size != cachedNonce) {
                cachedNonce = LocalStore.saveTaskDetail(taskId, loadedDetail).commentNonce
                LocalStore.saveRuns(taskId, loadedRuns)
            }
            if (cancellingRunId != null && loadedRuns.firstOrNull { it.id == cancellingRunId }?.status !in ACTIVE_RUN_STATES) {
                cancellingRunId = null
            }
            error = null
        } catch (e: Throwable) {
            error = errorText(e)
        }
    }

    /** Runs one action of the screen: one at a time, the error into the stale line, then a reload. */
    fun act(action: BusyAction, onError: () -> Unit = {}, block: suspend () -> Unit) {
        if (busyAction != null) return
        busyAction = action
        coroutines.launch {
            try {
                block()
                load()
            } catch (e: Throwable) {
                error = errorText(e)
                onError()
            } finally {
                busyAction = null
            }
        }
    }

    LaunchedEffect(taskId, reloadKey) { load() }

    LaunchedEffect(taskId) {
        // Failure here is silent on purpose: the pickers are an extra, and an error over the whole
        // task would be a poor trade for not being able to change the model.
        runOptions = runCatching { api.runOptions(session.token, taskId) }.getOrNull()
    }

    val title = detail?.task?.title
    LaunchedEffect(title) { title?.let { scope.nav.retitle(scope.frame, it) } }

    // Poll only while something is actually in flight and the reader can see it.
    val frameActive = LocalFrameActive.current
    val active = detail?.latestRun?.status in ACTIVE_RUN_STATES || detail?.task?.status in ACTIVE_TASK_STATES
    LaunchedEffect(taskId, active, frameActive) {
        while (active && frameActive) {
            delay(2000)
            load()
        }
    }
    var wasCovered by remember(taskId) { mutableStateOf(false) }
    LaunchedEffect(frameActive) {
        if (!frameActive) {
            wasCovered = true
        } else if (wasCovered) {
            wasCovered = false
            load()
        }
    }

    fun runPipeline() = act(BusyAction.Run) {
        api.runTask(
            session.token,
            taskId,
            RunTaskRequest(
                workerId = runChoice.workerId,
                executorKey = runChoice.executorKey,
                model = runChoice.model,
                reasoningLevel = runChoice.reasoningLevel,
            ),
        )
        scope.host.refreshSummary()
    }

    /** The picker's result goes into the draft, not to the server — see [commentFiles]. */
    fun stagePicked(files: List<PickedFile>) {
        if (busy) return
        commentFiles += files
    }

    fun deleteAttachment(attachment: AttachmentDto) = act(BusyAction.Delete) {
        api.deleteAttachment(session.token, taskId, attachment.id)
        attachmentLoader.forget(attachment.id)
        // The viewer closes on a deletion, whichever of its files it was showing: the strip it
        // swiped through has changed under it.
        viewing = null
    }

    /**
     * Sends what the person wrote and what they attached, in that order on the wire: the files
     * first, so the thread reads "attached file X" and then the comment that talks about it.
     *
     * Either half may be empty. Files with no text is a complete message on its own — the server
     * writes its own line into the thread for each one — and text with no files is the ordinary
     * case, so the button is enabled whenever there is anything at all to send.
     */
    fun submitComment() {
        val text = comment.trim()
        val files = commentFiles.toList()
        if (busy || (text.isBlank() && files.isEmpty())) return
        act(BusyAction.Comment, onError = { uploadLabel = null }) {
            files.forEachIndexed { index, file ->
                uploadLabel = strings.attachmentUploading(index + 1, files.size, file.fileName)
                api.uploadAttachment(session.token, taskId, file.fileName, file.mimeType, file.bytes)
            }
            commentFiles.clear()
            uploadLabel = null
            if (text.isNotBlank()) {
                api.addComment(session.token, taskId, text)
                comment = ""
            }
        }
    }

    /**
     * Answers a question the agent is blocked on. The run does not resume on this call: the worker
     * is long-polling for the answer and only its acknowledgement moves the run out of
     * `waiting_input`, so the card disappears on one of the next polls rather than instantly.
     */
    fun answerInteraction(interaction: InteractionDto, action: String, content: JsonObject?) {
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

    fun cancelPipeline() {
        val run = currentRun(detail, runs) ?: return
        if (busy || run.status !in ACTIVE_RUN_STATES) return
        cancellingRunId = run.id
        act(BusyAction.Cancel, onError = { cancellingRunId = null }) {
            api.cancelRun(session.token, taskId, run.id)
            scope.host.refreshSummary()
        }
    }

    fun openRun(run: RunDto, number: Int) {
        scope.nav.open(Frames.run(projectId, projectName, taskId, run.id, number))
    }

    // Remembered at composable level, not inside the layout: on Android the launcher registers an
    // activity-result contract, which must happen in composition, not on a button press.
    val filePicker = rememberFilePicker(onPicked = ::stagePicked)

    val current = detail
    // The viewer wraps the page rather than sitting inside it: an overlay inside the scrolling
    // column would scroll away with it.
    Box(Modifier.fillMaxSize()) {
        // The send of an open decision is pinned to the bottom of the pane, under the page rather
        // than at the end of it (and under the viewer, which covers everything).
        DecisionDockHost(Modifier.fillMaxSize()) {
            // With nothing loaded the page does not scroll: the retry state centres itself in the pane,
            // and a scroller inside a scroller has no height to centre in.
            Page(PageWidth.Default, scroll = current != null) {
                val activeRun = currentRun(current, runs)?.takeIf { it.status in ACTIVE_RUN_STATES }
                ScreenHeader(
                    title = current?.task?.title ?: scope.frame.title ?: strings.taskFallbackTitle,
                    description = current?.task?.externalId?.takeIf { it.isNotBlank() },
                    badge = if (current != null) {
                        { TaskStatusBadge(current.task.status, Modifier.testTag("task:status")) }
                    } else {
                        null
                    },
                    // Only «stop» up here, and only while a run is going: it is the one action that is
                    // urgent. «Run» is at the bottom of the work block, beside the launch options — at
                    // the top it was the first thing on the page and read as what to do with the task,
                    // above the question the task was actually waiting on.
                    actions = if (activeRun == null) null else {
                        {
                            val cancelling = activeRun.id == cancellingRunId
                            Button(
                                text = if (cancelling) strings.taskStopRequested else strings.taskStopRun,
                                onClick = ::cancelPipeline,
                                variant = ButtonVariant.Outline,
                                enabled = !busy && !cancelling,
                                loading = busyAction == BusyAction.Cancel,
                                leadingIcon = Lucide.Square,
                                modifier = Modifier.testTag("task:cancel"),
                            )
                        }
                    },
                )

                when {
                    current == null && error != null -> RetryState(message = error!!, onRetry = { reloadKey++ })
                    current == null -> TaskSkeleton()
                    else -> {
                        val runList = runs.orEmpty()
                        // One requester per run, keyed by id, shared between the quick links and the
                        // timeline: a link asks the card that owns the same run id to scroll into view.
                        val requesters = remember(runList.map { it.id }) {
                            runList.associate { it.id to BringIntoViewRequester() }
                        }
                        val wide = LocalWindowClass.current == WindowClass.Expanded

                        val description: @Composable () -> Unit = {
                            TaskDescription(current.task)
                        }
                        val facts: @Composable () -> Unit = {
                            TaskFacts(current.task, projectName)
                        }
                        val chain: @Composable () -> Unit = {
                            TaskChain(current.dependencies, onOpen = { other ->
                                val otherId = other.taskId ?: return@TaskChain
                                val index = scope.nav.find(Frames.TASK) { it.arg(Frames.TASK_ID) == otherId }
                                if (index >= 0) {
                                    scope.nav.backTo(index)
                                } else {
                                    scope.nav.open(
                                        Frames.task(
                                            projectId = projectId,
                                            projectName = projectName,
                                            taskId = otherId,
                                            title = other.title,
                                        ),
                                    )
                                }
                            })
                        }
                        val attachments: @Composable () -> Unit = {
                            if (current.attachments.isNotEmpty()) {
                                Panel(
                                    modifier = Modifier.fillMaxWidth().testTag("task:attachments"),
                                    title = strings.attachmentCount(current.attachments.size),
                                    icon = Lucide.Paperclip,
                                ) {
                                    AttachmentGallery(
                                        attachments = current.attachments,
                                        taskId = taskId,
                                        onOpen = { viewing = it },
                                        // A failure is the card's glyph, never an error over the task.
                                        loadBytes = attachmentLoader::bytesOf,
                                    )
                                }
                            }
                        }
                        val runLinks: @Composable () -> Unit = {
                            if (runList.isNotEmpty()) RunQuickLinks(runList, requesters, coroutines)
                        }
                        val work: @Composable () -> Unit = {
                            error?.let { StaleNotice(it, onRetry = { reloadKey++ }) }

                            // What this task is waiting on from a person, stated on the task itself.
                            // Questions are left out: they are answerable right below, as full cards,
                            // and naming them twice would read as two separate things to do.
                            val waiting = current.actionRequired.filterNot { it.kind == "question" }
                            if (waiting.isNotEmpty()) {
                                // The same block the run screen leads with, and it decides here too: a
                                // link to the run was one navigation short of an answer, and for a
                                // review of an empty diff the run screen has nothing more to add.
                                ActionRequiredSection(
                                    session = session,
                                    items = waiting,
                                    onOpenRun = { item ->
                                        val run = runList.firstOrNull { it.id == item.runId }
                                        if (run != null) openRun(run, runList.size - runList.indexOf(run))
                                    },
                                    onChanged = { reloadKey++ },
                                    // The description above is the request's question as the agent
                                    // filed it; the answer form need not print it a second time.
                                    showRequestText = current.task.description.isNullOrBlank(),
                                )
                            }

                            // Before the launch options on purpose: while a question is open the
                            // pipeline is not going anywhere, so it is the only thing worth acting on.
                            current.pendingInteractions.forEach { interaction ->
                                InteractionCard(
                                    interaction = interaction,
                                    busy = answeringId == interaction.id,
                                    onAnswer = { action, content -> answerInteraction(interaction, action, content) },
                                )
                            }

                            runOptions?.let { options ->
                                RunOptionsSection(
                                    options = options,
                                    choice = runChoice,
                                    expanded = runOptionsExpanded,
                                    enabled = !busy,
                                    onExpandedChange = { runOptionsExpanded = it },
                                    onChoice = { runChoice = it },
                                )
                            }

                            val taskActive = current.task.status in ACTIVE_TASK_STATES
                            Button(
                                text = when {
                                    taskActive -> strings.taskRunning
                                    current.latestRun == null -> strings.taskRunPipeline
                                    else -> strings.taskRunAgain
                                },
                                onClick = ::runPipeline,
                                // Not the page's main action: that is whatever the task waits on above.
                                variant = ButtonVariant.Outline,
                                enabled = !busy && !taskActive,
                                loading = busyAction == BusyAction.Run,
                                leadingIcon = Lucide.Play,
                                modifier = Modifier.fillMaxWidth().testTag("task:run"),
                            )
                        }
                        val discussion: @Composable () -> Unit = {
                            Discussion(
                                runs = runList,
                                comments = current.comments,
                                requesters = requesters,
                                onOpenRun = ::openRun,
                            )
                            CommentForm(
                                comment = comment,
                                onComment = { comment = it },
                                files = commentFiles,
                                busy = busy,
                                sending = busyAction == BusyAction.Comment,
                                uploadLabel = uploadLabel,
                                onPickPhotos = { filePicker.pickImages() },
                                onPickFiles = { filePicker.pickFiles() },
                                onRemoveFile = { index -> commentFiles.removeAt(index) },
                                onSubmit = ::submitComment,
                            )
                        }

                        if (wide) {
                            // T2 on a wide window: the work and the conversation in the main column; the
                            // status, the files and the way to each run in a rail beside them.
                            Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.xl)) {
                                Column(
                                    Modifier.weight(1f).testTag("task:main"),
                                    verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
                                ) {
                                    description()
                                    work()
                                    discussion()
                                }
                                Column(
                                    Modifier.width(RailWidth).testTag("task:rail"),
                                    verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg),
                                ) {
                                    facts()
                                    chain()
                                    attachments()
                                    runLinks()
                                }
                            }
                        } else {
                            // One column: what the task is (and the files that are half of its
                            // description), then what it waits on, then the history.
                            description()
                            facts()
                            chain()
                            attachments()
                            work()
                            runLinks()
                            discussion()
                        }
                    }
                }
            }
        }

        viewing?.let { attachment ->
            // The bytes are already in the loader whenever a thumbnail rendered; a video or a
            // document is fetched when its page of the viewer comes on screen. A swipe goes
            // through the task's other files, in the order of the strip.
            AttachmentViewer(
                attachments = current?.attachments.orEmpty(),
                initial = attachment,
                loader = attachmentLoader,
                busy = busy,
                onDelete = { deleteAttachment(it) },
                onClose = { viewing = null },
            )
        }
    }
}

private enum class BusyAction { Run, Cancel, Comment, Delete }

private fun currentRun(detail: TaskDetailDto?, runs: List<RunDto>?): RunDto? =
    runs?.firstOrNull { it.status in ACTIVE_RUN_STATES } ?: detail?.latestRun

/** Loading in the shape of a record: a description block, then the history's rows. */
@Composable
private fun TaskSkeleton() {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.lg)) {
        Skeleton(Modifier.fillMaxWidth().height(120.dp))
        SkeletonRows(rows = 3)
    }
}

/** The task's own words. A task with no description draws nothing rather than an empty card. */
@Composable
private fun TaskDescription(task: TaskDto) {
    val description = task.description?.takeIf { it.isNotBlank() } ?: return
    Panel(modifier = Modifier.fillMaxWidth().testTag("task:description"), title = strings.taskDescriptionLabel) {
        MarkdownText(text = description)
    }
}

/** Status, the run counter, the project and the tags: what the rail says about the record. */
@Composable
private fun TaskFacts(task: TaskDto, projectName: String?) {
    Panel(modifier = Modifier.fillMaxWidth().testTag("task:facts"), gap = Kit.spacing.md) {
        FactRow(strings.runFactStatus, trailing = { TaskStatusBadge(task.status) })
        FactRow(taskWords.runs, strings.taskRunCount(task.runCount))
        projectName?.let { FactRow(taskWords.project, it) }
        task.externalId.takeIf { it.isNotBlank() }?.let {
            FactRow(taskWords.externalId, it, mono = true, copyable = true)
        }
        if (task.tags.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
            ) {
                task.tags.forEach { Pill(it, Tone.Muted) }
            }
        }
    }
}

/**
 * «Ждёт» and «Блокирует»: which tasks this one waits for (it starts by itself when all are met)
 * and which wait for it. Each row opens that task. Nothing at all when the task is in no chain.
 */
@Composable
private fun TaskChain(dependencies: TaskDependenciesDto, onOpen: (TaskDependencyDto) -> Unit) {
    if (dependencies.waitsFor.isEmpty() && dependencies.blocks.isEmpty()) return
    Panel(
        modifier = Modifier.fillMaxWidth().testTag("task:chain"),
        title = taskWords.chain,
        icon = Lucide.Network,
        gap = Kit.spacing.sm,
    ) {
        if (dependencies.waitsFor.isNotEmpty()) {
            val open = dependencies.waitsFor.count { it.state != "met" }
            Text(
                if (open > 0) taskWords.waitsForOpen(open, dependencies.waitsFor.size) else taskWords.waitsForDone,
                variant = TextVariant.Muted,
            )
            dependencies.waitsFor.forEach { DependencyRow(it, blocks = false, onOpen = onOpen) }
        }
        if (dependencies.blocks.isNotEmpty()) {
            Text(taskWords.blocks(dependencies.blocks.size), variant = TextVariant.Muted)
            dependencies.blocks.forEach { DependencyRow(it, blocks = true, onOpen = onOpen) }
        }
    }
}

@Composable
private fun DependencyRow(edge: TaskDependencyDto, blocks: Boolean, onOpen: (TaskDependencyDto) -> Unit) {
    val tone = when (edge.state) {
        "met" -> Tone.Success
        "blocked" -> Tone.Danger
        else -> Tone.Warn
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(enabled = edge.taskId != null, role = Role.Button) { onOpen(edge) }
            .padding(vertical = Kit.spacing.xs)
            .testTag("task:chain-${edge.taskId}"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            Pill(taskWords.edgeState(edge.state, blocks), tone)
            edge.status?.let { TaskStatusBadge(it) }
        }
        Text(edge.title ?: taskWords.deleted, maxLines = 2, overflow = TextOverflow.Ellipsis)
        listOfNotNull(edge.blockedReason, edge.note).joinToString(" · ").takeIf { it.isNotBlank() }?.let {
            Text(it, variant = TextVariant.Muted)
        }
    }
}

/**
 * The links a reader sees before scrolling into the task's history at all — one per run, newest
 * first — so opening a task with a long history does not mean hunting through it for one run's card.
 */
@Composable
private fun RunQuickLinks(
    runs: List<RunDto>,
    requesters: Map<String, BringIntoViewRequester>,
    coroutines: CoroutineScope,
) {
    Panel(modifier = Modifier.fillMaxWidth().testTag("task:run-links"), title = strings.taskGoToRun, icon = Lucide.History) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            runs.forEachIndexed { index, run ->
                Chip(
                    text = strings.taskRunNumber(runs.size - index),
                    selected = false,
                    onClick = { coroutines.launch { requesters[run.id]?.bringIntoView() } },
                    dot = statusTone(run.status),
                    modifier = Modifier.testTag("task:run-link-${run.id}"),
                )
            }
        }
    }
}

/** One entry of the merged timeline: a run's card or a comment, in time order. */
private sealed interface TimelineEntry {
    val sortKey: String

    data class Run(val run: RunDto, val number: Int) : TimelineEntry {
        override val sortKey: String = run.startedAt ?: run.finishedAt ?: ""
    }

    data class Comment(val comment: CommentDto) : TimelineEntry {
        override val sortKey: String = comment.createdAt ?: ""
    }
}

/**
 * Runs and comments as one feed, oldest first. They used to be two lists — runs above the
 * discussion — which hid the actual back-and-forth: an agent's report is a reply to the run just
 * before it. `sortKey` is the raw ISO-8601 timestamp: lexical order on it is chronological order,
 * enough to interleave the two kinds without parsing either.
 */
@Composable
private fun Discussion(
    runs: List<RunDto>,
    comments: List<CommentDto>,
    requesters: Map<String, BringIntoViewRequester>,
    onOpenRun: (run: RunDto, number: Int) -> Unit,
) {
    val entries = remember(runs, comments) {
        val runEntries = runs.mapIndexed { index, run -> TimelineEntry.Run(run, number = runs.size - index) }
        (runEntries + comments.map { TimelineEntry.Comment(it) }).sortedBy { it.sortKey }
    }
    Column(Modifier.fillMaxWidth().testTag("task:timeline"), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        Text(strings.taskDiscussion, variant = TextVariant.Large)
        if (entries.isEmpty()) {
            Text(strings.taskNoComments, variant = TextVariant.Muted, modifier = Modifier.testTag("task:no-comments"))
        }
        entries.forEach { entry ->
            when (entry) {
                is TimelineEntry.Run -> RunTimelineRow(
                    run = entry.run,
                    number = entry.number,
                    requester = requesters[entry.run.id],
                    onClick = { onOpenRun(entry.run, entry.number) },
                )
                is TimelineEntry.Comment -> CommentCard(entry.comment)
            }
        }
    }
}

@Composable
private fun RunTimelineRow(run: RunDto, number: Int, requester: BringIntoViewRequester?, onClick: () -> Unit) {
    val shape = Kit.shapes.xl
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (requester != null) Modifier.bringIntoViewRequester(requester) else Modifier)
            // The accent's soft fill sets a run apart from the comments around it without competing
            // with its status badge.
            .background(Kit.palette.brandSoft, shape)
            .border(1.dp, Kit.palette.brandBorder, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
            .testTag("task:run-${run.id}"),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusIcon(run.status)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                listOfNotNull(strings.taskRunNumber(number), formatTimestamp(run.startedAt), tokensBadge(run.usage))
                    .joinToString(" · "),
                variant = TextVariant.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            run.resultSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                // One clipped line: the markup comes off, the blocks stay unrendered.
                Text(markdownToPlainText(summary), variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        RunStatusBadge(run.status)
    }
}

@Composable
private fun CommentCard(comment: CommentDto) {
    // The author kind is what a reader scans for, so it wears the accent rather than the body's
    // colour: agent reports and human replies must not look alike.
    val (kindLabel, kindColor) = when (comment.authorKind) {
        "agent" -> strings.authorAgent to Kit.palette.brand
        "system" -> strings.authorSystem to Kit.colors.mutedForeground
        else -> strings.authorHuman to Kit.colors.foreground
    }
    Card(modifier = Modifier.testTag("task:comment-${comment.id}")) {
        // Who wrote it, and when — a reply from a person should read like one, not like an
        // unlabelled paragraph whose source and age the reader has to guess.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                val author = comment.authorName?.takeIf { it.isNotBlank() }
                Text(author ?: kindLabel, variant = TextVariant.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (author != null) Text(" · $kindLabel", variant = TextVariant.Small, color = kindColor, maxLines = 1)
            }
            formatTimestamp(comment.createdAt)?.let { Text(it, variant = TextVariant.Muted, maxLines = 1) }
        }
        MarkdownText(text = comment.body)
    }
}

/** Writing a reply — and attaching to it: this is the moment a person has both the file and something to say. */
@Composable
private fun CommentForm(
    comment: String,
    onComment: (String) -> Unit,
    files: List<PickedFile>,
    busy: Boolean,
    sending: Boolean,
    uploadLabel: String?,
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
    onRemoveFile: (Int) -> Unit,
    onSubmit: () -> Unit,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
        Field(label = strings.taskCommentLabel) {
            Input(
                value = comment,
                onValueChange = onComment,
                placeholder = strings.taskCommentPlaceholder,
                enabled = !busy,
                singleLine = false,
                // Comments here are replies to an agent's report, not one-liners.
                minLines = 3,
                modifier = Modifier.fillMaxWidth().testTag("task:comment-input"),
            )
        }
        AttachmentStaging(
            staged = files,
            busy = busy,
            uploadLabel = uploadLabel,
            onPickPhotos = onPickPhotos,
            onPickFiles = onPickFiles,
            onRemove = onRemoveFile,
        )
        Button(
            text = if (comment.isBlank() && files.isNotEmpty()) strings.taskCommentAttach(files.size) else strings.taskCommentSend,
            onClick = onSubmit,
            variant = ButtonVariant.Secondary,
            enabled = !busy && (comment.isNotBlank() || files.isNotEmpty()),
            loading = sending,
            leadingIcon = Lucide.Send,
            modifier = Modifier.fillMaxWidth().testTag("task:comment-send"),
        )
    }
}

/** Labels of the rail's facts the shared tables have no entry for. */
private interface TaskWords {
    val runs: String
    val project: String
    val externalId: String
    val chain: String
    val waitsForDone: String
    val deleted: String
    fun waitsForOpen(open: Int, total: Int): String
    fun blocks(count: Int): String
    fun edgeState(state: String, blocks: Boolean): String
}

private object TaskWordsRu : TaskWords {
    override val runs = "Запуски"
    override val project = "Проект"
    override val externalId = "Внешний номер"
    override val chain = "Цепочка"
    override val waitsForDone = "Ждала — всё готово"
    override val deleted = "Задача удалена"
    override fun waitsForOpen(open: Int, total: Int) = "Ждёт: ещё $open из $total"
    override fun blocks(count: Int) = "Блокирует: $count"
    override fun edgeState(state: String, blocks: Boolean) = when {
        blocks && state == "met" -> "дождалась"
        blocks -> "ждёт эту"
        state == "met" -> "готово"
        state == "blocked" -> "блок"
        else -> "ждёт"
    }
}

private object TaskWordsEn : TaskWords {
    override val runs = "Runs"
    override val project = "Project"
    override val externalId = "External ID"
    override val chain = "Chain"
    override val waitsForDone = "Waited — all done"
    override val deleted = "Task deleted"
    override fun waitsForOpen(open: Int, total: Int) = "Waits for: $open of $total left"
    override fun blocks(count: Int) = "Blocks: $count"
    override fun edgeState(state: String, blocks: Boolean) = when {
        blocks && state == "met" -> "released"
        blocks -> "waits for this"
        state == "met" -> "done"
        state == "blocked" -> "blocked"
        else -> "waiting"
    }
}

private object TaskWordsEs : TaskWords {
    override val runs = "Ejecuciones"
    override val project = "Proyecto"
    override val externalId = "ID externo"
    override val chain = "Cadena"
    override val waitsForDone = "Esperaba — todo listo"
    override val deleted = "Tarea eliminada"
    override fun waitsForOpen(open: Int, total: Int) = "Espera: faltan $open de $total"
    override fun blocks(count: Int) = "Bloquea: $count"
    override fun edgeState(state: String, blocks: Boolean) = when {
        blocks && state == "met" -> "liberada"
        blocks -> "espera esta"
        state == "met" -> "listo"
        state == "blocked" -> "bloqueada"
        else -> "esperando"
    }
}

private val taskWords: TaskWords
    get() = when (AppLocale.lang) {
        Lang.Ru -> TaskWordsRu
        Lang.En -> TaskWordsEn
        Lang.Es -> TaskWordsEs
    }
