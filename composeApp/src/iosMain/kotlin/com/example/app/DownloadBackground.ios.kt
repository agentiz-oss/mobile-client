package com.example.app

import com.example.app.data.DownloadCenter
import kotlinx.cinterop.ExperimentalForeignApi
import platform.UIKit.UIApplication
import platform.UIKit.UIBackgroundTaskIdentifier
import platform.UIKit.UIBackgroundTaskInvalid

private var taskId: UIBackgroundTaskIdentifier = UIBackgroundTaskInvalid

/**
 * Asks iOS to keep the process running a little after the app is minimised while the «Скачать»
 * queue works. This is the *short* extension (tens of seconds, the system decides): enough for
 * photos and documents, not for a long video. A transfer that survives the app being suspended needs
 * a background `URLSession`, which is not here — what does not finish stays out of the cache and
 * is fetched when the file is opened.
 */
@OptIn(ExperimentalForeignApi::class)
fun installDownloadBackground() {
    DownloadCenter.keepAlive = { busy ->
        val app = UIApplication.sharedApplication
        if (busy && taskId == UIBackgroundTaskInvalid) {
            taskId = app.beginBackgroundTaskWithName("agentiz-downloads") {
                app.endBackgroundTask(taskId)
                taskId = UIBackgroundTaskInvalid
            }
        } else if (!busy && taskId != UIBackgroundTaskInvalid) {
            app.endBackgroundTask(taskId)
            taskId = UIBackgroundTaskInvalid
        }
    }
}
