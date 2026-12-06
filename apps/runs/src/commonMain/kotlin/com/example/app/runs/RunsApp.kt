package com.example.app.runs

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.host.AgentizHost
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.serialization.Serializable

/** Nothing to configure: the board is the same for everybody who is signed in. */
@Serializable
data class RunsConfig(val unused: Boolean = false)

/**
 * «Запуски» — every run in flight and the ones that finished most recently, across all projects.
 *
 * The run's own page is not this module's: a row pushes a [Frames.run] frame and the stack finds
 * the screen in the frame registry, so the board and the run page can change apart.
 */
class RunsApp : SuperizerApp<RunsConfig>() {

    override val manifest: AppManifest = AppManifest(
        id = AppId("runs"),
        version = "1.0.0",
        metadata = AppMetadata(
            title = localized("ru" to "Запуски", "en" to "Runs", "es" to "Ejecuciones"),
            description = localized(
                "ru" to "Что агенты делают прямо сейчас и что завершилось недавно, по всем проектам",
                "en" to "What the agents are doing right now and what finished recently, across all projects",
                "es" to "Lo que hacen los agentes ahora mismo y lo que terminó hace poco, en todos los proyectos",
            ),
            // Material Symbols "play_circle", filled.
            icon = AppIcon.Path("M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm-2 14.5v-9l6 4.5-6 4.5z"),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
    )

    override val configSpec: AppConfigSpec<RunsConfig> = AppConfigSpec(RunsConfig.serializer(), RunsConfig())

    /**
     * The mark beside the app in the menu: how many runs are in flight. The number is the host's —
     * it polls the board once for the menu, Home and this mark — so the mark and the menu cannot
     * disagree. Read with `service`, not `require`: setup must not throw where the host is absent.
     */
    override fun setup(ctx: AppSetupContext) {
        val host = ctx.runtime.service(AgentizHost.Key) ?: return
        ctx.badge(
            host.activeRuns
                .map { count -> count.takeIf { it > 0 }?.toString() }
                .stateIn(ctx.runtime.scope, SharingStarted.Eagerly, null),
        )
    }

    override fun launch(runtime: InstanceRuntime, config: RunsConfig): AppInstance = RunsInstance(runtime)
}

internal class RunsInstance(runtime: InstanceRuntime) : StackInstance(runtime) {

    override fun rootTitle(): String = strings.menuRuns

    /** A run frame is opened without a title; the run page names itself once its data arrives. */
    override fun defaultTitle(frame: Frame): String? =
        if (frame.kind == Frames.RUN) strings.runFallbackTitle else null

    @Composable
    override fun Root() {
        val session by host.session.collectAsState()
        RunsScreen(
            session = session,
            onOpenRun = { projectId, projectName, taskId, runId ->
                open(Frames.run(projectId, projectName, taskId, runId))
            },
        )
    }
}
