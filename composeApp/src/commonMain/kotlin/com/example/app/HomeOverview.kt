package com.example.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.Inbox
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Server
import com.example.app.data.InboxItemDto
import com.example.app.data.LocalStore
import com.example.app.data.ProjectDto
import com.example.app.format.formatWaiting
import com.example.app.i18n.strings
import com.example.app.data.RunDto
import com.example.app.host.inScope
import com.example.app.host.scoped
import com.example.app.ui.LocalAgentizHost
import com.example.app.ui.RunStatusBadge
import com.example.app.ui.SkeletonRows
import cx.m42.superizer.kit.Notice
import com.example.app.ui.rememberApi
import cx.m42.superizer.app.AppId
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Grid
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.NameMark
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageHeader
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Pill
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.Stat
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.byWindow
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.ui.shell.ShellScope

/** How many inbox rows Home shows before it sends the reader to the inbox itself. */
private const val HOME_INBOX_ROWS = 5

/**
 * Home, «Обзор»: the three numbers the menu's marks repeat, what waits on the person, and the
 * projects. Nothing here is decided or answered — every row is a door into the app that owns it,
 * so Home never grows a second implementation of an inbox row's buttons.
 *
 * The numbers are the host's own counters ([Connection.service]); only the project list is asked
 * for here, seeded from the cache so Home is never an empty page on the way in.
 */
@Composable
internal fun HomeOverview(connection: Connection, shell: ShellScope) {
    val service = connection.service
    val session by service.session.collectAsState()
    val projectScope by service.projectScope.collectAsState()
    // Everything below is the project in force: the same rule the apps' lists use.
    val summary = service.summary.collectAsState().value.scoped(projectScope)
    val allAlerts = service.summary.collectAsState().value.workerAlerts.total
    val activeRuns by service.activeRuns.collectAsState()
    val projects by service.projects.collectAsState()
    val running = service.activeList.collectAsState().value.filter { inScope(projectScope, it.projectId) }
    val project = projects.firstOrNull { it.id == projectScope }

    LaunchedEffect(session.serverUrl, session.token) {
        // Coming Home is a moment worth a fresh number: something was probably just answered.
        service.refreshSummary()
    }

    Page(PageWidth.Default, Modifier.testTag("home:overview")) {
        PageHeader(title = words.overview, description = project?.name ?: words.overviewHint)

        // The queue's plumbing is the installation's, not a project's: it shows once, wherever the person is,
        // and only when there is something to do — a worker that cannot log in stops everybody's runs.
        if (allAlerts > 0) {
            Notice(
                tone = Tone.Danger,
                icon = Lucide.Server,
                title = words.workersNeedAttention,
                text = strings.menuWorkers,
                modifier = Modifier.kitClickable { shell.openApp(AppId("workers")) }.testTag("home:workers-alert"),
            )
        }

        Grid(columns = byWindow(1, 2, 2)) {
            Stat(
                label = strings.menuInbox,
                value = summary.actionableCount.toString(),
                hint = if (summary.actionableCount > 0) words.waitingForYou else words.nothingWaiting,
                icon = Lucide.Inbox,
                tone = if (summary.actionableCount > 0) Tone.Running else Tone.Neutral,
                onClick = { shell.openApp(AppId("inbox")) },
                modifier = Modifier.testTag("home:stat-inbox"),
            )
            Stat(
                label = strings.menuRuns,
                value = activeRuns.toString(),
                hint = words.runsInFlightHint,
                icon = Lucide.Play,
                onClick = { shell.openApp(AppId("runs")) },
                modifier = Modifier.testTag("home:stat-runs"),
            )
        }

        // The subscriptions pinned from «Воркеры» («На главную»): what is left of each limit.
        // Home is drawn by the shell, outside any app's StackInstance, so LocalAgentizHost is not
        // provided here and its default is error(...) — which killed the app on the first frame
        // whenever a subscription was pinned (TestFlight 1.0 (63)). Hand it the host explicitly.
        CompositionLocalProvider(LocalAgentizHost provides service) {
            HomeLimitsPanel(session) { shell.openApp(AppId("workers")) }
        }

        Grid(columns = byWindow(1, 1, 5), spans = byWindow(listOf(1), listOf(1), listOf(3, 2))) {
            WaitingPanel(summary.items.filter { it.dismissedAt == null }, summary.actionableCount) { shell.openApp(AppId("inbox")) }
            if (projectScope == null) {
                // «Все проекты»: the way into one is a row here, or the switcher — and then everything follows it.
                ProjectsPanel(projects.takeIf { it.isNotEmpty() } ?: LocalStore.loadProjects()) { service.selectProject(it.id) }
            } else {
                RunningPanel(running) { shell.openApp(AppId("runs")) }
            }
        }
    }
}

