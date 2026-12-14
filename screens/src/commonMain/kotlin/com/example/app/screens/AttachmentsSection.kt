package com.example.app.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Check
import com.composables.icons.lucide.Download
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.X
import com.example.app.data.AttachmentCache
import com.example.app.data.AttachmentDto
import com.example.app.data.DownloadCenter
import com.example.app.data.DownloadJob
import com.example.app.data.DownloadState
import com.example.app.i18n.strings
import com.example.app.platform.PickedFile
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Icon
import cx.m42.superizer.kit.IconButton
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.LocalWindowClass
import cx.m42.superizer.kit.Skeleton
import cx.m42.superizer.kit.Spinner
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.WindowClass
import cx.m42.superizer.kit.kitClickable
import cx.m42.superizer.kit.textColor
import cx.m42.superizer.kit.textStyles

/** A gallery card: the thumbnail's box and the two lines under it. */
private val CARD_WIDTH = 128.dp
private val THUMB_HEIGHT = 96.dp

/**
 * The files already on a task, as a strip under its description — a gallery, not a workspace.
 *
 * Attaching happens where a person is *writing* (a new task, a comment), because that is when they
 * have something to attach and something to say about it. What sits under the description is the
 * result of those moments, so this component only shows and opens; removing a file lives one level
 * in, in [AttachmentViewer], where the reader can already see what they are about to delete.
 *
 * On a phone the cards are one row that scrolls sideways; a wider window wraps them, because there
 * a row cut off at the edge hides files behind a gesture a mouse does not have.
 *
 * Tags: `attachment:gallery`, `attachment:card-<id>`; inside a card `attachment:thumb-loading-<id>`
 * while an image's bytes are on the wire and `attachment:glyph-<id>` for the stand-in of a file with
 * no picture (a video's is a play glyph).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AttachmentGallery(
    attachments: List<AttachmentDto>,
    onOpen: (AttachmentDto) -> Unit,
    loadBytes: suspend (AttachmentDto) -> ByteArray?,
    /** When set, the gallery offers «Скачать все» and a download button on each card (see [DownloadCenter]). */
    taskId: String? = null,
) {
    if (attachments.isEmpty()) return
    val jobs = DownloadCenter.jobs.collectAsState().value
    fun jobOf(id: String): DownloadJob? = jobs.firstOrNull { it.attachmentId == id }

    Column(
        modifier = Modifier.fillMaxWidth().testTag("attachment:gallery"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = strings.attachmentCount(attachments.size), variant = TextVariant.Muted)
            if (taskId != null) DownloadAllControl(taskId, attachments, jobs)
        }
        val cards: @Composable () -> Unit = {
            attachments.forEach { attachment ->
                AttachmentCard(
                    attachment = attachment,
                    onOpen = { onOpen(attachment) },
                    loadBytes = loadBytes,
                    job = jobOf(attachment.id),
                    onDownload = taskId?.let { id -> { DownloadCenter.enqueue(id, listOf(attachment)) } },
                )
            }
        }
        if (LocalWindowClass.current == WindowClass.Compact) {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) { cards() }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) { cards() }
        }
    }
}

@Composable
private fun AttachmentCard(
    attachment: AttachmentDto,
    onOpen: () -> Unit,
    loadBytes: suspend (AttachmentDto) -> ByteArray?,
    job: DownloadJob?,
    onDownload: (() -> Unit)?,
) {
    // `job` changing is what recomposes this; the cache itself is not observable.
    val onDevice = job?.state == DownloadState.DONE || AttachmentCache.has(attachment.id)
    val busy = job?.state == DownloadState.QUEUED || job?.state == DownloadState.DOWNLOADING
    val shape = Kit.shapes.lg
    Column(
        modifier = Modifier
            .width(CARD_WIDTH)
            .testTag("attachment:card-${attachment.id}")
            .clip(shape)
            .background(Kit.colors.card)
            .border(1.dp, Kit.colors.border, shape)
            .kitClickable(onClick = onOpen),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().height(THUMB_HEIGHT).background(Kit.colors.muted),
            contentAlignment = Alignment.Center,
        ) {
            if (attachment.isImage) AttachmentThumbnail(attachment, loadBytes) else FileGlyph(attachment)
            if (onDownload != null && !onDevice && !busy) {
                Box(modifier = Modifier.align(Alignment.TopEnd).padding(2.dp)) {
                    IconButton(
                        icon = Lucide.Download,
                        contentDescription = strings.downloadAll,
                        onClick = onDownload,
                        size = ButtonSize.Sm,
                        modifier = Modifier.testTag("attachment:download-${attachment.id}"),
                    )
                }
            }
        }
        DownloadBar(job)
        Column(modifier = Modifier.padding(horizontal = Kit.spacing.sm, vertical = 6.dp)) {
            Text(
                text = attachment.fileName,
                variant = TextVariant.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val status = when {
                job?.state == DownloadState.DOWNLOADING && job.total > 0 ->
                    "${formatBytes(job.received)} / ${formatBytes(job.total)}"
                job?.state == DownloadState.DOWNLOADING -> formatBytes(job.received)
                job?.state == DownloadState.QUEUED -> "…"
                job?.state == DownloadState.FAILED -> strings.downloadFailed
                onDevice -> "✓ ${strings.downloadedOnDevice}"
                else -> sizeLabel(attachment) ?: "—"
            }
            Text(
                text = status,
                style = Kit.textStyles.caption,
                color = if (job?.state == DownloadState.FAILED) Kit.colors.destructive else Kit.colors.mutedForeground,
                modifier = Modifier.testTag("attachment:status-${attachment.id}"),
            )
        }
    }
}

