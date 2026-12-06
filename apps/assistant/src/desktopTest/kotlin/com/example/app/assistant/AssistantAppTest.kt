@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.example.app.assistant

import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import com.example.app.host.AgentizHost
import cx.m42.superizer.app.AppId
import cx.m42.superizer.testing.FakeAppRuntime
import cx.m42.superizer.testing.runAppTest
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The chat on a canned transport that streams the events a panel streams: suggestions, a tool call folded under
 * its name, the reply in Markdown, the conversations — and what the app says when the server will not open a
 * session of the panel at all.
 */
class AssistantAppTest {

    @Test
    fun `the manifest names the host service and speaks three languages`() {
        val manifest = AssistantApp().manifest
        assertEquals("assistant", manifest.id.value)
        assertEquals(setOf<Any>(AgentizHost.Key), manifest.requires.toSet<Any>())
        assertEquals("Agentiz", manifest.metadata.category)
    }

    @Test
    fun `a message streams a reply with a tool call, and the conversation shows in the list`() {
        val transports = CannedTransports()
        runAppTest(app = AssistantApp(transports), prepare = { it.provide(AgentizHost.Key, FakeHost()) }) {
            ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodesWithTag("assistant:welcome").fetchSemanticsNodes().isNotEmpty() }
            assertShown("assistant:suggestion-0")

            type("assistant:input", "Какие у тебя инструменты?")
            click("assistant:send")
            ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodesWithTag("assistant:tool-list_tools").fetchSemanticsNodes().isNotEmpty() }
            ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodes(hasText("Демо:", substring = true)).fetchSemanticsNodes().isNotEmpty() }
            assertShown("assistant:user")
            assertShown("assistant:send")

            click("assistant:tool-list_tools")
            ui.waitUntil(timeoutMillis = 2_000) { ui.onAllNodes(hasText(AssistantWords("ru").input)).fetchSemanticsNodes().isNotEmpty() }

            click("assistant:conversations")
            ui.waitUntil(timeoutMillis = 2_000) { ui.onAllNodesWithTag("assistant:conversation-demo-1").fetchSemanticsNodes().isNotEmpty() }
            click("assistant:new")
            ui.waitUntil(timeoutMillis = 2_000) { ui.onAllNodesWithTag("assistant:welcome").fetchSemanticsNodes().isNotEmpty() }
            click("assistant:conversations")
            ui.waitUntil(timeoutMillis = 2_000) { ui.onAllNodesWithTag("assistant:delete-demo-1").fetchSemanticsNodes().isNotEmpty() }
            click("assistant:conversation-demo-1")
            ui.waitUntil(timeoutMillis = 2_000) { ui.onAllNodesWithTag("assistant:reply").fetchSemanticsNodes().isNotEmpty() }
            // One transport — one session of the panel — for the whole chat.
            assertEquals(1, transports.opened)
        }
    }

    @Test
    fun `a link of the assistant opens in the browser on the signed-in server`() {
        runAppTest(app = AssistantApp(CannedTransports()), prepare = { it.provide(AgentizHost.Key, FakeHost("https://agentiz.example/")) }) {
            ui.waitUntil(timeoutMillis = 5_000) { ui.onAllNodesWithTag("assistant:welcome").fetchSemanticsNodes().isNotEmpty() }
            val chat = instance as AssistantInstance
            chat.open("/dashboard/agentiz/tasks")
            chat.open("https://github.com/acme/repo/pull/7")
            chat.open("javascript:alert(1)")
            // Protocol-relative: would leave the server while looking like a path of it.
            chat.open("//evil.example/dashboard")
            chat.open("tasks")
            assertEquals(
                listOf("https://agentiz.example/dashboard/agentiz/tasks", "https://github.com/acme/repo/pull/7"),
                runtime.navigation.urls,
            )
        }
    }

    private fun refused(status: Int, lang: String, check: (AssistantState, FakeHost) -> Unit) = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val runtime = FakeAppRuntime(AppId("assistant"), scope).also { it.locale.langTag.value = lang }
        val host = FakeHost()
        val instance = AssistantInstance(runtime, host, { throw AssistantSessionException(status, "HTTP $status") }, "Assistant")
        instance.onLaunch()
        instance.start()
        testScheduler.advanceUntilIdle()
        check(instance.state.value, host)
        instance.dispose()
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `a refused mobile token signs the person out`() = refused(401, "en") { state, host ->
        assertEquals(1, host.unauthorizedCalls)
        assertEquals(AssistantWords("en").signedOut, state.error)
    }

    @Test
    fun `an account without the right is told so and stays signed in`() = refused(403, "es") { state, host ->
        assertEquals(0, host.unauthorizedCalls)
        assertEquals(AssistantWords("es").notAvailable, state.error)
        assertEquals(false, state.loading)
    }

    @Test
    fun `a server without the endpoint asks for an update`() = refused(404, "ru") { state, host ->
        assertEquals(0, host.unauthorizedCalls)
        assertEquals(AssistantWords("ru").serverTooOld, state.error)
    }

    @Test
    fun `a refusal of the panel's own routes is not a sign-out`() = runTest(UnconfinedTestDispatcher()) {
        val scope = TestScope(UnconfinedTestDispatcher(testScheduler))
        val host = FakeHost()
        val instance = AssistantInstance(FakeAppRuntime(AppId("assistant"), scope), host, { throw AssistantException(401, "Unauthorized") }, "Assistant")
        instance.onLaunch()
        instance.start()
        testScheduler.advanceUntilIdle()
        assertEquals(0, host.unauthorizedCalls)
        assertEquals("Unauthorized", instance.state.value.error)
        scope.coroutineContext[kotlinx.coroutines.Job]?.cancel()
    }

    @Test
    fun `the words exist in the three languages`() {
        val tables = listOf("ru", "en", "es").map { AssistantWords(it) }
        assertEquals(3, tables.map { it.notAvailable }.toSet().size)
        assertEquals(3, tables.map { it.serverTooOld }.toSet().size)
        assertEquals(3, tables.map { it.newConversation }.toSet().size)
        assertEquals(AssistantWords("en").send, AssistantWords("de-DE").send)
        assertEquals(AssistantWords("es").send, AssistantWords("es-MX").send)
    }
}
