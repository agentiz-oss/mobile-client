package com.example.app.inbox

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.host.AgentizHost
import com.example.app.host.scoped
import com.example.app.i18n.strings
import com.example.app.ui.Frame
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Where the inbox opens. Empty for an ordinary open; a tapped notification fills it through one of
 * the deep links ([InboxApp.DEEP_LINKS]) — the app never learns which door it came through.
 *
 * - [section]: `actionable` or `feed`; null keeps the default (the actionable list).
 * - [focusInteractionId]: the question a push asked about — its card opens, and if it is no longer
 *   waiting it is fetched by id and shown as closed.
 * - [taskId] + [runId]: a run's page is put on the stack over the inbox, so back from it lands on
 *   the list rather than outside the app. [projectId]/[projectName] are along for the crumbs only.
 */
@Serializable
data class InboxConfig(
    val section: String? = null,
    val focusInteractionId: String? = null,
    val projectId: String? = null,
    val projectName: String? = null,
    val taskId: String? = null,
    val runId: String? = null,
)

/**
 * «Входящие» — everything waiting on the person across every project, with the activity journal as
 * its second section.
 *
 * The task and run pages are not this module's: a row pushes a [Frames.task] / [Frames.run] frame
 * and the stack finds the screen in the frame registry. The decision blocks a row expands into
 * (the answer form, the review, the human gate, the notification panel) come from `:screens`, the
 * same ones the run page uses, so a decision looks the same wherever it is made.
 */
class InboxApp : SuperizerApp<InboxConfig>() {

