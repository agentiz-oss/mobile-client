package com.example.app.uploads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.example.app.data.UploadCenter
import com.example.app.data.UploadState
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

@Serializable
data class UploadsConfig(val unused: Boolean = false)

/**
 * «Загрузки» — the queue of files going to tasks. The queue itself is [UploadCenter]'s and runs
 * from the host for as long as the app does; this app only shows it and puts files into it.
 */
class UploadsApp : SuperizerApp<UploadsConfig>() {

    override val manifest: AppManifest = AppManifest(
        id = AppId("uploads"),
        version = "1.0.0",
        metadata = AppMetadata(
            title = localized("ru" to "Загрузки", "en" to "Uploads", "es" to "Cargas"),
            description = localized(
                "ru" to "Файлы к задачам: грузятся в фоне и докачиваются после обрыва",
                "en" to "Files for tasks: uploaded in the background and resumed after an interruption",
                "es" to "Archivos para tareas: se suben en segundo plano y se reanudan tras un corte",
            ),
            // Material Symbols "upload", filled.
            icon = AppIcon.Path("M5 20h14v-2H5v2zm0-10h4v6h6v-6h4l-7-7-7 7z"),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
    )

    override val configSpec: AppConfigSpec<UploadsConfig> = AppConfigSpec(UploadsConfig.serializer(), UploadsConfig())

    /** The mark beside the entry: files not yet delivered. */
    override fun setup(ctx: AppSetupContext) {
        ctx.badge(
            UploadCenter.jobs
                .map { jobs -> jobs.count { it.state != UploadState.DONE && it.state != UploadState.FAILED }.takeIf { it > 0 }?.toString() }
                .stateIn(ctx.runtime.scope, SharingStarted.Eagerly, null),
        )
    }

    override fun launch(runtime: InstanceRuntime, config: UploadsConfig): AppInstance = UploadsInstance(runtime)
}

internal class UploadsInstance(runtime: InstanceRuntime) : StackInstance(runtime) {
    override fun rootTitle(): String = strings.menuUploads

    @Composable
    override fun Root() {
        val session by host.session.collectAsState()
        UploadsScreen(session = session)
    }
}
