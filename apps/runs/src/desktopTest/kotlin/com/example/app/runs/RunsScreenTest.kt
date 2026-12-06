@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.example.app.runs

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.example.app.data.RunBoardDto
import com.example.app.data.RunDto
import com.example.app.host.AgentizHost
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import cx.m42.superizer.app.AppSetupContext
import cx.m42.superizer.app.AppConfig
import cx.m42.superizer.event.SuperizerEvent
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.runtime.AppRuntime
import cx.m42.superizer.testing.FakeAppRuntime
import cx.m42.superizer.testing.runAppTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher

class RunsScreenTest {

    // Pinned: without it the language is the machine's, and a suite must not depend on that.
    @BeforeTest
    fun pinLanguage() = AppLocale.useForTesting(Lang.Ru)

    private val board = RunBoardDto(
        active = listOf(
            RunDto(id = "live", status = "running", taskId = "t1", taskTitle = "Fix login", projectId = "p1", projectName = "Shop", pendingInteractions = 1),
        ),
        recent = listOf(
            RunDto(id = "done", status = "succeeded", taskId = "t2", taskTitle = "Add tests", projectId = "p1", projectName = "Shop"),
            // No task behind it: readable, and it goes nowhere.
            RunDto(id = "orphan", status = "failed", errorMessage = "worker died"),
        ),
    )

    @Test
    fun theRootScreenComposesWithItsHeader() = runAppTest(
        RunsApp(),
        prepare = { it.provide(AgentizHost.Key, FakeAgentizHost()) },
    ) {
        assertShown("runs:header")
        assertEquals(emptyList(), (instance as RunsInstance).frames.value)
    }

    @Test
    fun aPhoneRowOpensItsRunAndARowWithoutATaskDoesNot() = runComposeUiTest {
        val opened = mutableListOf<String>()
        setContent {
            // Said, not assumed: the kit's default window class is not a phone's, and this is the phone's layout.
            CompositionLocalProvider(LocalWindowClass provides WindowClass.Compact) {
                RunBoard(board, error = null, refreshing = false, onRefresh = {}, onRetry = {}, onOpenRun = { _, _, taskId, runId -> opened += "$taskId/$runId" })
            }
        }
        onNodeWithTag("runs:header").assertIsDisplayed()
        onNodeWithTag("runs:pending-live", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithTag("runs:row-live").performClick()
        onNodeWithTag("runs:row-orphan").performClick()
        assertEquals(listOf("t1/live"), opened)
    }

    @Test
    fun aWideWindowDrawsTheSameRunsAsATable() = runComposeUiTest {
        val opened = mutableListOf<String>()
        setContent {
            CompositionLocalProvider(LocalWindowClass provides WindowClass.Expanded) {
                RunBoard(board, error = null, refreshing = false, onRefresh = {}, onRetry = {}, onOpenRun = { _, _, taskId, runId -> opened += "$taskId/$runId" })
            }
        }
        onNodeWithTag("runs:table-active").assertIsDisplayed()
        onNodeWithTag("runs:table-recent").assertIsDisplayed()
        onNodeWithTag("runs:row-done", useUnmergedTree = true).performClick()
        assertEquals(listOf("t2/done"), opened)
    }

    @Test
    fun anEmptyBoardSaysNothingIsRunning() = runComposeUiTest {
        setContent {
            RunBoard(RunBoardDto(), error = null, refreshing = false, onRefresh = {}, onRetry = {}, onOpenRun = { _, _, _, _ -> })
        }
        onNodeWithTag("runs:idle").assertIsDisplayed()
        onNodeWithTag("runs:recent").assertDoesNotExist()
    }

    @Test
    fun aFailedFirstLoadOffersARetry() = runComposeUiTest {
        var retried = 0
        setContent {
            RunBoard(null, error = "boom", refreshing = false, onRefresh = {}, onRetry = { retried++ }, onOpenRun = { _, _, _, _ -> })
        }
        onNodeWithTag("runs:header").assertIsDisplayed()
        onNodeWithTag("state:retry").performClick()
        assertEquals(1, retried)
    }

    @Test
    fun theMenuMarkIsTheNumberOfRunsInFlightAndNothingAtZero() {
        val host = FakeAgentizHost()
        val runtime = FakeAppRuntime(RunsApp().id, TestScope(UnconfinedTestDispatcher()), declaredServices = setOf(AgentizHost.Key))
        runtime.provide(AgentizHost.Key, host)
        val ctx = BadgeRecorder(runtime)
        RunsApp().setup(ctx)
        assertNull(ctx.badge!!.value)
        host.activeRuns.value = 3
        assertEquals("3", ctx.badge!!.value)
        host.activeRuns.value = 0
        assertNull(ctx.badge!!.value)
    }

    @Test
    fun setupWithoutTheHostRegistersNothingAndDoesNotThrow() {
        val ctx = BadgeRecorder(FakeAppRuntime(RunsApp().id, TestScope()))
        RunsApp().setup(ctx)
        assertNull(ctx.badge)
    }
}

private class BadgeRecorder(override val runtime: AppRuntime) : AppSetupContext {
    var badge: StateFlow<String?>? = null
    override fun settingsSection(section: @androidx.compose.runtime.Composable (runtime: AppRuntime) -> Unit) {}
    override fun deepLink(path: String, toConfig: (params: Map<String, String>) -> AppConfig) {}
    override fun listener(handler: suspend (event: SuperizerEvent) -> Unit) {}
    override fun badge(value: StateFlow<String?>) { badge = value }
}
