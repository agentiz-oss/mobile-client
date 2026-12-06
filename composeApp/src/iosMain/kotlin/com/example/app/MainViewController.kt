package com.example.app

import androidx.compose.ui.window.ComposeUIViewController
import kotlin.experimental.ExperimentalNativeApi
import platform.UIKit.UIViewController

/**
 * One host per process, not per controller: SwiftUI may make a second controller on a scene
 * reconnect, and it draws the same host.
 */
@OptIn(ExperimentalNativeApi::class)
private val host: AgentizAppHost by lazy { AgentizAppHost(debug = Platform.isDebugBinary) }

/** The whole app as one UIKit controller, which `iosApp/ContentView.swift` wraps for SwiftUI. */
fun MainViewController(): UIViewController = ComposeUIViewController { App(host) }
