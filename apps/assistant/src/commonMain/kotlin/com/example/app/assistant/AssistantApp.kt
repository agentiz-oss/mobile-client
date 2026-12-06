package com.example.app.assistant

import com.example.app.data.AgentizApi
import com.example.app.host.AgentizHost
import cx.m42.superizer.app.AppConfigSpec
import cx.m42.superizer.app.AppIcon
import cx.m42.superizer.app.AppId
import cx.m42.superizer.app.AppInstance
import cx.m42.superizer.app.AppManifest
import cx.m42.superizer.app.AppMetadata
import cx.m42.superizer.app.SuperizerApp
import cx.m42.superizer.app.localized
import cx.m42.superizer.runtime.InstanceRuntime
import cx.m42.superizer.runtime.require
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable

/** Nothing to configure: the assistant, its model and its conversations are the panel's. */
@Serializable
public data class AssistantConfig(val schemaVersion: Int = 1)

/**
 * The assistant of the Agentiz admin panel (adminizer's AI panel, model `agentiz-assistant`), in a chat drawn here.
 *
 * It replaces the WebView that showed the panel's own page: the app speaks the very routes that page speaks
 * (`<routePrefix>/api/ai-assistant/agent/<model>` — status, conversations, history, runs and their SSE stream), so
 * the model, the tools, the rights and the conversations are the panel's, shared with the browser. The one thing
 * the mobile API adds is `POST …/assistant/session`: the device's token turned into a short session of the same
 * account, because adminizer knows a user only by its cookie.
 */
public class AssistantApp(
    /** How a launched chat reaches its panel; tests pass their own. */
    private val transports: AssistantTransports = AssistantTransports.Default,
) : SuperizerApp<AssistantConfig>() {

    public companion object {
        public const val ID: String = "assistant"

        /** Material Symbols "smart_toy" — the icon the assistant has in the other clients of this panel. */
        private const val ICON: String =
            "M20 9V7c0-1.1-.9-2-2-2h-3c0-1.66-1.34-3-3-3S9 3.34 9 5H6c-1.1 0-2 .9-2 2v2c-1.66 0-3 1.34-3 3s1.34 3 3 3v4c0 1.1.9 2 2 2h12" +
                "c1.1 0 2-.9 2-2v-4c1.66 0 3-1.34 3-3s-1.34-3-3-3zM7.5 11.5c0-.83.67-1.5 1.5-1.5s1.5.67 1.5 1.5S9.83 13 9 13s-1.5-.67-1.5-1.5z" +
                "M16 17H8v-2h8v2zm-1-4c-.83 0-1.5-.67-1.5-1.5S14.17 10 15 10s1.5.67 1.5 1.5S15.83 13 15 13z"
    }

    override val manifest: AppManifest = AppManifest(
        id = AppId(ID),
        version = "1.0.0",
        metadata = AppMetadata(
            title = localized("ru" to "Ассистент", "en" to "Assistant", "es" to "Asistente"),
            icon = AppIcon.Path(ICON),
            category = "Agentiz",
        ),
        requires = setOf(AgentizHost.Key),
    )

    override val configSpec: AppConfigSpec<AssistantConfig> = AppConfigSpec(AssistantConfig.serializer(), AssistantConfig())

    override fun launch(runtime: InstanceRuntime, config: AssistantConfig): AppInstance {
        val host = runtime.require(AgentizHost.Key)
        val lang = runtime.locale.langTag.value
        val opened = transports.open(lang)
        return AssistantInstance(
            runtime = runtime,
            host = host,
            transportOf = opened.factory,
            fallbackTitle = AssistantWords(lang).title,
            onDispose = opened.close,
        )
    }
}

/** How a launched assistant reaches its panel: a factory of the transport and what to release after. */
public fun interface AssistantTransports {
    public class Opened(public val factory: suspend (AgentizHost) -> AssistantTransport, public val close: () -> Unit)

    public fun open(lang: String): Opened

    public companion object {
        /** Under the mobile API's base, next to the `/webview-session` older builds call. */
        public const val SESSION_PATH: String = "/assistant/session"

        /**
         * The panel's routes on the signed-in server, over an HTTP client of this app's own (one per open app,
         * closed with it): a run's stream outlives the fifteen seconds of the runtime's NetworkService, which also
         * cannot read a body as it comes. The engine is whichever `:shared` puts on the classpath.
         */
        public val Default: AssistantTransports = AssistantTransports { lang ->
            var client: HttpClient? = null
            Opened(
                factory = { host ->
                    val http = client ?: HttpClient {
                        expectSuccess = false
                        install(HttpTimeout) { connectTimeoutMillis = 15_000 }
                    }.also { client = it }
                    AdminizerAgentTransport(
                        // Read at every request: the host renews the session in place, and a person can only be
                        // signed in to one server at a time.
                        address = { host.session.value.serverUrl },
                        client = http,
                        session = { fetchSession(http, host) },
                        lang = lang,
                    )
                },
                close = { client?.close() },
            )
        }

        /**
         * `POST <server>/api/agentiz/mobile/v1/assistant/session` as the signed-in person. The three refusals a
         * person can do something about are told apart by [AssistantSessionException.status]: 401 — the mobile
         * token is gone, 403 — the account may not use the assistant, 404 — the server predates this endpoint.
         */
        internal suspend fun fetchSession(http: HttpClient, host: AgentizHost): AgentSession {
            val session = host.session.value
            val response = try {
                http.post(session.serverUrl.trimEnd('/') + AgentizApi.BASE_PATH + SESSION_PATH) {
                    header("Authorization", "Bearer ${session.token}")
                    header("Accept", "application/json")
                    timeout { requestTimeoutMillis = 30_000 }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                throw AssistantException(0, t.message ?: "no answer", t)
            }
            val text = response.bodyAsText()
            val status = response.status.value
            val parsed = runCatching { AgentJson.parseToJsonElement(text) }.getOrNull()
            if (status !in 200..299) {
                throw AssistantSessionException(status, parsed?.obj?.str("message") ?: "HTTP $status")
            }
            return AgentSession.of(parsed ?: throw AssistantException(status, "not JSON: ${text.take(80)}"))
        }
    }
}
