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
}

/**
 * The platform's media seam, bound to the composition (Android needs its `Context`, and the
 * chooser is started from it).
 */
@Composable
expect fun rememberMediaFiles(): MediaFiles

/**
 * Plays a staged video with the platform's own player: inline `VideoView` on Android, the system
 * `AVPlayerViewController` on iOS (presented full screen on a tap — inside the kit's dialog an
 * embedded UIKit view is not reliable, and the system player brings scrubbing, AirPlay and
 * Picture-in-Picture for free), and the operating system's player or a browser tab elsewhere.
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
