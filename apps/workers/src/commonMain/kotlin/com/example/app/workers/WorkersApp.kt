package com.example.app.workers

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.host.AgentizHost
import com.example.app.i18n.strings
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
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Nothing to configure: the fleet is the deployment's, the same for everybody who may see it. */
@Serializable
data class WorkersConfig(val unused: Boolean = false)

/**
 * «Воркеры» — the machines the work runs on and the harness subscription limits they run under.
 * Read-only: clearing a limit by hand is an operator action that lives in the admin panel and in
 * MCP (`agentiz.manageWorker`), not here.
 */
class WorkersApp : SuperizerApp<WorkersConfig>() {

    override val manifest: AppManifest = AppManifest(
        id = AppId("workers"),
        version = "1.0.0",
        metadata = AppMetadata(
            title = localized("ru" to "Воркеры", "en" to "Workers", "es" to "Workers"),
            description = localized(
                "ru" to "Машины, на которых идёт работа, и лимиты подписок, под которыми они работают",
                "en" to "The machines the work runs on and the subscription limits they run under",
                "es" to "Las máquinas donde corre el trabajo y los límites de suscripción con los que trabajan",
            ),
            // Material Symbols "dns", filled.
            icon = AppIcon.Path(
                "M20 13H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1v-6c0-.55-.45-1-1-1zM7 19c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z" +
                    "M20 3H4c-.55 0-1 .45-1 1v6c0 .55.45 1 1 1h16c.55 0 1-.45 1-1V4c0-.55-.45-1-1-1zM7 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2z",
            ),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
    )

    override val configSpec: AppConfigSpec<WorkersConfig> = AppConfigSpec(WorkersConfig.serializer(), WorkersConfig())

    /**
     * The mark beside the app in the menu: machines that need a person — logged out, or switched on
     * and silent. It rides the summary the host already polls, so a stopped queue is noticed
     * without anybody opening this screen. `service`, not `require`: setup must not throw.
     */
    override fun setup(ctx: AppSetupContext) {
        val host = ctx.runtime.service(AgentizHost.Key) ?: return
        ctx.badge(
            host.summary
                .map { summary -> summary.workerAlerts.total.takeIf { it > 0 }?.toString() }
                .stateIn(ctx.runtime.scope, SharingStarted.Eagerly, null),
        )
    }

    override fun launch(runtime: InstanceRuntime, config: WorkersConfig): AppInstance = WorkersInstance(runtime)
}

internal class WorkersInstance(runtime: InstanceRuntime) : StackInstance(runtime) {

    /** The open tab is saved state: it survives a switch to another app and a process death. */
    val view = WorkersViewState()

    override fun rootTitle(): String = strings.menuWorkers

    override fun saveExtra(): JsonObject = buildJsonObject { put(KEY_TAB, JsonPrimitive(view.tab.name)) }

    override fun restoreExtra(state: JsonObject) {
        val name = state[KEY_TAB]?.jsonPrimitive?.content
        CapacityTab.entries.firstOrNull { it.name == name }?.let { view.tab = it }
    }

    @Composable
    override fun Root() {
        val session by host.session.collectAsState()
        WorkersScreen(session = session, view = view)
    }

    private companion object {
        const val KEY_TAB = "tab"
    }
}
