package com.example.app.projects

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FunnelX
import com.composables.icons.lucide.ListTodo
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Plus
import com.example.app.data.LocalStore
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import com.example.app.data.TaskDto
import com.example.app.format.formatTimestamp
import com.example.app.i18n.strings
import com.example.app.platform.PickedFile
import com.example.app.platform.rememberFilePicker
import com.example.app.screens.AttachmentStaging
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.TaskStatusBadge
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import com.example.app.ui.statusTone
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Chip
import cx.m42.superizer.kit.DataTable
import cx.m42.superizer.kit.Dialog
import cx.m42.superizer.kit.DialogActions
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Field
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Input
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
import kotlinx.coroutines.launch

/**
 * The order the status chips stand in: the life of a task, so the filter row reads the same way
 * whichever states the list happens to hold. A status this build does not know goes last, as the
 * server spelled it.
 */
private val STATUS_ORDER = listOf(
    "new", "queued", "running", "waiting_input", "waiting_review", "done", "failed", "cancelled", "ignored",
)

/**
 * Tasks of one project: the list, a filter over it, and a dialog to add one. Creating a task does
 * not start a pipeline — that is a deliberate second step on the task's page, so a half-written
 * task is never executed by accident.
 *
 * Seeded from the last successful load for this project, like the project list. The list does not
 * poll (the legacy screen did not either); it reloads by pull and whenever it becomes the top
 * screen again — coming back from a task whose run was just started is exactly when its status
 * moved.
 */
