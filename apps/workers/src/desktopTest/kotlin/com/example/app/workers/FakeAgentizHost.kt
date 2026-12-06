package com.example.app.workers

import com.example.app.data.ActivitySummaryDto
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import com.example.app.data.UserDto
import com.example.app.host.AgentizHost
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * The host as a test sees it: signed in to a server nobody listens on, so a screen that loads on
 * its first frame gets a refused connection instead of reaching anything real.
 */
internal class FakeAgentizHost : AgentizHost {
    override val session = MutableStateFlow(Session("http://127.0.0.1:1", "test-token", UserDto(login = "test")))
    override val summary = MutableStateFlow(ActivitySummaryDto())
    override val activeRuns = MutableStateFlow(0)
    override val projectScope = MutableStateFlow<String?>(null)
    override val projects = MutableStateFlow<List<ProjectDto>>(emptyList())
    override fun selectProject(projectId: String?) { projectScope.value = projectId }
    var unauthorizedCalls = 0

    override fun refreshSummary() {}
    override fun updateSession(session: Session) { this.session.value = session }
    override fun unauthorized() { unauthorizedCalls++ }
    override fun openNotifications() {}
}
