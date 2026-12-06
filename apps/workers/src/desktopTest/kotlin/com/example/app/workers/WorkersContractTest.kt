package com.example.app.workers

import com.example.app.host.AgentizHost
import cx.m42.superizer.testing.AppContractTest
import cx.m42.superizer.testing.FakeAppRuntime

class WorkersContractTest : AppContractTest(WorkersApp()) {

    override fun provideServices(runtime: FakeAppRuntime) {
        runtime.provide(AgentizHost.Key, FakeAgentizHost())
    }

    // The subscriptions tab left open, a tab this build has never heard of, and a shape from before any.
    override val stateFixtures = listOf(
        """{"frames":[],"extra":{"tab":"Subscriptions"}}""",
        """{"frames":[],"extra":{"tab":"Gone"}}""",
        """{}""",
    )
}
