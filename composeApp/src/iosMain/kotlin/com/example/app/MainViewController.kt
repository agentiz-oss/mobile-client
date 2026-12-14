package com.example.app

import androidx.compose.ui.window.ComposeUIViewController
import com.example.app.update.TestFlightUpdate
import kotlin.experimental.ExperimentalNativeApi
import platform.UIKit.UIViewController

/**
 * One host per process, not per controller: SwiftUI may make a second controller on a scene
 * reconnect, and it draws the same host.
 */
@OptIn(ExperimentalNativeApi::class)
private val host: AgentizAppHost by lazy { AgentizAppHost(debug = Platform.isDebugBinary) }

/**
 * The whole app as one UIKit controller, which `iosApp/ContentView.swift` wraps for SwiftUI.
 * Its start is the app's: the TestFlight build looks for a newer one (see [TestFlightUpdate]).
 */
fun MainViewController(): UIViewController {
    TestFlightUpdate.start()
    installDownloadBackground()
    return ComposeUIViewController { App(host, overlay = { TestFlightUpdate.Overlay() }) }
}
