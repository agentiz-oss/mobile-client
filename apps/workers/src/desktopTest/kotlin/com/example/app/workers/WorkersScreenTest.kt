@file:Suppress("DEPRECATION")
@file:OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)

package com.example.app.workers

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import com.example.app.data.ActivitySummaryDto
import com.example.app.data.HarnessSubscriptionDto
import com.example.app.data.HarnessWindowDto
import com.example.app.data.SubscriptionWorkerDto
import com.example.app.data.WorkerAlertsDto
import com.example.app.data.WorkerDto
import com.example.app.data.WorkerHarnessDto
import com.example.app.host.AgentizHost
import com.example.app.i18n.AppLocale
import com.example.app.i18n.Lang
import cx.m42.superizer.app.AppConfig
import cx.m42.superizer.app.AppSetupContext
import cx.m42.superizer.event.SuperizerEvent
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.runtime.AppRuntime
import cx.m42.superizer.testing.FakeAppRuntime
import cx.m42.superizer.testing.runAppTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

class WorkersScreenTest {

    // Pinned: without it the language is the machine's, and a suite must not depend on that.
    @BeforeTest
    fun pinLanguage() = AppLocale.useForTesting(Lang.Ru)

    private val online = WorkerDto(id = "online", name = "online", status = "active", contactState = "online")
    private val offline = WorkerDto(id = "offline", name = "offline", status = "active", contactState = "offline")
    private val paused = WorkerDto(id = "paused", name = "paused", status = "paused", contactState = "online")
    private val fresh = WorkerDto(id = "new", name = "new", status = "active", contactState = "never_contacted")
    private val loggedOut = WorkerDto(
        id = "logged-out",
        name = "logged-out",
        status = "active",
        contactState = "online",
        harnesses = listOf(
            WorkerHarnessDto(
                id = "h1",
                harnessKey = "claude",
                state = "unauthorized",
                authState = "expired",
                windows = listOf(
                    HarnessWindowDto(key = "five_hour", usedPercent = 95.0, resetsAt = "2999-01-01T00:00:00Z"),
                    HarnessWindowDto(key = "weekly", usedPercent = 20.0, meter = "remaining", sessionWindowMinutes = 300),
                    HarnessWindowDto(key = "opaque"),
                ),
            ),
        ),
    )
    private val subscription = HarnessSubscriptionDto(
        id = "s1",
        name = "Team Claude",
        exhausted = true,
        exhaustedUntil = "2999-01-01T00:00:00Z",
        windows = listOf(HarnessWindowDto(key = "five_hour", usedPercent = 100.0)),
        workers = listOf(SubscriptionWorkerDto(id = "logged-out", name = "logged-out", harnessKey = "claude", authState = "expired")),
    )

    @Test
    fun defaultFleetHidesPausedOfflineAndNeverConnectedWorkers() {
        assertFalse(isInactiveWorker(online))
        assertTrue(isInactiveWorker(offline))
        assertTrue(isInactiveWorker(paused))
        assertTrue(isInactiveWorker(fresh))
    }

    @Test
    fun aBrokenWorkerIsNeverFoldedAwayAndComesFirst() {
        assertTrue(isBrokenWorker(offline))
        assertTrue(isBrokenWorker(loggedOut))
        assertTrue(loggedOut.needsLogin)
        assertFalse(isBrokenWorker(paused))
        assertFalse(isBrokenWorker(fresh))

        val folded = fleetOf(listOf(online, paused, fresh, offline, loggedOut), showInactive = false)
        assertEquals(listOf("offline", "logged-out", "online"), folded.visible.map { it.id })
        assertEquals(listOf("paused", "new"), folded.hidden.map { it.id })

        val whole = fleetOf(listOf(online, paused, fresh, offline, loggedOut), showInactive = true)
        assertEquals(listOf("offline", "logged-out", "online", "paused", "new"), whole.visible.map { it.id })
    }

