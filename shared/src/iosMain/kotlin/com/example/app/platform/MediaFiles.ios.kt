package com.example.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import platform.AVFoundation.AVPlayer
import platform.AVFoundation.play
import platform.AVKit.AVPlayerViewController
import platform.CoreGraphics.CGRectMake
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileSize
import platform.Foundation.NSNumber
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSURL
import platform.Foundation.create
import platform.Foundation.writeToFile
import platform.UIKit.UIActivityViewController
import platform.UIKit.UIApplication
import platform.UIKit.UIViewController
import platform.UIKit.popoverPresentationController
import platform.darwin.dispatch_async
import platform.darwin.dispatch_get_main_queue

/**
 * Files in `NSTemporaryDirectory()/agentiz-attachments/<key>/<name>`: the system may purge that
 * directory when the app is not running, which is exactly the lifetime a staged copy needs — the
 * server keeps the original.
 */
@Composable
actual fun rememberMediaFiles(): MediaFiles = remember { IosMediaFiles }

@OptIn(ExperimentalForeignApi::class)
private object IosMediaFiles : MediaFiles {

    override suspend fun stage(key: String, fileName: String, mimeType: String?, bytes: ByteArray): LocalMediaFile? =
        withContext(Dispatchers.IO) {
            val dir = NSTemporaryDirectory().trimEnd('/') + "/agentiz-attachments/" + safeFileName(key, "attachment")
            val manager = NSFileManager.defaultManager
            if (!manager.createDirectoryAtPath(dir, withIntermediateDirectories = true, attributes = null, error = null)) {
                return@withContext null
            }
            val path = "$dir/${safeFileName(fileName)}"
            val existing = (manager.attributesOfItemAtPath(path, error = null)?.get(NSFileSize) as? NSNumber)?.longLongValue
            if (existing != bytes.size.toLong()) {
                val written = bytes.toNSData().writeToFile(path, atomically = true)
                if (!written) return@withContext null
            }
            LocalMediaFile(location = path, fileName = fileName, mimeType = mimeType)
        }

    override fun share(file: LocalMediaFile) {
        val url = NSURL.fileURLWithPath(file.location)
        dispatch_async(dispatch_get_main_queue()) {
            val top = topViewController() ?: return@dispatch_async
            val sheet = UIActivityViewController(activityItems = listOf(url), applicationActivities = null)
            // On an iPad the sheet is a popover and UIKit raises an exception if it has nothing to
            // point at. The middle of the screen with no arrow is how a sheet opened from a dialog
            // looks there; an iPhone ignores this entirely.
            sheet.popoverPresentationController?.let { popover ->
                popover.sourceView = top.view
                top.view.bounds.useContents {
                    popover.sourceRect = CGRectMake(size.width / 2, size.height / 2, 0.0, 0.0)
                }
                popover.permittedArrowDirections = 0u
            }
            top.presentViewController(sheet, animated = true, completion = null)
        }
    }
}

/**
 * The system player, presented over the app: scrubbing, full screen, AirPlay and its own share
 * button come with it. Started by a tap on the poster rather than embedded, because a UIKit view
 * inside the kit's dialog (a Compose popup layer) is not something interop promises to draw.
 */
@OptIn(ExperimentalForeignApi::class)
@Composable
actual fun VideoPlayer(file: LocalMediaFile, modifier: Modifier) {
    VideoPoster(
        onPlay = {
            dispatch_async(dispatch_get_main_queue()) {
                val top = topViewController() ?: return@dispatch_async
                val player = AVPlayer(uRL = NSURL.fileURLWithPath(file.location))
                val controller = AVPlayerViewController().apply { this.player = player }
                top.presentViewController(controller, animated = true) { player.play() }
            }
        },
        modifier = modifier,
    )
}

/** The controller on top of everything — a sheet already shown must not swallow the next one. */
private fun topViewController(): UIViewController? {
    var top = UIApplication.sharedApplication.keyWindow?.rootViewController ?: return null
    while (true) top = top.presentedViewController ?: break
    return top
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }
}