    override val manifest: AppManifest = AppManifest(
        id = AppId("inbox"),
        version = "1.0.0",
        metadata = AppMetadata(
            title = localized("ru" to "Входящие", "en" to "Inbox", "es" to "Bandeja"),
            description = localized(
                "ru" to "Всё, что ждёт вашего решения, по всем проектам, и лента событий",
                "en" to "Everything waiting on you across all projects, and the activity feed",
                "es" to "Todo lo que espera tu decisión en todos los proyectos, y la actividad",
            ),
            // Material Icons "inbox", filled.
            icon = AppIcon.Path(
                "M19 3H4.99c-1.11 0-1.98.89-1.98 2L3 19c0 1.1.88 2 1.99 2H19c1.1 0 2-.9 2-2V5c0-1.11-.9-2-2-2zm0 12h-4c0 1.66-1.35 3-3 3s-3-1.34-3-3H4.99V5H19v10z",
            ),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
        deepLinks = DEEP_LINKS,
    )

    override val configSpec: AppConfigSpec<InboxConfig> = AppConfigSpec(InboxConfig.serializer(), InboxConfig())

    override fun setup(ctx: AppSetupContext) {
        // Registered before anything that needs the host: a notification tap must open the inbox
        // even in a runtime that offers no AgentizHost (the TCK's), and a missing registration
        // would be a link the manifest promises and the app does not serve.
        DEEP_LINKS.forEach { path ->
            ctx.deepLink(path) { params -> configSpec.encode(inboxConfigFor(path, params)) }
        }

        // The mark beside the app in the menu: how many things wait on the person. The number is
        // the host's — it polls the summary once for the menu, Home and the icon badge — so the
        // mark and the list cannot disagree. `service`, not `require`: setup must not throw.
        val host = ctx.runtime.service(AgentizHost.Key) ?: return
        ctx.badge(
            // Narrowed by the project in force, like the list it points at.
            kotlinx.coroutines.flow.combine(host.summary, host.projectScope) { summary, scope -> summary.scoped(scope) }
                .map { summary -> summary.actionableCount.takeIf { it > 0 }?.toString() }
                .stateIn(ctx.runtime.scope, SharingStarted.Eagerly, null),
        )
    }

    override fun launch(runtime: InstanceRuntime, config: InboxConfig): AppInstance = InboxInstance(runtime, config)

    companion object {
        /** A question a push asked: `id`, `projectId`, `projectName`, `taskId`. */
        const val LINK_QUESTION: String = "question"

        /** An event that lives on a run's page: `taskId`, `runId`, `projectId`, `projectName`. */
        const val LINK_RUN: String = "run"

        /** An event with no run behind it: the journal. */
        const val LINK_FEED: String = "feed"

        val DEEP_LINKS: Set<String> = setOf(LINK_QUESTION, LINK_RUN, LINK_FEED)
    }
}

/**
 * What each deep link opens. Pure, so the mapping is tested without a host.
 *
 * A `run` link missing either id cannot name a run page (the app loads a run through its task),
 * so it opens the feed instead — the same fallback the old client's push router had for an
 * activity with no run behind it.
 */
internal fun inboxConfigFor(path: String, params: Map<String, String>): InboxConfig {
    fun param(name: String): String? = params[name]?.takeIf { it.isNotBlank() }
    return when (path) {
        InboxApp.LINK_QUESTION -> InboxConfig(
            section = InboxTab.Actionable.id,
            focusInteractionId = param("id"),
            projectId = param("projectId"),
            projectName = param("projectName"),
            taskId = param("taskId"),
        )
        InboxApp.LINK_RUN -> {
            val taskId = param("taskId")
            val runId = param("runId")
            if (taskId != null && runId != null) {
                InboxConfig(
                    section = InboxTab.Actionable.id,
                    projectId = param("projectId"),
                    projectName = param("projectName"),
                    taskId = taskId,
                    runId = runId,
                )
            } else {
                InboxConfig(section = InboxTab.Feed.id)
            }
        }
        InboxApp.LINK_FEED -> InboxConfig(section = InboxTab.Feed.id)
        else -> InboxConfig()
    }
}

/** The stack a config opens on: the run's page over the list when it names one, the list otherwise. */
internal fun initialStack(config: InboxConfig): List<Frame> {
    val taskId = config.taskId ?: return emptyList()
    val runId = config.runId ?: return emptyList()
    return listOf(Frames.run(config.projectId, config.projectName, taskId, runId))
}

internal class InboxInstance(
    runtime: InstanceRuntime,
    private val config: InboxConfig,
) : StackInstance(runtime, initialStack(config)) {

    /** The selected section — saved state, so coming back to the app keeps the reader where they were. */
    private val section = MutableStateFlow(InboxTab.of(config.section) ?: InboxTab.Actionable)

    override fun rootTitle(): String = strings.menuInbox

    /** Frames are opened without titles from a row; their pages name themselves once loaded. */
    override fun defaultTitle(frame: Frame): String? = when (frame.kind) {
        Frames.RUN -> strings.runFallbackTitle
        Frames.TASK -> strings.taskFallbackTitle
        else -> null
    }

    override fun saveExtra(): JsonObject = buildJsonObject { put(KEY_SECTION, JsonPrimitive(section.value.id)) }

    override fun restoreExtra(state: JsonObject) {
        InboxTab.of(state[KEY_SECTION]?.jsonPrimitive?.contentOrNull)?.let { section.value = it }
    }

    @Composable
    override fun Root() {
        val session by host.session.collectAsState()
        val tab by section.collectAsState()
        InboxScreen(
            session = session,
            onOpenTask = { projectId, projectName, taskId -> open(Frames.task(projectId, projectName, taskId)) },
            onOpenRun = { projectId, projectName, taskId, runId ->
                open(Frames.run(projectId, projectName, taskId, runId))
            },
            focusInteractionId = config.focusInteractionId,
            tab = tab,
            onSelectTab = { section.value = it },
            // A row's own notification panel covers its type in its project; the full matrix is
            // the host's page, one link away rather than a screen the reader has to find.
            onOpenNotifications = host::openNotifications,
        )
    }

    private companion object {
        const val KEY_SECTION = "section"
    }
}
