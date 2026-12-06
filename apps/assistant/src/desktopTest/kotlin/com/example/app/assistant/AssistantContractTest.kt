package com.example.app.assistant

import com.example.app.host.AgentizHost
import cx.m42.superizer.testing.AppContractTest
import cx.m42.superizer.testing.FakeAppRuntime

class AssistantContractTest : AppContractTest(AssistantApp(CannedTransports())) {
    override val configFixtures = listOf("""{}""", """{"schemaVersion":1}""")
    override val stateFixtures = listOf("""{}""", """{"draft":"half a question"}""", """{"draft":{"old":"shape"}}""")

    override fun provideServices(runtime: FakeAppRuntime) {
        runtime.provide(AgentizHost.Key, FakeHost())
    }
}
