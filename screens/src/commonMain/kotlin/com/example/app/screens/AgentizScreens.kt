package com.example.app.screens

import com.example.app.ui.FrameScreens
import com.example.app.ui.Frames

/**
 * The frames this module draws for every app: a task and a run. Registered once, at host start, so
 * an app that only *opens* a task (the inbox, a project's list, the run board) never compiles
 * against the task screen.
 */
object AgentizScreens {
    fun register() {
        FrameScreens.register(Frames.TASK) { scope -> TaskDetailScreen(scope) }
        FrameScreens.register(Frames.RUN) { scope -> RunDetailScreen(scope) }
    }
}