/** A thin bar under the thumbnail while the file is on the wire; nothing otherwise. */
@Composable
private fun DownloadBar(job: DownloadJob?) {
    if (job == null || (job.state != DownloadState.DOWNLOADING && job.state != DownloadState.QUEUED)) return
    val fraction = if (job.total > 0) (job.received.toFloat() / job.total).coerceIn(0f, 1f) else 0f
    Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(Kit.colors.border)) {
        Box(modifier = Modifier.fillMaxWidth(fraction).height(3.dp).background(Kit.colors.foreground))
    }
}

/**
 * «Скачать все» — and, while it runs, how many of the files are done plus a way to stop it. Files
 * that are already on the device do not count as work; when nothing is left to fetch the control is
 * not drawn at all.
 */
@Composable
private fun DownloadAllControl(taskId: String, attachments: List<AttachmentDto>, jobs: List<DownloadJob>) {
    val mine = attachments.map { it.id }.toSet()
    val ours = jobs.filter { it.attachmentId in mine }
    val running = ours.count { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING }
    val failed = ours.count { it.state == DownloadState.FAILED }
    val todo = attachments.count { a -> !AttachmentCache.has(a.id) && ours.none { it.attachmentId == a.id && it.state == DownloadState.DONE } }
    when {
        running > 0 -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            Text(
                text = strings.downloadProgress(ours.count { it.state == DownloadState.DONE }, ours.size),
                variant = TextVariant.Small,
                modifier = Modifier.testTag("attachment:download-progress"),
            )
            Button(
                text = strings.downloadCancel,
                onClick = { DownloadCenter.cancelAll() },
                variant = ButtonVariant.Outline,
                size = ButtonSize.Sm,
                modifier = Modifier.testTag("attachment:download-cancel"),
            )
        }
        failed > 0 || todo > 0 -> Button(
            text = if (failed > 0) strings.downloadRetry else strings.downloadAll,
            onClick = { DownloadCenter.enqueue(taskId, attachments) },
            variant = ButtonVariant.Outline,
            size = ButtonSize.Sm,
            modifier = Modifier.testTag("attachment:download-all"),
        )
    }
}

/**
 * Decodes the image on the fly. A failed decode falls back to the file glyph rather than an error:
 * the server stores whatever the phone produced, and a HEIC from an iPhone is not decodable on
 * every target the app builds for.
 */
