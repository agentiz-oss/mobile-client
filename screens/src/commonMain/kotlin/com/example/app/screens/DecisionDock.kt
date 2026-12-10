package com.example.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.Separator

/**
 * The bar at the bottom of a screen that holds the button sending an open decision.
 *
 * A decision form opens inside a scrolling page — under a long question, a task's description, a
 * list of options — and its «send» used to sit at the very end of it, somewhere below the fold:
 * the reader scrolled up and down looking for it ("где она?"). With a dock around the page, the
 * form's last step ([DecisionButtons]) is drawn here instead, pinned over the bottom edge, for as
 * long as the form is open; the page keeps a gap of the bar's height so nothing ends up under it.
 *
 * One bar per screen: the screens open one decision at a time, and the newest one to register wins.
 */
class DecisionDock internal constructor() {
    internal var bar by mutableStateOf<DockedBar?>(null)
}

internal class DockedBar(val content: @Composable () -> Unit)

/** The dock of the screen around, or null — then [DecisionButtons] draws in place, as before. */
val LocalDecisionDock = staticCompositionLocalOf<DecisionDock?> { null }

/** The page with a dock under it. [content] fills the box; the bar overlays its bottom edge. */
@Composable
fun DecisionDockHost(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val dock = remember { DecisionDock() }
    Box(modifier) {
        CompositionLocalProvider(LocalDecisionDock provides dock) { content() }
        DockBar(dock, Modifier.align(Alignment.BottomCenter))
    }
}

/** Apart from the host so that a form registering its bar recomposes only the bar. */
@Composable
private fun DockBar(dock: DecisionDock, modifier: Modifier) {
    val bar = dock.bar ?: return
    Column(modifier.fillMaxWidth().background(Kit.colors.background).testTag("decision:dock")) {
        Separator()
        Box(Modifier.fillMaxWidth().padding(horizontal = Kit.spacing.lg, vertical = Kit.spacing.md)) {
            bar.content()
        }
    }
}

/**
 * Puts [content] into the screen's dock while this is composed and returns true, or returns false
 * when there is no dock — then the caller draws it in place. [content] is taken once: whatever it
 * shows must be read from state (`rememberUpdatedState`), not captured as a plain value.
 * The page gets a gap of the bar's height in return, so its last lines can still be scrolled out
 * from under the bar.
 */
@Composable
internal fun Docked(content: @Composable () -> Unit): Boolean {
    val dock = LocalDecisionDock.current ?: return false
    val bar = remember { DockedBar(content) }
    DisposableEffect(dock, bar) {
        dock.bar = bar
        onDispose { if (dock.bar === bar) dock.bar = null }
    }
    Spacer(Modifier.height(DOCK_GAP))
    return true
}

/** A bar's height: one button and its padding. */
private val DOCK_GAP = 72.dp
