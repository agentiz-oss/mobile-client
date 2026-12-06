package com.example.app.projects

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.data.LocalStore
import com.example.app.data.ProjectDto
import com.example.app.host.AgentizHost
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import com.example.app.i18n.strings
import com.example.app.ui.Frame
import com.example.app.ui.FrameScope
import com.example.app.ui.Frames
import com.example.app.ui.StackInstance
import cx.m42.superizer.app.AppConfigSpec
import cx.m42.superizer.app.AppIcon
import cx.m42.superizer.app.AppId
import cx.m42.superizer.app.AppInstance
import cx.m42.superizer.app.AppManifest
import cx.m42.superizer.app.AppMetadata
import cx.m42.superizer.app.AppSetupContext
import cx.m42.superizer.app.SuperizerApp
import cx.m42.superizer.app.localized
import cx.m42.superizer.runtime.InstanceRuntime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject

/**
 * Where the app opens. Empty: the project list. With a [projectId]: that project's tasks, standing
 * on the list, so back from them is the list — what Home's project rows and the
 * `agentiz://app/projects/project?id=…&name=…` link ask for.
 */
@Serializable
data class ProjectsConfig(
    val projectId: String? = null,
    val projectName: String? = null,
)

/**
 * «Проекты» — the projects of the signed-in person, a project's tasks, and creating a task.
 *
 * The list of a project's tasks is this app's own frame kind ([ProjectsApp.PROJECT]); a task's page
 * is not this module's — a row pushes [Frames.task] and the stack finds the screen in the registry.
 */
class ProjectsApp : SuperizerApp<ProjectsConfig>() {