@Composable
internal fun TasksScreen(
    session: Session,
    project: ProjectDto,
    onOpenTask: (TaskDto) -> Unit,
    filter: TaskFilter = TaskFilter(),
    onFilter: (TaskFilter) -> Unit = {},
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val active = LocalFrameActive.current
    val scope = rememberCoroutineScope()
    val currentSession by rememberUpdatedState(session)

    var tasks by remember(project.id) { mutableStateOf(LocalStore.loadTasks(project.id)) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    var refreshing by remember { mutableStateOf(false) }

    var composing by remember { mutableStateOf(false) }
    val draft = remember { TaskDraft() }

    LaunchedEffect(api, project.id, active, reloadKey) {
        if (!active) return@LaunchedEffect
        try {
            val loaded = api.tasks(currentSession.token, project.id)
            tasks = loaded
            error = null
            LocalStore.saveTasks(project.id, loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        } finally {
            refreshing = false
        }
    }

    // Files cannot be uploaded before the task exists — an attachment belongs to a task id — so
    // they wait in the draft and go up right after it is created.
    val filePicker = rememberFilePicker(onPicked = { picked -> if (!draft.busy) draft.files += picked })

    fun submit() {
        if (draft.busy || draft.title.isBlank()) return
        draft.busy = true
        draft.error = null
        scope.launch {
            try {
                // A second press after a failed upload must not create the task twice: it already
                // exists, only the files that did not go up are left in the draft.
                val task = draft.created ?: api.createTask(
                    currentSession.token,
                    project.id,
                    draft.title.trim(),
                    draft.description.trim().ifBlank { null },
                    parseTags(draft.tags),
                ).also { created ->
                    draft.created = created
                    val updated = listOf(created) + tasks.orEmpty().filter { it.id != created.id }
                    tasks = updated
                    LocalStore.saveTasks(project.id, updated)
                }
                // After creation, not before: the upload endpoint is addressed by task id, and a
                // task that failed validation must not leave orphaned files behind it. One file per
                // request, removed from the draft once it is up, so a retry sends only the rest.
                val total = draft.files.size
                var index = 0
                while (draft.files.isNotEmpty()) {
                    val file = draft.files.first()
                    draft.uploadLabel = strings.attachmentUploading(index + 1, total, file.fileName)
                    api.uploadAttachment(currentSession.token, task.id, file.fileName, file.mimeType, file.bytes)
                    draft.files.removeAt(0)
                    index++
                }
                draft.clear()
                composing = false
                onOpenTask(task)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val reason = errorText(e)
                draft.error = if (draft.created != null) "${projectsWords().createdUploadFailed}\n$reason" else reason
            } finally {
                draft.uploadLabel = null
                draft.busy = false
            }
        }
    }

    TaskList(
        project = project,
        tasks = tasks,
        error = error,
        refreshing = refreshing,
        // A refresh under a half-typed task would be an odd thing to offer mid-sentence.
        pullEnabled = !composing && !draft.busy,
        filter = filter,
        onFilter = onFilter,
        onRefresh = {
            refreshing = true
            reloadKey++
        },
        onRetry = { reloadKey++ },
        onNewTask = { composing = true },
        onOpenTask = onOpenTask,
    )

    if (composing) {
        NewTaskDialog(
            draft = draft,
            onPickPhotos = { filePicker.pickImages() },
            onPickFiles = { filePicker.pickFiles() },
            onSubmit = ::submit,
            // The dim or back only hides the form: what was typed is still there when it reopens.
            onDismiss = { if (!draft.busy) composing = false },
            onCancel = {
                if (!draft.busy) {
                    composing = false
                    draft.clear()
                }
            },
        )
    }
}

/** The task being written. Outlives the dialog, so closing it by the dim does not lose the text. */
internal class TaskDraft {
    var title by mutableStateOf("")
    var description by mutableStateOf("")
    var tags by mutableStateOf("")
    val files = mutableStateListOf<PickedFile>()
    var busy by mutableStateOf(false)
    var uploadLabel by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    /** Set once the server has the task: from then on only its files are left to send. */
    var created by mutableStateOf<TaskDto?>(null)

    fun clear() {
        title = ""
        description = ""
        tags = ""
        files.clear()
        error = null
        created = null
    }
}

/** `bug, ui ,, bug` → `[bug, ui]`: the tags field is one line of comma-separated words. */
internal fun parseTags(raw: String): List<String> =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

/** The tasks that pass [filter]. */
internal fun applyFilter(tasks: List<TaskDto>, filter: TaskFilter): List<TaskDto> = tasks.filter { task ->
    (filter.status == null || task.status == filter.status) && (filter.tag == null || filter.tag in task.tags)
}

/** The statuses the chips offer: those present, plus the selected one so it never vanishes from under the person. */
internal fun statusChoices(tasks: List<TaskDto>, selected: String?): List<String> {
    val present = (tasks.map { it.status } + listOfNotNull(selected)).toSet()
    return STATUS_ORDER.filter { it in present } + present.filter { it !in STATUS_ORDER }.sorted()
}

/**
 * The list, given its data. A phone gets rows; a tablet or a desktop gets a table, because the
 * reader there compares tasks by status and age down a column.
 */
@Composable
internal fun TaskList(
    project: ProjectDto,
    tasks: List<TaskDto>?,
    error: String?,
    refreshing: Boolean,
    pullEnabled: Boolean,
    filter: TaskFilter,
    onFilter: (TaskFilter) -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onNewTask: () -> Unit,
    onOpenTask: (TaskDto) -> Unit,
) {
    if (tasks == null) {
        Page(PageWidth.Default, scroll = false) {
            TasksHeader(project, onNewTask)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 5, rowHeight = 56.dp)
            }
        }
        return
    }
    val words = projectsWords()
    PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, enabled = pullEnabled, modifier = Modifier.fillMaxSize()) {
        // A scrolling page rather than a lazy list: the mobile API returns a project's tasks in one
        // answer, and a filter that keeps its place needs the whole list anyway.
        Page(PageWidth.Default, Modifier.testTag("tasks:list")) {
            TasksHeader(project, onNewTask)

            // A create or refresh error while the list already has content: keep the list, show why.
            if (error != null) StaleNotice(message = error, onRetry = onRetry)

            if (tasks.isEmpty()) {
                EmptyState(
                    icon = Lucide.ListTodo,
                    title = strings.tasksEmpty,
                    description = words.tasksEmptyHint,
                    modifier = Modifier.testTag("tasks:empty"),
                    action = { Button(strings.tasksNew, onNewTask, leadingIcon = Lucide.Plus) },
                )
            } else {
                FilterRow(tasks, filter, onFilter)
                FilteredTasks(applyFilter(tasks, filter), onFilter, onOpenTask)
            }
        }
    }
}

