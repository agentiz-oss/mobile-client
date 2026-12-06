package com.example.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import cx.m42.superizer.host.storage.PrefsStorage
import java.io.File

/**
 * Agentiz as a desktop window. A desktop window, not a phone's: the shell lays itself out by the
 * window's width (a sidebar here, the drawer and a bottom bar when dragged narrow). `--link=` stands
 * in for a notification tap: `--link=agentiz://app/inbox/feed`.
 */
fun main(args: Array<String>) {
    // Superizer's preferences next to the session and the cache, in the app's own directory.
    PrefsStorage.useDirectory(File(System.getProperty("user.home"), ".agentiz"))
    val host = AgentizAppHost(debug = true)
    args.firstOrNull { it.startsWith("--link=") }?.substringAfter('=')?.let(host::deliverLink)
    application {
        Window(
            onCloseRequest = ::exitApplication,
            state = rememberWindowState(width = 1280.dp, height = 820.dp),
            title = "Agentiz",
        ) {
            LaunchedEffect(Unit) { window.minimumSize = java.awt.Dimension(360, 560) }
            remember { host }
            App(host)
        }
    }
}
