package com.example.app.assistant

import com.example.app.data.ActivitySummaryDto
import com.example.app.data.ProjectDto
import com.example.app.data.Session
import com.example.app.data.UserDto
import com.example.app.host.AgentizHost
import kotlinx.coroutines.flow.MutableStateFlow

/** The host's service as an app sees it: a signed-in session and a count of the 401s reported to it. */
internal class FakeHost(serverUrl: String = "https://agentiz.example") : AgentizHost {
    override val session = MutableStateFlow(Session(serverUrl, "mobile-token", UserDto(login = "admin")))
    override val summary = MutableStateFlow(ActivitySummaryDto())
    override val activeRuns = MutableStateFlow(0)
    override val projectScope = MutableStateFlow<String?>(null)
    override val projects = MutableStateFlow<List<ProjectDto>>(emptyList())
    override fun selectProject(projectId: String?) { projectScope.value = projectId }
    var unauthorizedCalls = 0
    override fun refreshSummary() = Unit
    override fun updateSession(session: Session) { this.session.value = session }
    override fun unauthorized() { unauthorizedCalls++ }
    override fun openNotifications() = Unit
}

/** A chat on the canned transport, and how many times a transport was asked for. */
internal class CannedTransports(private val transport: () -> AssistantTransport = { DemoAssistantTransport("Демо", "ru") }) : AssistantTransports {
    var opened = 0
    var closed = 0
    override fun open(lang: String) = AssistantTransports.Opened(
        factory = { opened++; transport() },
        close = { closed++ },
    )
}
