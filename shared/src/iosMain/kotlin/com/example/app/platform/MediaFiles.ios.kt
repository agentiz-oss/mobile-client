package com.example.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.useContents
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import platform.CoreGraphics.CGSizeMake
import platform.PDFKit.kPDFDisplayBoxMediaBox
import platform.PDFKit.PDFDocument
import platform.QuickLook.QLPreviewController
import platform.QuickLook.QLPreviewControllerDataSourceProtocol
import platform.QuickLook.QLPreviewItemProtocol
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIScreen
import platform.darwin.NSInteger
import platform.darwin.NSObject
import platform.posix.memcpy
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

    override fun open(file: LocalMediaFile) {
        dispatch_async(dispatch_get_main_queue()) {
            val top = topViewController() ?: return@dispatch_async
            val source = QuickLookSource(QuickLookItem(NSURL.fileURLWithPath(file.location), file.fileName))
            // The controller holds its data source weakly; this reference is what keeps it alive
            // until the next preview replaces it.
            currentQuickLook = source
            val preview = QLPreviewController()
            preview.dataSource = source
            top.presentViewController(preview, animated = true, completion = null)
        }
    }
}

/** The one preview on screen, kept strongly — see [IosMediaFiles.open]. */
private var currentQuickLook: QuickLookSource? = null

private class QuickLookItem(private val url: NSURL, private val title: String) : NSObject(), QLPreviewItemProtocol {
    override fun previewItemURL(): NSURL = url
    override fun previewItemTitle(): String = title
}

private class QuickLookSource(private val item: QuickLookItem) : NSObject(), QLPreviewControllerDataSourceProtocol {
    override fun numberOfPreviewItemsInPreviewController(controller: QLPreviewController): NSInteger = 1L
    override fun previewController(controller: QLPreviewController, previewItemAtIndex: NSInteger): QLPreviewItemProtocol = item
}

/**
 * PDFKit's own page renderer: `thumbnailOfSize` draws the page on white at any size, off the main
 * thread, and needs no CoreGraphics context of ours. The image crosses into Compose as JPEG bytes
 * decoded by Skia — a copy per page on screen, which is what the platform's own viewers pay too.
 */
@OptIn(ExperimentalForeignApi::class)
actual suspend fun openPdf(file: LocalMediaFile): PdfPages? = withContext(Dispatchers.IO) {
    // An init that answers nil (not a PDF, unreadable) surfaces as an exception here.
    val document = runCatching { PDFDocument(uRL = NSURL.fileURLWithPath(file.location)) }.getOrNull()
        ?: return@withContext null
    val count = document.pageCount.toInt()
    if (count <= 0) return@withContext null
    val ratios = (0 until count).map { index ->
        val page = document.pageAtIndex(index.toULong())
        page?.boundsForBox(kPDFDisplayBoxMediaBox)?.useContents {
            if (size.height > 0.0) (size.width / size.height).toFloat() else null
        } ?: (1f / 1.414f)
    }
    IosPdfPages(document, ratios)
}

@OptIn(ExperimentalForeignApi::class)
private class IosPdfPages(private val document: PDFDocument, private val ratios: List<Float>) : PdfPages {
    private val lock = Mutex()

    override val pageCount: Int get() = ratios.size

    override fun aspectRatio(index: Int): Float = ratios.getOrElse(index) { 1f / 1.414f }

    override suspend fun render(index: Int, widthPx: Int): ImageBitmap? = lock.withLock {
        withContext(Dispatchers.IO) {
            val page = document.pageAtIndex(index.toULong()) ?: return@withContext null
            // thumbnailOfSize takes points and draws at the screen's scale; asking in pixels over
            // the scale gives a bitmap of the width the viewer asked for.
            val scale = UIScreen.mainScreen.scale.coerceAtLeast(1.0)
            val width = widthPx.coerceIn(1, 2048) / scale
            val height = width / aspectRatio(index)
            val image = page.thumbnailOfSize(CGSizeMake(width, height), kPDFDisplayBoxMediaBox)
            val data = UIImageJPEGRepresentation(image, 0.9) ?: return@withContext null
            runCatching { data.toByteArray().decodeToImageBitmap() }.getOrNull()
        }
    }

    override fun close() = Unit
}

/** The status bar on iOS belongs to the hosting controller, which the viewer does not own. */
@Composable
actual fun SystemBarsHidden(hidden: Boolean) = Unit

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
private fun NSData.toByteArray(): ByteArray {
    val size = length.toInt()
    val out = ByteArray(size)
    if (size > 0) out.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    return out
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData {
    if (isEmpty()) return NSData()
    return usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }
}