@Composable
private fun AttachmentThumbnail(
    attachment: AttachmentDto,
    loadBytes: suspend (AttachmentDto) -> ByteArray?,
) {
    var bitmap by remember(attachment.id) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(attachment.id) { mutableStateOf(false) }

    LaunchedEffect(attachment.id) {
        val bytes = loadBytes(attachment)
        if (bytes == null) {
            failed = true
            return@LaunchedEffect
        }
        bitmap = runCatching { bytes.decodeToImageBitmap() }.getOrElse {
            failed = true
            null
        }
    }

    val image = bitmap
    when {
        image != null -> Image(
            bitmap = image,
            contentDescription = attachment.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        failed -> FileGlyph(attachment)
        // Still on the wire: the shape of what is coming, never a claim that the file is broken.
        else -> Skeleton(Modifier.fillMaxSize().testTag("attachment:thumb-loading-${attachment.id}"), shape = Kit.shapes.sm)
    }
}

/** The stand-in for a thumbnail when there is nothing to render: an icon and the file's family. */
@Composable
internal fun FileGlyph(attachment: AttachmentDto) {
    Column(
        modifier = Modifier.testTag("attachment:glyph-${attachment.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
    ) {
        Icon(
            when {
                attachment.isImage -> Lucide.Image
                // A recording gets the glyph of what tapping it does, not a frame: decoding a
                // poster frame means downloading the whole file, which for a worker's recording
                // is a trip to the worker per card.
                attachment.isVideo -> Lucide.Play
                else -> Lucide.FileText
            },
            contentDescription = null,
            size = 28.dp,
            tint = Kit.colors.mutedForeground,
        )
        Text(text = fileGlyph(attachment), style = Kit.textStyles.overline, color = Kit.colors.mutedForeground)
    }
}

/**
 * Files chosen but not sent yet, with the two ways to choose more.
 *
 * Staged rather than uploaded on pick: a photo attached to a comment belongs *with* the comment,
 * and uploading on pick would leave the file on the task even when the person then changed their
 * mind and cleared what they were writing.
 *
 * Tags: `attachment:pick-photos`, `attachment:pick-files`, `attachment:upload`,
 * `attachment:staged-<index>`, `attachment:remove-<index>`.
 */
@Composable
fun AttachmentStaging(
    staged: List<PickedFile>,
    busy: Boolean,
    uploadLabel: String?,
    onPickPhotos: () -> Unit,
    onPickFiles: () -> Unit,
    onRemove: (Int) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm)) {
            // Side by side and only as wide as their words where there is room; on a phone they
            // share the row, so either is under a thumb.
            val share = if (LocalWindowClass.current == WindowClass.Compact) Modifier.weight(1f) else Modifier
            Button(
                text = strings.attachmentPhoto,
                onClick = onPickPhotos,
                modifier = share.testTag("attachment:pick-photos"),
                variant = ButtonVariant.Outline,
                enabled = !busy,
                leadingIcon = Lucide.Image,
            )
            Button(
                text = strings.attachmentFile,
                onClick = onPickFiles,
                modifier = share.testTag("attachment:pick-files"),
                variant = ButtonVariant.Outline,
                enabled = !busy,
                leadingIcon = Lucide.Paperclip,
            )
        }

        if (uploadLabel != null) {
            Row(
                modifier = Modifier.testTag("attachment:upload"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                Spinner(size = 14.dp, color = Tone.Warn.textColor())
                Text(text = uploadLabel, variant = TextVariant.Small, color = Tone.Warn.textColor())
            }
        }

        staged.forEachIndexed { index, file ->
            Row(
                modifier = Modifier.fillMaxWidth().testTag("attachment:staged-$index"),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Lucide.FileText, contentDescription = null, size = 16.dp, tint = Kit.colors.mutedForeground)
                Text(
                    text = "${file.fileName} · ${formatBytes(file.bytes.size.toLong())}",
                    variant = TextVariant.Small,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                // The list must not change under an upload that is reading it.
                IconButton(
                    icon = Lucide.X,
                    contentDescription = strings.attachmentRemove,
                    onClick = { onRemove(index) },
                    modifier = Modifier.testTag("attachment:remove-$index"),
                    size = ButtonSize.Sm,
                    enabled = !busy,
                )
            }
        }
    }
}

/** The size the way a person says it, or null while a worker file's size is not known yet. */
internal fun sizeLabel(attachment: AttachmentDto): String? = attachment.knownSizeBytes?.let(::formatBytes)

/**
 * The family a file with no picture is labelled by — by family, not by extension list. Latin on
 * purpose and the same in every language: these are the words printed on the file itself.
 */
private fun fileGlyph(attachment: AttachmentDto): String {
    val mime = attachment.mimeType.orEmpty()
    val name = attachment.fileName.lowercase()
    return when {
        mime == "application/pdf" || name.endsWith(".pdf") -> "PDF"
        mime.startsWith("video/") -> "VIDEO"
        mime.startsWith("audio/") -> "AUDIO"
        name.endsWith(".zip") || name.endsWith(".gz") || name.endsWith(".tar") -> "ZIP"
        mime.startsWith("text/") -> "TXT"
        else -> "FILE"
    }
}

/**
 * A size the way a person says it. A thin name over the string tables, kept because callers know
 * it: one decimal place and the units are the language's — common code has no `String.format`
 * across targets, and the decimal separator is a comma in two of the three languages here.
 */
fun formatBytes(bytes: Long): String = strings.bytes(bytes)
