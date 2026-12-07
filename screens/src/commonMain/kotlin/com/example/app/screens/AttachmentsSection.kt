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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.FileText
import com.composables.icons.lucide.Image
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Paperclip
import com.composables.icons.lucide.Play
import com.composables.icons.lucide.Share
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.example.app.data.AttachmentDto
import com.example.app.i18n.strings
import com.example.app.platform.LocalMediaFile
import com.example.app.platform.PickedFile
import com.example.app.platform.VideoPlayer
import com.example.app.platform.rememberMediaFiles
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.Dialog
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
) {
    if (attachments.isEmpty()) return

    Column(
        modifier = Modifier.fillMaxWidth().testTag("attachment:gallery"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        Text(text = strings.attachmentCount(attachments.size), variant = TextVariant.Muted)
        val cards: @Composable () -> Unit = {
            attachments.forEach { attachment ->
                AttachmentCard(attachment = attachment, onOpen = { onOpen(attachment) }, loadBytes = loadBytes)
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
) {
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
        }
        Column(modifier = Modifier.padding(horizontal = Kit.spacing.sm, vertical = 6.dp)) {
            Text(
                text = attachment.fileName,
                variant = TextVariant.Small,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(text = sizeLabel(attachment) ?: "—", style = Kit.textStyles.caption, color = Kit.colors.mutedForeground)
        }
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
private fun FileGlyph(attachment: AttachmentDto) {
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

/**
 * A close look at one attachment, and the only place a file can be removed from a task: the reader
 * is looking straight at what they are deleting, which the strip under the description cannot
 * promise at thumbnail size. That is also why «Удалить» acts at once here instead of asking again —
 * this dialog is the question.
 *
 * Images render here; a video plays in the platform's own player ([VideoPlayer]); anything else
 * says it cannot be shown. Whatever it is, «Поделиться» hands the file to the system share sheet —
 * which is how a screenshot an agent made reaches a chat with the people who decide about it.
 *
 * A file that lives on a worker may take half a minute to arrive (the server fetches it first), so
 * its loading state says so instead of a bare skeleton, and a worker that is offline is the
 * server's message with a retry, never a broken picture.
 *
 * The kit's dialog: a sheet on a phone, a centred card in a wider window. Draw it only while a file
 * is open; it covers the window by itself. [onDelete] null means the reader may look but not
 * remove — an agent's files on its question are not the inbox's to delete.
 *
 * Tags: `attachment:viewer-image`, `attachment:viewer-video`, `attachment:viewer-loading`,
 * `attachment:viewer-worker-loading`, `attachment:viewer-failed`, `attachment:retry`,
 * `attachment:viewer-unviewable`, `attachment:share`, `attachment:delete`, `attachment:close`.
 */
@Composable
fun AttachmentViewer(
    attachment: AttachmentDto,
    load: AttachmentLoad,
    busy: Boolean,
    onRetry: () -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    val bytes = (load as? AttachmentLoad.Loaded)?.bytes
    val bitmap = remember(attachment.id, bytes) {
        if (attachment.isVideo) null else bytes?.let { runCatching { it.decodeToImageBitmap() }.getOrNull() }
    }
    val media = rememberMediaFiles()
    // Staged as soon as the bytes are here: the player needs a file, and so does the share sheet —
    // and a share that first spent a second writing would read as a button that did nothing.
    var staged by remember(attachment.id, bytes) { mutableStateOf<LocalMediaFile?>(null) }
    LaunchedEffect(attachment.id, bytes) {
        if (bytes != null) staged = media.stage(attachment.id, attachment.fileName, attachment.mimeType, bytes)
    }

    Dialog(
        onDismiss = onClose,
        title = attachment.fileName,
        description = sizeLabel(attachment),
        width = 720.dp,
        closeLabel = strings.close,
        footer = {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
            ) {
                Button(
                    text = strings.close,
                    onClick = onClose,
                    modifier = Modifier.testTag("attachment:close"),
                    variant = ButtonVariant.Ghost,
                    enabled = !busy,
                )
                Button(
                    text = strings.attachmentShare,
                    onClick = { staged?.let(media::share) },
                    modifier = Modifier.testTag("attachment:share"),
                    variant = ButtonVariant.Outline,
                    enabled = staged != null,
                    leadingIcon = Lucide.Share,
                )
                if (onDelete != null) {
                    Button(
                        text = if (busy) strings.attachmentDeleting else strings.attachmentDelete,
                        onClick = onDelete,
                        modifier = Modifier.testTag("attachment:delete"),
                        variant = ButtonVariant.Destructive,
                        enabled = !busy,
                        loading = busy,
                        leadingIcon = Lucide.Trash2,
                    )
                }
            }
        },
    ) {
        when (load) {
            is AttachmentLoad.Failed -> AttachmentFailed(load, onRetry)
            is AttachmentLoad.Loaded -> when {
                bitmap != null -> Image(
                    bitmap = bitmap,
                    contentDescription = attachment.fileName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().clip(Kit.shapes.md).testTag("attachment:viewer-image"),
                )
                attachment.isVideo -> {
                    val file = staged
                    if (file != null) {
                        Box(Modifier.fillMaxWidth().testTag("attachment:viewer-video")) { VideoPlayer(file) }
                    } else {
                        Skeleton(Modifier.fillMaxWidth().height(200.dp).testTag("attachment:viewer-loading"))
                    }
                }
                // A file the app cannot render still deserves an answer: it is on the server and the
                // agent will get it, which is the only thing the reader actually needs to know.
                else -> Text(
                    text = strings.attachmentUnviewable,
                    variant = TextVariant.Muted,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = Kit.spacing.xl).testTag("attachment:viewer-unviewable"),
                )
            }
            else -> if (attachment.awaitsWorker) {
                // Half a minute of skeleton reads as a hang; naming the trip makes it a wait.
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .testTag("attachment:viewer-worker-loading"),
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spinner(size = 16.dp)
                    Text(text = strings.attachmentFromWorker, variant = TextVariant.Muted)
                }
            } else {
                Skeleton(Modifier.fillMaxWidth().height(200.dp).testTag("attachment:viewer-loading"))
            }
        }
    }
}

/**
 * The viewer bound to a screen's [AttachmentLoader]: asks for the bytes when it opens and draws
 * whatever state they are in.
 */
@Composable
fun AttachmentViewer(
    attachment: AttachmentDto,
    loader: AttachmentLoader,
    busy: Boolean = false,
    onDelete: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    LaunchedEffect(attachment.id) { loader.request(attachment) }
    AttachmentViewer(
        attachment = attachment,
        load = loader.state(attachment),
        busy = busy,
        onRetry = { loader.retry(attachment) },
        onDelete = onDelete,
        onClose = onClose,
    )
}

/** A download that failed: what happened, in the server's words, and the way to ask again. */
@Composable
private fun AttachmentFailed(load: AttachmentLoad.Failed, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = Kit.spacing.lg).testTag("attachment:viewer-failed"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
    ) {
        Text(
            text = if (load.workerUnavailable) strings.attachmentWorkerUnavailable else strings.attachmentLoadFailed,
            variant = TextVariant.Small,
            color = Tone.Warn.textColor(),
            textAlign = TextAlign.Center,
        )
        Text(text = load.message, variant = TextVariant.Muted, textAlign = TextAlign.Center)
        Button(
            text = strings.retry,
            onClick = onRetry,
            variant = ButtonVariant.Outline,
            size = ButtonSize.Sm,
            modifier = Modifier.testTag("attachment:retry"),
        )
    }
}

/** The size the way a person says it, or null while a worker file's size is not known yet. */
private fun sizeLabel(attachment: AttachmentDto): String? = attachment.knownSizeBytes?.let(::formatBytes)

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
