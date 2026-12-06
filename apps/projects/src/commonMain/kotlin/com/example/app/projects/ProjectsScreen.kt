package com.example.app.projects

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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ChevronRight
import com.composables.icons.lucide.FolderGit2
import com.composables.icons.lucide.Lucide
import com.example.app.data.LocalStore
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import com.example.app.i18n.strings
import com.example.app.ui.LocalFrameActive
import com.example.app.ui.PullToRefresh
import com.example.app.ui.RetryState
import com.example.app.ui.ScreenHeader
import com.example.app.ui.SkeletonRows
import com.example.app.ui.StaleNotice
import com.example.app.ui.rememberApi
import com.example.app.ui.rememberErrorText
import cx.m42.superizer.kit.Card
import cx.m42.superizer.kit.EmptyState
import cx.m42.superizer.kit.Grid
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Page
import cx.m42.superizer.kit.PageWidth
import cx.m42.superizer.kit.Panel
import cx.m42.superizer.kit.Separator
import cx.m42.superizer.kit.StatusBadge
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.byWindow
import cx.m42.superizer.kit.kitClickable
import kotlinx.coroutines.CancellationException

/**
 * The app's first screen: the projects the signed-in person belongs to, from the mobile API.
 *
 * Seeded from the last successful load, so a returning person sees their projects at once; the
 * skeleton is only for a first visit with nothing cached. Reloaded each time it becomes the top
 * screen again — the legacy app rebuilt it on every return, and a project created in the panel
 * meanwhile should be there when the person comes back.
 */
@Composable
fun ProjectsScreen(
    session: Session,
    userLabel: String,
    onOpenProject: (ProjectDto) -> Unit,
) {
    val api = rememberApi(session)
    val errorText = rememberErrorText()
    val active = LocalFrameActive.current
    val currentSession by rememberUpdatedState(session)

    var projects by remember { mutableStateOf(LocalStore.loadProjects()) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    // Tracked apart from the first load so a pull replaces neither the list nor the error state:
    // the old content stays under the spinner until the new content arrives.
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(api, active, reloadKey) {
        if (!active) return@LaunchedEffect
        try {
            val loaded = api.projects(currentSession.token)
            projects = loaded
            error = null
            LocalStore.saveProjects(loaded)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            error = errorText(e)
        } finally {
            refreshing = false
        }
    }

    ProjectList(
        projects = projects,
        error = error,
        userLabel = userLabel,
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            reloadKey++
        },
        onRetry = { reloadKey++ },
        onOpenProject = onOpenProject,
    )
}

/**
 * The list, given its data. A phone gets rows in one panel; a wider window gets a grid of cards,
 * because a project is read by its name and description, not compared column by column.
 */
@Composable
internal fun ProjectList(
    projects: List<ProjectDto>?,
    error: String?,
    userLabel: String?,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenProject: (ProjectDto) -> Unit,
) {
    if (projects == null) {
        Page(PageWidth.Default, scroll = false) {
            ProjectsHeader(userLabel)
            if (error != null) {
                RetryState(message = error, onRetry = onRetry, modifier = Modifier.weight(1f))
            } else {
                SkeletonRows(rows = 4, rowHeight = 72.dp)
            }
        }
        return
    }
    PullToRefresh(refreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize()) {
        // A scrolling page, not a lazy list: a person belongs to a handful of projects. An empty
        // list stays inside the same page, so it is still pullable.
        Page(PageWidth.Default, Modifier.testTag("projects:list")) {
            ProjectsHeader(userLabel)

            // A failed refresh keeps the list it could not replace and says why above it.
            if (error != null) StaleNotice(message = error, onRetry = onRetry)

            when {
                projects.isEmpty() -> EmptyState(
                    icon = Lucide.FolderGit2,
                    title = strings.projectsEmpty,
                    description = projectsWords().projectsEmptyHint,
                    modifier = Modifier.testTag("projects:empty"),
                )
                LocalWindowClass.current == WindowClass.Compact -> Panel(Modifier.fillMaxWidth(), flush = true) {
                    projects.forEachIndexed { index, project ->
                        if (index > 0) Separator()
                        ProjectRow(project, onClick = { onOpenProject(project) })
                    }
                }
                else -> Grid(byWindow(1, 2, 3), Modifier.fillMaxWidth(), gap = Kit.spacing.lg) {
                    projects.forEach { project -> ProjectCard(project, onClick = { onOpenProject(project) }) }
                }
            }
        }
    }
}

@Composable
private fun ProjectsHeader(userLabel: String?) {
    Box(Modifier.testTag("projects:header")) {
        ScreenHeader(title = strings.projectsTitle, description = userLabel?.takeIf { it.isNotBlank() })
    }
}

/** Active or not, as a status: an inactive project is muted rather than coloured. */
@Composable
private fun ProjectStatus(project: ProjectDto) {
    StatusBadge(
        label = if (project.isActive) strings.projectActive else strings.projectInactive,
        tone = if (project.isActive) Tone.Success else Tone.Muted,
    )
}

@Composable
private fun ProjectRow(project: ProjectDto, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .kitClickable(onClick = onClick)
            .padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)
            .testTag("projects:row-${project.id}"),
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = project.name,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ProjectStatus(project)
            }
            if (project.slug.isNotBlank()) {
                Text(text = project.slug, variant = TextVariant.Mono, color = Kit.colors.mutedForeground, maxLines = 1)
            }
            project.description?.takeIf { it.isNotBlank() }?.let {
                Text(text = it, variant = TextVariant.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(Lucide.ChevronRight, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
    }
}

@Composable
private fun ProjectCard(project: ProjectDto, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxSize().testTag("projects:row-${project.id}"),
        onClick = onClick,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.md), verticalAlignment = Alignment.Top) {
            Text(
                text = project.name,
                modifier = Modifier.weight(1f),
                variant = TextVariant.Large,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            ProjectStatus(project)
        }
        if (project.slug.isNotBlank()) {
            Text(text = project.slug, variant = TextVariant.Mono, color = Kit.colors.mutedForeground, maxLines = 1)
        }
        project.description?.takeIf { it.isNotBlank() }?.let {
            Text(text = it, variant = TextVariant.Muted, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