    @Test
    fun theRootScreenComposesWithItsHeader() = runAppTest(
        WorkersApp(),
        prepare = { it.provide(AgentizHost.Key, FakeAgentizHost()) },
    ) {
        assertShown("workers:header")
    }

    @Test
    fun theOpenTabComesBackFromASnapshot() = runAppTest(
        WorkersApp(),
        restore = buildJsonObject { put("extra", buildJsonObject { put("tab", JsonPrimitive("Subscriptions")) }) },
        prepare = { it.provide(AgentizHost.Key, FakeAgentizHost()) },
    ) {
        assertEquals(CapacityTab.Subscriptions, (instance as WorkersInstance).view.tab)
        assertEquals(JsonPrimitive("Subscriptions"), (instance.saveState()!!["extra"] as JsonObject)["tab"])
    }

    @Test
    fun inactiveWorkersAreFoldedBehindAToggleAndALoggedOutOneSaysSo() = runComposeUiTest {
        val view = WorkersViewState()
        setContent {
            WorkersBoard(listOf(online, paused, loggedOut), listOf(subscription), error = null, view = view, refreshing = false, onRefresh = {}, onRetry = {})
        }
        onNodeWithTag("workers:header").assertIsDisplayed()
        onNodeWithTag("workers:worker-logged-out").assertExists()
        onNodeWithTag("workers:needs-login-logged-out").assertExists()
        onNodeWithTag("workers:auth-h1").assertExists()
        onNodeWithTag("workers:window-five_hour").assertExists()
        onNodeWithTag("workers:worker-paused").assertDoesNotExist()
        // Not on a phone: the header's line says the same there.
        onNodeWithTag("workers:stats").assertDoesNotExist()

        onNodeWithTag("workers:inactive-toggle").performClick()
        onNodeWithTag("workers:worker-paused").assertExists()
    }

    @Test
    fun theSubscriptionsTabShowsTheAccountsOnAWideWindowInAGrid() = runComposeUiTest {
        val view = WorkersViewState().apply { tab = CapacityTab.Subscriptions }
        setContent {
            CompositionLocalProvider(LocalWindowClass provides WindowClass.Expanded) {
                WorkersBoard(listOf(online, loggedOut), listOf(subscription), error = null, view = view, refreshing = false, onRefresh = {}, onRetry = {})
            }
        }
        onNodeWithTag("workers:stats").assertExists()
        onNodeWithTag("workers:subscription-s1").assertExists()
        onNodeWithTag("workers:worker-online").assertDoesNotExist()
    }

    @Test
    fun emptyListsSayWhy() = runComposeUiTest {
        val view = WorkersViewState()
        setContent {
            WorkersBoard(emptyList(), emptyList(), error = null, view = view, refreshing = false, onRefresh = {}, onRetry = {})
        }
        onNodeWithTag("workers:empty").assertExists()
        view.tab = CapacityTab.Subscriptions
        waitForIdle()
        onNodeWithTag("workers:subscriptions-empty").assertExists()
    }

    @Test
    fun theMenuMarkCountsMachinesThatNeedAPerson() {
        val host = FakeAgentizHost()
        val runtime = FakeAppRuntime(WorkersApp().id, TestScope(UnconfinedTestDispatcher()), declaredServices = setOf(AgentizHost.Key))
        runtime.provide(AgentizHost.Key, host)
        val ctx = BadgeRecorder(runtime)
        WorkersApp().setup(ctx)
        assertNull(ctx.badge!!.value)
        host.summary.value = ActivitySummaryDto(workerAlerts = WorkerAlertsDto(needLogin = 1, offline = 2))
        assertEquals("3", ctx.badge!!.value)
    }

    @Test
    fun setupWithoutTheHostRegistersNothingAndDoesNotThrow() {
        val ctx = BadgeRecorder(FakeAppRuntime(WorkersApp().id, TestScope()))
        WorkersApp().setup(ctx)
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
