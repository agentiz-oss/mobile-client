package com.example.app.uploads

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Upload
import androidx.compose.runtime.collectAsState
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import com.example.app.data.TaskDto
import com.example.app.data.UploadCenter
import com.example.app.data.UploadJob
import com.example.app.data.UploadState
import com.example.app.i18n.strings
import com.example.app.platform.rememberFilePicker
import com.example.app.ui.ScreenHeader
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Meter
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import kotlinx.coroutines.CancellationException

/** Where the «add files» flow stands: nothing open, choosing a project, or choosing a task in one. */
private sealed interface Picking {
    data object None : Picking
    data object Project : Picking
    data class Task(val project: ProjectDto) : Picking
}

@Composable
fun UploadsScreen(session: Session) {
    val jobs by UploadCenter.jobs.collectAsState()
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val scope = rememberCoroutineScope()

    var picking by remember { mutableStateOf<Picking>(Picking.None) }
    var target by remember { mutableStateOf<TaskDto?>(null) }
    var projects by remember { mutableStateOf<List<ProjectDto>?>(null) }
    var tasks by remember { mutableStateOf<List<TaskDto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberFilePicker(onPicked = { files ->
        val task = target ?: return@rememberFilePicker
        files.forEach { UploadCenter.enqueue(task.id, task.title, it) }
    })

    LaunchedEffect(picking) {
        error = null
        try {
            when (val step = picking) {
                Picking.Project -> projects = api.projects(session.token)
                is Picking.Task -> { tasks = null; tasks = api.tasks(session.token, step.project.id) }
                Picking.None -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        }
    }

    Page(PageWidth.Default, Modifier.testTag("uploads:page")) {
        ScreenHeader(title = strings.menuUploads)
        Column(verticalArrangement = Arrangement.spacedBy(Kit.spacing.md)) {
            when (val step = picking) {
                Picking.None -> {
                    Button(
                        text = strings.uploadsAdd,
                        leadingIcon = Lucide.Upload,
                        onClick = { picking = Picking.Project },
                        modifier = Modifier.testTag("uploads:add"),
                    )
                }
                Picking.Project -> Panel(title = strings.uploadsPickProject) {
                    error?.let { Text(it, color = Kit.colors.destructive) }
                    projects?.forEach { project ->
                        Button(text = project.name, variant = ButtonVariant.Outline, onClick = { picking = Picking.Task(project) },
                            modifier = Modifier.fillMaxWidth())
                    }
                    Button(text = strings.cancel, variant = ButtonVariant.Ghost, onClick = { picking = Picking.None })
                }
                is Picking.Task -> Panel(title = "${strings.uploadsPickTask} · ${step.project.name}") {
                    error?.let { Text(it, color = Kit.colors.destructive) }
                    val list = tasks
                    if (list != null && list.isEmpty()) Text(strings.uploadsNoTasks, color = Kit.colors.mutedForeground)
                    list?.forEach { task ->
                        Button(text = task.title, variant = ButtonVariant.Outline, modifier = Modifier.fillMaxWidth(), onClick = {
                            target = task
                            picking = Picking.None
                            filePicker.pickFiles()
                        })
                    }
                    Button(text = strings.back, variant = ButtonVariant.Ghost, onClick = { picking = Picking.Project })
                }
            }

            if (jobs.isEmpty()) {
                EmptyState(icon = Lucide.Upload, title = strings.uploadsEmptyTitle, description = strings.uploadsEmptyHint)
            } else {
                jobs.sortedByDescending { it.createdAt }.forEach { job ->
                    UploadRow(job, onRetry = { UploadCenter.retry(job.id) },
                        onRemove = { UploadCenter.remove(job.id, session, scope) })
                }
                if (jobs.any { it.state == UploadState.DONE }) {
                    Button(text = strings.uploadsClearDone, variant = ButtonVariant.Ghost, onClick = { UploadCenter.clearFinished() })
                }
            }
        }
    }
}

@Composable
private fun UploadRow(job: UploadJob, onRetry: () -> Unit, onRemove: () -> Unit) {
    val (label, tone) = when (job.state) {
        UploadState.UPLOADING -> strings.uploadsStateUploading to Tone.Running
        UploadState.WAITING -> strings.uploadsStateWaiting to Tone.Warn
        UploadState.FAILED -> strings.uploadsStateFailed to Tone.Danger
        UploadState.DONE -> strings.uploadsStateDone to Tone.Success
        else -> strings.uploadsStateQueued to Tone.Muted
    }
    Panel(modifier = Modifier.testTag("uploads:job:${job.id}")) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(job.fileName, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            StatusBadge(label, tone)
        }
        Text(job.taskTitle, variant = TextVariant.Small, color = Kit.colors.mutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (job.state != UploadState.DONE) {
            Meter(value = if (job.size > 0) job.sent.toFloat() / job.size else 0f, modifier = Modifier.fillMaxWidth())
            Text(strings.uploadsProgress(job.sent, job.size), variant = TextVariant.Small, color = Kit.colors.mutedForeground)
        }
        job.error?.takeIf { job.state == UploadState.FAILED || job.state == UploadState.WAITING }?.let {
            Text(it, variant = TextVariant.Small, color = Kit.colors.destructive)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            if (job.state == UploadState.FAILED || job.state == UploadState.WAITING) {
                Button(text = strings.retry, variant = ButtonVariant.Outline, onClick = onRetry)
            }
            Button(text = strings.uploadsRemove, variant = ButtonVariant.Ghost, onClick = onRemove)
        }
    }
}
