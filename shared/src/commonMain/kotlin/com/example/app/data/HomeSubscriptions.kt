package com.example.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Which subscriptions' limits Home («Обзор») shows. Pinned from the «Воркеры» screen, read by
 * Home — two modules that do not know each other, hence a flow here in `shared`. Backed by
 * [AppSettings.homeSubscriptions], so the choice stays on this device and survives a restart.
 */
object HomeSubscriptions {
    private val state = MutableStateFlow(AppSettings.homeSubscriptions)

    val pinned: StateFlow<List<String>> = state.asStateFlow()

    fun toggle(subscriptionId: String) {
        val next = if (subscriptionId in state.value) state.value - subscriptionId else state.value + subscriptionId
        state.value = next
        AppSettings.homeSubscriptions = next
    }
}
