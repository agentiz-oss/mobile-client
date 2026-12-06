package com.example.app.runs

import com.example.app.host.AgentizHost
import cx.m42.superizer.testing.AppContractTest
import cx.m42.superizer.testing.FakeAppRuntime

class RunsContractTest : AppContractTest(RunsApp()) {

    override fun provideServices(runtime: FakeAppRuntime) {
        runtime.provide(AgentizHost.Key, FakeAgentizHost())
    }

    // The stack with a run's page open, as an earlier session left it, and a shape from before any.
    override val stateFixtures = listOf(
        """{"frames":[{"kind":"run","args":{"taskId":"t1","runId":"r1"}}]}""",
        """{}""",
    )
}
