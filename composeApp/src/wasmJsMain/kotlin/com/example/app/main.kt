@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.example.app

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport

/** Agentiz in a browser tab: the same host as the desktop's, its files in `localStorage`. `?link=` stands in for a tap. */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    val host = AgentizAppHost(debug = true)
    linkFromQuery()?.let(host::deliverLink)
    ComposeViewport(viewportContainerId = "composeTarget") { App(host) }
}

private fun linkFromQuery(): String? =
    kotlinx.browser.window.location.search.removePrefix("?").split('&')
        .map { it.substringBefore('=') to it.substringAfter('=', "") }
        .firstOrNull { it.first == "link" }?.second
        ?.let { decodeURIComponent(it) }
        ?.takeIf { it.startsWith("$SCHEME://") }

private external fun decodeURIComponent(value: String): String
