package com.example.app.host

import com.example.app.data.ActivitySummaryDto
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import cx.m42.superizer.runtime.ServiceKey
import kotlinx.coroutines.flow.StateFlow

/**
 * What the host gives every Agentiz app, and the only thing an app knows of it.
 *
 * An app is a Superizer app: its whole view of the platform is its `AppRuntime`, and this is one
 * optional service of it — `runtime.require(AgentizHost.Key)`, declared in the app's manifest as
 * `requires = setOf(AgentizHost.Key)`. The host builds one Superizer per sign-in, so inside an app
 * there is always a session: signing out takes the app down with it.
 *
 * The counters live here rather than in an app because three places read them at once — the marks
 * beside the apps in the menu, Home, and the icon badge — and three requests for one number is how
 * a mark and a screen start to disagree.
 */
interface AgentizHost {
    /** Who is signed in and where. Renewed in place when the server hands over a fresh token. */
    val session: StateFlow<Session>

    /** `GET /activities/summary`, polled by the host: what waits on the person, and the worker alerts. */
    val summary: StateFlow<ActivitySummaryDto>

    /** How many runs are in flight right now, across every project. */
    val activeRuns: StateFlow<Int>

    /**
     * The project the person is looking at, or null for «Все проекты». The host's context switcher
     * sets it and the apps follow it: inbox, tasks, runs and Home show this project only.
     */
    val projectScope: StateFlow<String?>

    /** The projects this person can see, as the context switcher lists them; empty until the first answer. */
    val projects: StateFlow<List<ProjectDto>>

    /** Points every project-bound screen at [projectId]; null — all of them. The choice survives a restart. */
    fun selectProject(projectId: String?)

    /** Asks for the counters again now — after an answer, an approval, a dismissal. */
    fun refreshSummary()

    /** The profile changed on this device (the language): the stored session has to agree. */
    fun updateSession(session: Session)

    /** The API answered 401: the token is gone for good, the host shows the sign-in screen. */
    fun unauthorized()

    /** The host's page of notification settings — an inbox row's own panel links to the whole matrix. */
    fun openNotifications()

    companion object {
        val Key: ServiceKey<AgentizHost> = ServiceKey("agentiz.host")
    }
}
