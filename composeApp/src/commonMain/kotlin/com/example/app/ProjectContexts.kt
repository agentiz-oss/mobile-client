package com.example.app

import com.example.app.data.ProjectDto
import com.example.app.host.waitingIn
import cx.m42.superizer.ContextPort
import cx.m42.superizer.ContextStatus
import cx.m42.superizer.HostContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The id of «Все проекты» in the switcher; a project's own id never looks like this. */
internal const val ALL_PROJECTS = "*"

/**
 * The projects as the library's context switcher lists them — the way RestoApp lists its servers.
 *
 * Choosing one does not rebuild anything: it points [HostService.projectScope] at the project and
 * every project-bound screen (inbox, tasks, runs, Home) narrows itself. That is the whole reason a
 * project is a *context* here and not a filter inside each app: one choice in one place, always
 * visible in the phone's top bar and at the head of the desktop's sidebar, and the same everywhere.
 */
internal class ProjectContexts(
    private val service: HostService,
    scope: CoroutineScope,
) : ContextPort {

    override val contexts: StateFlow<List<HostContext>> =
        combine(service.projects, service.summary) { projects, summary ->
            val all = HostContext(ALL_PROJECTS, words.allProjects)
            listOf(all) + projects.map { it.toContext(summary.waitingIn(it.id)) }
        }.stateIn(scope, SharingStarted.Eagerly, listOf(HostContext(ALL_PROJECTS, words.allProjects)))

    override val current: StateFlow<HostContext?> =
        combine(contexts, service.projectScope) { list, chosen ->
            list.firstOrNull { it.id == (chosen ?: ALL_PROJECTS) } ?: list.first()
        }.stateIn(scope, SharingStarted.Eagerly, HostContext(ALL_PROJECTS, words.allProjects))

    override fun switchTo(id: String) = service.selectProject(id.takeIf { it != ALL_PROJECTS })

    override fun title(langTag: String): String = words.projects

    private fun ProjectDto.toContext(waiting: Int): HostContext = HostContext(
        id = id,
        title = name,
        subtitle = null,
        // «3» in the amber of «ждёт вас»; a stopped project says so instead, as a project is stopped.
        status = when {
            !isActive -> ContextStatus(words.projectOff, null)
            waiting > 0 -> ContextStatus(waiting.toString(), "warning")
            else -> null
        },
    )
}