@Composable
private fun FilteredTasks(shown: List<TaskDto>, onFilter: (TaskFilter) -> Unit, onOpenTask: (TaskDto) -> Unit) {
    val words = projectsWords()
    when {
        shown.isEmpty() -> EmptyState(
            icon = Lucide.FunnelX,
            title = words.nothingMatches,
            description = words.nothingMatchesHint,
            modifier = Modifier.testTag("tasks:no-match"),
            action = {
                Button(
                    words.filterReset,
                    { onFilter(TaskFilter()) },
                    Modifier.testTag("tasks:filter-reset"),
                    variant = ButtonVariant.Outline,
                )
            },
        )
        LocalWindowClass.current == WindowClass.Compact -> Panel(Modifier.fillMaxWidth(), flush = true) {
            shown.forEachIndexed { index, task ->
                if (index > 0) Separator()
                TaskRow(task, onClick = { onOpenTask(task) })
            }
        }
        else -> TaskTable(shown, full = LocalWindowClass.current == WindowClass.Expanded, onOpenTask = onOpenTask)
    }
}

@Composable
private fun TasksHeader(project: ProjectDto, onNewTask: () -> Unit) {
    Box(Modifier.testTag("tasks:header")) {
        ScreenHeader(
            title = project.name,
            description = project.slug.takeIf { it.isNotBlank() },
            actions = {
                Button(strings.tasksNew, onNewTask, Modifier.testTag("tasks:new"), leadingIcon = Lucide.Plus)
            },
        )
    }
}

/**
 * The filter row: always on screen, never behind a button; it scrolls sideways when the chips do
 * not fit. Statuses, then — when any task carries one — tags, each a single choice that a second
 * tap clears.
 */
@Composable
private fun FilterRow(tasks: List<TaskDto>, filter: TaskFilter, onFilter: (TaskFilter) -> Unit) {
    val words = projectsWords()
    Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("tasks:filters"),
            horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
        ) {
            Chip(
                text = words.filterAll,
                selected = filter.status == null,
                onClick = { onFilter(filter.copy(status = null)) },
                modifier = Modifier.testTag("tasks:filter-all"),
                count = tasks.size,
            )
            statusChoices(tasks, filter.status).forEach { status ->
                Chip(
                    text = strings.taskState(status) ?: status,
                    selected = filter.status == status,
                    onClick = { onFilter(filter.copy(status = if (filter.status == status) null else status)) },
                    modifier = Modifier.testTag("tasks:filter-$status"),
                    count = tasks.count { it.status == status },
                    dot = statusTone(status),
                )
            }
        }
        val tags = (tasks.flatMap { it.tags } + listOfNotNull(filter.tag)).distinct().sorted()
        if (tags.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).testTag("tasks:tag-filters"),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                tags.forEach { tag ->
                    Chip(
                        text = "#$tag",
                        selected = filter.tag == tag,
                        onClick = { onFilter(filter.copy(tag = if (filter.tag == tag) null else tag)) },
                        modifier = Modifier.testTag("tasks:tag-$tag"),
                    )
                }
            }
        }
    }
}

@Composable
private fun TagPills(tags: List<String>) {
    if (tags.isEmpty()) return
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        tags.forEach { Pill(it, Tone.Muted) }
    }
}

/** One task on a phone: the title with its status, the tags and the age under it. */
@Composable
private fun TaskRow(task: TaskDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .kitClickable(onClick = onClick)
            .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
            .testTag("tasks:row-${task.id}"),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm), verticalAlignment = Alignment.Top) {
                Text(text = task.title, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                TaskStatusBadge(task.status)
            }
            TagPills(task.tags)
            formatTimestamp(task.createdAt)?.let { Text(text = it, variant = TextVariant.Muted, maxLines = 1) }
        }
        Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
    }
}