    override val manifest: AppManifest = AppManifest(
        id = AppId("projects"),
        version = "1.0.0",
        metadata = AppMetadata(
            // The same words as `strings.menuProjects` in each table.
            title = localized("ru" to "Задачи", "en" to "Tasks", "es" to "Tareas"),
            description = localized(
                "ru" to "Задачи выбранного проекта и новая задача с файлами",
                "en" to "The selected project's tasks, and a new task with files",
                "es" to "Las tareas del proyecto elegido y una tarea nueva con archivos",
            ),
            // Material Symbols "folder", filled.
            icon = AppIcon.Path("M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z"),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
        deepLinks = setOf(DEEP_LINK_PROJECT),
    )

    override val configSpec: AppConfigSpec<ProjectsConfig> = AppConfigSpec(ProjectsConfig.serializer(), ProjectsConfig())

    override fun setup(ctx: AppSetupContext) {
        // `agentiz://app/projects/project?id=<projectId>&name=<projectName>`. A link without an id
        // opens the list rather than a task list of nothing.
        ctx.deepLink(DEEP_LINK_PROJECT) { params ->
            configSpec.encode(
                ProjectsConfig(
                    projectId = params["id"]?.takeIf { it.isNotBlank() },
                    projectName = params["name"]?.takeIf { it.isNotBlank() },
                ),
            )
        }
    }

    override fun launch(runtime: InstanceRuntime, config: ProjectsConfig): AppInstance =
        ProjectsInstance(runtime, initialStack(config))

    companion object {
        /** The frame kind of one project's task list — this app's own, drawn by [ProjectsInstance]. */
        const val PROJECT: String = "project"

        const val DEEP_LINK_PROJECT: String = "project"

        /** A project's task list, as a frame. The name is only along for the title and may be unknown. */
        fun projectFrame(projectId: String, projectName: String?): Frame =
            Frame(PROJECT, Frames.args(Frames.PROJECT_ID to projectId, Frames.PROJECT_NAME to projectName), projectName)

        internal fun initialStack(config: ProjectsConfig): List<Frame> =
            config.projectId?.takeIf { it.isNotBlank() }
                ?.let { listOf(projectFrame(it, config.projectName)) }
                .orEmpty()
    }
}

/**
 * The filter a task list was left with, per project: saved state (guidelines §2.2), so going to a
 * task and back — or a process death — returns to the same narrowed list.
 */
@Serializable
internal data class TaskFilter(val status: String? = null, val tag: String? = null) {
    val isEmpty: Boolean get() = status == null && tag == null
}

internal class ProjectsInstance(
    runtime: InstanceRuntime,
    initial: List<Frame> = emptyList(),
) : StackInstance(runtime, initial) {

    private val _filters = MutableStateFlow<Map<String, TaskFilter>>(emptyMap())
    val filters: StateFlow<Map<String, TaskFilter>> get() = _filters.asStateFlow()

    fun setFilter(projectId: String, filter: TaskFilter) {
        _filters.value = if (filter.isEmpty) _filters.value - projectId else _filters.value + (projectId to filter)
    }

    override fun rootTitle(): String = when (AppLocale.lang) {
        Lang.Ru -> "Задачи"
        Lang.En -> "Tasks"
        else -> "Tareas"
    }

    override fun defaultTitle(frame: Frame): String? = when (frame.kind) {
        ProjectsApp.PROJECT -> strings.projectFallbackName
        Frames.TASK -> strings.taskFallbackTitle
        else -> null
    }

    override fun saveExtra(): JsonObject? = _filters.value.takeIf { it.isNotEmpty() }?.let { filters ->
        buildJsonObject { put(KEY_FILTERS, ExtraJson.encodeToJsonElement(FiltersSerializer, filters)) }
    }

    override fun restoreExtra(state: JsonObject) {
        state[KEY_FILTERS]?.let { raw ->
            runCatching { ExtraJson.decodeFromJsonElement(FiltersSerializer, raw) }.getOrNull()
                ?.let { _filters.value = it.filterValues { f -> !f.isEmpty } }
        }
    }

    @Composable
    override fun Root() {
        val session by host.session.collectAsState()
        val chosen by host.projectScope.collectAsState()
        val projects by host.projects.collectAsState()
        val id = chosen
        if (id == null) {
            // «Все проекты»: tasks are a project's, so the way in is to pick the project — in the
            // switcher, or here — and the app is then that project's task list.
            ProjectsScreen(
                session = session,
                userLabel = session.user.fullName?.takeIf { it.isNotBlank() } ?: session.user.login,
                onOpenProject = { project -> host.selectProject(project.id) },
            )
        } else {
            val project = projects.firstOrNull { it.id == id }
                ?: LocalStore.loadProjects()?.firstOrNull { it.id == id }
                ?: ProjectDto(id = id, name = strings.projectFallbackName)
            val filters by filters.collectAsState()
            TasksScreen(
                session = session,
                project = project,
                onOpenTask = { task -> open(Frames.task(project.id, project.name, task.id, task.title)) },
                filter = filters[id] ?: TaskFilter(),
                onFilter = { setFilter(id, it) },
            )
        }
    }

    @Composable
    override fun FrameContent(scope: FrameScope): Boolean {
        if (scope.frame.kind != ProjectsApp.PROJECT) return false
        val projectId = scope.frame.arg(Frames.PROJECT_ID) ?: return false
        // A frame knows its project by id and name only (a deep link, Home); the rest of the row —
        // the slug under the title — comes from the cached list when the person has seen it.
        val cached = LocalStore.loadProjects()?.firstOrNull { it.id == projectId }
        val project = cached
            ?: ProjectDto(id = projectId, name = scope.frame.arg(Frames.PROJECT_NAME) ?: strings.projectFallbackName)
        val filters by filters.collectAsState()
        TasksScreen(
            session = scope.session,
            project = project,
            onOpenTask = { task -> open(Frames.task(project.id, project.name, task.id, task.title)) },
            filter = filters[projectId] ?: TaskFilter(),
            onFilter = { setFilter(projectId, it) },
        )
        return true
    }

    private companion object {
        const val KEY_FILTERS = "taskFilters"
        val ExtraJson = Json { ignoreUnknownKeys = true }
        val FiltersSerializer = MapSerializer(String.serializer(), TaskFilter.serializer())
    }
}
