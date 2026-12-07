package com.example.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import kotlinx.browser.document
import kotlinx.browser.window
import org.khronos.webgl.Int8Array
import org.khronos.webgl.set
import org.w3c.dom.HTMLAnchorElement
import org.w3c.dom.url.URL
import org.w3c.files.Blob
import org.w3c.files.BlobPropertyBag

/**
 * The browser has no file system to stage into, so a "file" here is a `blob:` URL over the bytes:
 * sharing downloads it and playing opens it in a tab, where the browser's own player takes over.
 * The URLs are kept for the page's lifetime — a handful of attachments a session, and revoking one
 * a tab is still playing would cut the video off.
 */
@Composable
actual fun rememberMediaFiles(): MediaFiles = remember { BrowserMediaFiles }

private object BrowserMediaFiles : MediaFiles {
    private val urls = mutableMapOf<String, String>()

    override suspend fun stage(key: String, fileName: String, mimeType: String?, bytes: ByteArray): LocalMediaFile? {
        val cacheKey = "$key/${bytes.size}"
        val url = urls.getOrPut(cacheKey) {
            val view = Int8Array(bytes.size)
            for (index in bytes.indices) view[index] = bytes[index]
            val blob = Blob(listOf<JsAny?>(view).toJsArray(), BlobPropertyBag(type = mimeType ?: "application/octet-stream"))
            URL.createObjectURL(blob)
        }
        return LocalMediaFile(location = url, fileName = fileName, mimeType = mimeType)
    }

    override fun share(file: LocalMediaFile) {
        val anchor = document.createElement("a") as HTMLAnchorElement
        anchor.href = file.location
        anchor.download = file.fileName
        anchor.click()
    }

    /** The browser's own viewer for the type: its PDF reader, its player, its image view. */
    override fun open(file: LocalMediaFile) {
        window.open(file.location, "_blank")
    }
}

/** The browser's reader is better than anything drawn here; the viewer offers [MediaFiles.open]. */
actual suspend fun openPdf(file: LocalMediaFile): PdfPages? = null

@Composable
actual fun SystemBarsHidden(hidden: Boolean) = Unit

@Composable
actual fun VideoPlayer(file: LocalMediaFile, modifier: Modifier) {
    VideoPoster(onPlay = { window.open(file.location, "_blank") }, modifier = modifier)
}