/**
 * The same tasks as a table. [full] is the desktop's set of columns; a tablet folds the tags under
 * the title, so nothing a phone row says is missing from either.
 */
@Composable
private fun TaskTable(tasks: List<TaskDto>, full: Boolean, onOpenTask: (TaskDto) -> Unit) {
    val words = projectsWords()
    val columns = buildList<TableColumn<TaskDto>> {
        add(
            TableColumn(words.columnTask, weight = 3f) { task ->
                Column(
                    Modifier.padding(vertical = Kit.spacing.sm).testTag("tasks:row-${task.id}"),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(text = task.title, variant = TextVariant.Small, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (!full) TagPills(task.tags)
                }
            },
        )
        add(TableColumn(words.columnStatus, weight = 1.2f) { task -> TaskStatusBadge(task.status) })
        if (full) add(TableColumn(words.columnTags, weight = 1.6f) { task -> TagPills(task.tags) })
        add(
            TableColumn(words.columnCreated, weight = 1.2f) { task ->
                formatTimestamp(task.createdAt)?.let { Text(text = it, variant = TextVariant.Small, maxLines = 1) }
            },
        )
    }
    DataTable(
        rows = tasks,
        columns = columns,
        modifier = Modifier.testTag("tasks:table"),
        onRow = onOpenTask,
    )
}

/**
 * The new task as a kit dialog — a centred card in a wide window, a sheet from the bottom on a
 * phone. A short form over the list rather than a page of its own: the person stays where the task
 * will appear, and the list keeps its filter and scroll underneath.
 */
@Composable
private fun NewTaskDialog(
    draft: TaskDraft,
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
    onCancel: () -> Unit,
) {
    val words = projectsWords()
    // Once the task exists its text is the server's: editing it here would be a lie about what was sent.
    val editable = !draft.busy && draft.created == null
    Dialog(
        onDismiss = onDismiss,
        title = strings.tasksNew,
        description = words.newTaskHint,
        icon = Lucide.Plus,
        closeLabel = strings.close,
        footer = {
            DialogActions(
                confirm = if (draft.busy) strings.taskCreating else strings.taskCreate,
                onConfirm = onSubmit,
                cancel = strings.cancel,
                onCancel = onCancel,
                enabled = draft.title.isNotBlank() && !draft.busy,
                loading = draft.busy,
            )
        },
    ) {
        Field(strings.taskTitleLabel) {
            Input(
                value = draft.title,
                onValueChange = { draft.title = it },
                modifier = Modifier.testTag("tasks:new-title"),
                placeholder = strings.taskTitlePlaceholder,
                label = strings.taskTitleLabel,
                enabled = editable,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
        }
        Field(strings.taskDescriptionLabel) {
            Input(
                value = draft.description,
                onValueChange = { draft.description = it },
                modifier = Modifier.testTag("tasks:new-description"),
                placeholder = strings.taskDescriptionPlaceholder,
                label = strings.taskDescriptionLabel,
                enabled = editable,
                // A description is prose, not a line: it wraps and grows rather than scrolling
                // sideways through what was just typed.
                singleLine = false,
                minLines = 3,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
        }
        Field(words.tagsLabel, description = words.tagsHint) {
            Input(
                value = draft.tags,
                onValueChange = { draft.tags = it },
                modifier = Modifier.testTag("tasks:new-tags"),
                placeholder = words.tagsPlaceholder,
                label = words.tagsLabel,
                enabled = editable,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Done),
            )
        }
        // A screenshot is often the clearest half of a task; asking for it here means the run
        // started from the task's page already has it.
        AttachmentStaging(
            staged = draft.files,
            busy = draft.busy,
            uploadLabel = draft.uploadLabel,
            onPickPhotos = onPickPhotos,
            onPickFiles = onPickFiles,
            onRemove = { index -> if (!draft.busy) draft.files.removeAt(index) },
        )
        draft.error?.let {
            Text(text = it, color = Kit.colors.destructive, modifier = Modifier.testTag("tasks:new-error"))
        }
    }
}