@Composable
private fun RunningPanel(runs: List<RunDto>, openRuns: () -> Unit) {
    Panel(title = words.runningNow, flush = runs.isNotEmpty()) {
        if (runs.isEmpty()) {
            EmptyState(Lucide.Play, words.nothingRunning, words.nothingRunningHint)
            return@Panel
        }
        runs.take(HOME_INBOX_ROWS).forEachIndexed { index, run ->
            if (index > 0) Separator()
            Row(
                Modifier.fillMaxWidth().kitClickable(onClick = openRuns).padding(horizontal = 16.dp, vertical = 12.dp).testTag("home:run-${run.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(run.taskTitle.orEmpty().ifBlank { run.id }, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                RunStatusBadge(run.status)
            }
        }
    }
}

@Composable
private fun WaitingPanel(items: List<InboxItemDto>, actionable: Int, openInbox: () -> Unit) {
    Panel(
        title = words.waitingForYou,
        flush = items.isNotEmpty(),
        action = if (items.isEmpty()) null else ({
            Button(text = words.allInbox, onClick = openInbox, variant = ButtonVariant.Ghost, size = ButtonSize.Sm, modifier = Modifier.testTag("home:all-inbox"))
        }),
    ) {
        if (items.isEmpty()) {
            EmptyState(Lucide.Inbox, words.nothingWaiting, words.nothingWaitingHint)
            return@Panel
        }
        items.take(HOME_INBOX_ROWS).forEachIndexed { index, item ->
            if (index > 0) Separator()
            Row(
                Modifier.fillMaxWidth().kitClickable(onClick = openInbox).padding(horizontal = 16.dp, vertical = 12.dp).testTag("home:inbox-${item.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // The badge is the server's word for the kind of waiting; shown as it comes.
                        if (item.badge.isNotBlank()) Pill(item.badge, Tone.Running)
                        formatWaiting(item.waitingSince)?.let { Text(it, variant = TextVariant.Muted, maxLines = 1) }
                    }
                    Text(item.headline.ifBlank { item.taskTitle.orEmpty() }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val where = listOfNotNull(item.projectName?.takeIf { it.isNotBlank() }, item.taskTitle?.takeIf { it.isNotBlank() && it != item.headline })
                    if (where.isNotEmpty()) Text(where.joinToString(" · "), variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
            }
        }
        // The rows above are a preview; the number says how much is behind the door.
        if (actionable > HOME_INBOX_ROWS) {
            Separator()
            Text(
                "+${actionable - HOME_INBOX_ROWS}",
                Modifier.fillMaxWidth().kitClickable(onClick = openInbox).padding(horizontal = 16.dp, vertical = 12.dp),
                variant = TextVariant.Muted,
            )
        }
    }
}

@Composable
private fun ProjectsPanel(projects: List<ProjectDto>?, open: (ProjectDto) -> Unit) {
    Panel(title = words.projects, flush = !projects.isNullOrEmpty()) {
        when {
            projects == null -> SkeletonRows(rows = 3, rowHeight = 44.dp)
            projects.isEmpty() -> EmptyState(Lucide.FolderGit2, words.noProjects, words.noProjectsHint)
            else -> projects.forEachIndexed { index, project ->
                if (index > 0) Separator()
                Row(
                    Modifier.fillMaxWidth().kitClickable { open(project) }.padding(horizontal = 16.dp, vertical = 10.dp).testTag("home:project-${project.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    NameMark(project.name, 34.dp, dimmed = !project.isActive)
                    Column(Modifier.weight(1f)) {
                        Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        project.description?.takeIf { it.isNotBlank() }?.let {
                            Text(it, variant = TextVariant.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
                }
            }
        }
    }
}
