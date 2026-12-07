package com.example.app.platform

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Play
import com.example.app.i18n.strings
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.kitClickable

/**
 * An attachment's bytes put where the platform's own player and share sheet can reach them.
 *
 * [location] is whatever that platform hands those two: an absolute path in the app's cache on
 * Android, iOS and desktop, a `blob:` URL in the browser. Common code never opens it — it only
 * passes it back to [MediaFiles.share] and [VideoPlayer] — which is why it is a string and not a
 * path type no browser has.
 */
class LocalMediaFile(
    val location: String,
    val fileName: String,
    val mimeType: String?,
)

/** What [rememberMediaFiles] returns: staging bytes into a file, and handing a file to the system. */
interface MediaFiles {
    /**
     * Writes [bytes] under a name derived from [key] and [fileName], off the UI thread. The same
     * key and size answer the file already written, so reopening a viewer does not rewrite it.
     * Null when this target cannot hold a file at all.
     */
    suspend fun stage(key: String, fileName: String, mimeType: String?, bytes: ByteArray): LocalMediaFile?

    /**
     * The platform's way to send a file elsewhere: the share sheet on iOS
     * (`UIActivityViewController`), the chooser on Android (`ACTION_SEND`), a save dialog on the
     * desktop and a download in the browser — the two last have no share sheet to offer.
     */
    fun share(file: LocalMediaFile)

    /**
     * Hands the file to the platform's own viewer for its type: Quick Look on iOS (office
     * documents, text, audio — whatever the system can preview, with its own zoom and rotation),
     * an `ACTION_VIEW` chooser on Android (the PDF reader, the gallery, an office app the person
     * installed), the operating system's default application on the desktop and a new tab in the
     * browser. This is the answer for every file the in-app viewer does not draw itself.
     */
    fun open(file: LocalMediaFile)
}

/**
 * A PDF opened for drawing page by page. Pages are rendered on demand at the width asked for, so a
 * long document costs memory only for the pages on screen.
 */
interface PdfPages {
    val pageCount: Int

    /** Width over height of a page, known without rendering it — what reserves its place in a list. */
    fun aspectRatio(index: Int): Float

    /** The page as a bitmap [widthPx] wide on a white background, or null when it could not be drawn. */
    suspend fun render(index: Int, widthPx: Int): ImageBitmap?

    fun close()
}

/**
 * Opens a staged PDF with the platform's renderer (`PdfRenderer` on Android, PDFKit on iOS). Null
 * where there is none (desktop, browser) or when the document cannot be read — encrypted, broken —
 * and the viewer then offers [MediaFiles.open] instead.
 */
expect suspend fun openPdf(file: LocalMediaFile): PdfPages?

/**
 * Hides the status and navigation bars while [hidden] is true and brings them back when it turns
 * false or this leaves the composition — the full-screen mode of the attachment viewer. A swipe
 * from the edge shows them for a moment, as everywhere else on the platform. A no-op where the
 * app does not own the bars (iOS draws its status bar per controller, desktop and browser have none).
 */
@Composable
expect fun SystemBarsHidden(hidden: Boolean)

/**
 * The platform's media seam, bound to the composition (Android needs its `Context`, and the
 * chooser is started from it).
 */
@Composable
expect fun rememberMediaFiles(): MediaFiles

/**
 * Plays a staged video (or a recording) with the platform's own player: an inline `VideoView`
 * filling [modifier]'s box on Android — the viewer is already full screen, and turning the phone
 * turns the picture with it — the system `AVPlayerViewController` on iOS (presented full screen on a
 * tap — inside a Compose popup an embedded UIKit view is not reliable, and the system player brings
 * scrubbing, rotation, AirPlay and Picture-in-Picture for free), and the operating system's player
 * or a browser tab elsewhere.
 *
 * Tag: `media:video`, plus `media:play` on the poster a tap starts from.
 */
@Composable
expect fun VideoPlayer(file: LocalMediaFile, modifier: Modifier = Modifier)

/**
 * The poster shown where a video is started by a tap rather than inline: one glyph and the button
 * that says what it does. Shared by the targets whose player lives outside the composition.
 */
@Composable
internal fun VideoPoster(onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(200.dp)
            .clip(Kit.shapes.md)
            .background(Kit.colors.muted)
            .kitClickable(onClick = onPlay)
            .testTag("media:video"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md, Alignment.CenterVertically),
    ) {
        Icon(Lucide.Play, contentDescription = null, size = 40.dp, tint = Kit.colors.mutedForeground)
        Button(text = strings.attachmentPlayVideo, onClick = onPlay, modifier = Modifier.testTag("media:play"))
    }
}

/**
 * A file name safe to put on disk: separators and control characters replaced, never empty, never
 * a path of its own. The name still reaches the share sheet as written, which is what the receiving
 * app shows.
 */
internal fun safeFileName(name: String, fallback: String = "file"): String {
    val cleaned = name
        .map { c -> if (c == '/' || c == '\\' || c == ':' || c.code < 0x20) '_' else c }
        .joinToString("")
        .trim()
        .trimStart('.')
        .take(120)
    return cleaned.ifBlank { fallback }
}
