package com.example.app.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.ExternalLink
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Share
import com.composables.icons.lucide.Trash2
import com.composables.icons.lucide.X
import com.example.app.data.AttachmentDto
import com.example.app.i18n.strings
import com.example.app.platform.LocalMediaFile
import com.example.app.platform.MediaFiles
import com.example.app.platform.SystemBarsHidden
import com.example.app.platform.VideoPlayer
import com.example.app.platform.rememberMediaFiles
import cx.m42.superizer.kit.Button
import cx.m42.superizer.kit.ButtonSize
import cx.m42.superizer.kit.ButtonVariant
import cx.m42.superizer.kit.IconButton
import cx.m42.superizer.kit.Kit
import cx.m42.superizer.kit.KitTheme
import cx.m42.superizer.kit.Modal
import cx.m42.superizer.kit.Spinner
import cx.m42.superizer.kit.Text
import cx.m42.superizer.kit.TextVariant
import cx.m42.superizer.kit.Tone
import cx.m42.superizer.kit.textColor
import cx.m42.superizer.kit.textStyles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** The most of a text file printed on screen; the rest is one «Открыть в приложении» away. */
private const val TEXT_PREVIEW_BYTES = 512 * 1024

/**
 * The full-screen look at a task's files — the gallery a phone has taught everybody to expect:
 * black backdrop, the file edge to edge, a swipe to the next file of the same strip, two fingers
 * (or a double tap) to zoom a picture or a PDF, a pull down to close a picture, a tap to hide the
 * bars (and, on Android, the system's own bars with them). Turning the phone turns the file with
 * it: nothing here pins an orientation, and a video fills the landscape screen.
 *
 * What is drawn depends on the file:
 * - a picture — zoomable ([ZoomableImage]);
 * - a PDF — its pages, zoomable as a column ([PdfPagesView]), drawn by the platform's renderer;
 * - a video or a recording — the platform's own player ([VideoPlayer]), started only on the page
 *   actually on screen, so swiping past a video never plays it;
 * - text (logs, JSON, source) — printed, selectable;
 * - anything else — a line saying so and «Открыть в приложении», which hands the file to the
 *   platform's own viewer ([MediaFiles.open] — Quick Look on iOS reads office documents, archives
 *   and more; Android offers whatever app the person installed for the type).
 *
 * «Открыть в приложении» and «Поделиться» are in the top bar for every file, because the viewer here
 * is never the only way to look at one. «Удалить» acts at once, since the reader is looking straight
 * at what they delete — this screen is the question.
 *
 * A file that lives on a worker may take half a minute to arrive, so its loading state says so, and
 * a worker that is offline is the server's message with a retry, never a broken picture.
 *
 * Tags: `attachment:viewer`, per page `attachment:viewer-image` / `-pdf` / `-video` / `-text` /
 * `-unviewable` / `-loading` / `-worker-loading` / `-failed`; `attachment:retry`,
 * `attachment:open`, `attachment:share`, `attachment:delete`, `attachment:close`,
 * `attachment:position`.
 */
@Composable
fun AttachmentViewer(
    attachments: List<AttachmentDto>,
    initial: AttachmentDto,
    loader: AttachmentLoader,
    busy: Boolean = false,
    onDelete: ((AttachmentDto) -> Unit)? = null,
    onClose: () -> Unit,
) {
    val files = attachments.ifEmpty { listOf(initial) }
    ViewerFrame(
        files = files,
        initialPage = files.indexOfFirst { it.id == initial.id }.coerceAtLeast(0),
        loadOf = loader::state,
        onShown = loader::request,
        onRetry = loader::retry,
        busy = busy,
        onDelete = onDelete,
        onClose = onClose,
    )
}

/** One file, bound to a screen's [AttachmentLoader]. */
@Composable
fun AttachmentViewer(
    attachment: AttachmentDto,
    loader: AttachmentLoader,
    busy: Boolean = false,
    onDelete: (() -> Unit)? = null,
    onClose: () -> Unit,
) {
    AttachmentViewer(
        attachments = listOf(attachment),
        initial = attachment,
        loader = loader,
        busy = busy,
        onDelete = onDelete?.let { delete -> { _: AttachmentDto -> delete() } },
        onClose = onClose,
    )
}

/** One file in a state given from outside — what previews and tests draw. */
@Composable
fun AttachmentViewer(
    attachment: AttachmentDto,
    load: AttachmentLoad,
    busy: Boolean,
    onRetry: () -> Unit,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    ViewerFrame(
        files = listOf(attachment),
        initialPage = 0,
        loadOf = { load },
        onShown = {},
        onRetry = { onRetry() },
        busy = busy,
        onDelete = onDelete?.let { delete -> { _: AttachmentDto -> delete() } },
        onClose = onClose,
    )
}

@Composable
private fun ViewerFrame(
    files: List<AttachmentDto>,
    initialPage: Int,
    loadOf: (AttachmentDto) -> AttachmentLoad,
    onShown: (AttachmentDto) -> Unit,
    onRetry: (AttachmentDto) -> Unit,
    busy: Boolean,
    onDelete: ((AttachmentDto) -> Unit)?,
    onClose: () -> Unit,
) {
    val media = rememberMediaFiles()
    val pager = rememberPagerState(initialPage = initialPage) { files.size }
    // Plain map: created for the current page right here, before the page reads it, so the frame
    // observes the same state object the page zooms.
    val zooms = remember { mutableMapOf<String, ZoomState>() }
    val staged = remember { mutableStateMapOf<String, LocalMediaFile>() }
    var chrome by remember { mutableStateOf(true) }

    val current = files[pager.currentPage.coerceIn(0, files.lastIndex)]
    val currentZoom = zooms.getOrPut(current.id) { ZoomState() }

    // A page left behind returns to 1× — coming back to it is a new look, as in every gallery.
    LaunchedEffect(pager.settledPage) {
        val settled = files.getOrNull(pager.settledPage)?.id
        zooms.forEach { (id, zoom) -> if (id != settled) zoom.reset() }
    }
    SystemBarsHidden(hidden = !chrome)

    Modal(onDismiss = onClose) { entered ->
        KitTheme(dark = true) {
            val pull = (abs(currentZoom.dismissDrag) / 600f).coerceIn(0f, 0.7f)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = entered }
                    .background(Color.Black.copy(alpha = 1f - pull))
                    .testTag("attachment:viewer"),
            ) {
                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    key = { index -> files[index].id },
                    userScrollEnabled = !currentZoom.zoomed && currentZoom.dismissDrag == 0f,
                    pageSpacing = 16.dp,
                ) { index ->
                    val file = files[index]
                    val zoom = zooms.getOrPut(file.id) { ZoomState() }
                    val load = loadOf(file)
                    LaunchedEffect(file.id) { onShown(file) }
                    val bytes = (load as? AttachmentLoad.Loaded)?.bytes
                    // The player, the PDF renderer, «Открыть» and «Поделиться» all need a file; staged
                    // as soon as the bytes are here, so none of those buttons first spends a second
                    // writing and reads as a button that did nothing.
                    LaunchedEffect(file.id, bytes) {
                        if (bytes != null && staged[file.id] == null) {
                            media.stage(file.id, file.fileName, file.mimeType, bytes)?.let { staged[file.id] = it }
                        }
                    }
                    ViewerPage(
                        file = file,
                        load = load,
                        onScreen = pager.settledPage == index,
                        zoom = zoom,
                        staged = staged[file.id],
                        media = media,
                        onTap = { chrome = !chrome },
                        onDismiss = onClose,
                        onRetry = { onRetry(file) },
                    )
                }

                AnimatedVisibility(
                    visible = chrome,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.align(Alignment.TopCenter),
                ) {
                    ViewerTopBar(
                        file = current,
                        position = if (files.size > 1) strings.attachmentPosition(pager.currentPage + 1, files.size) else null,
                        staged = staged[current.id],
                        media = media,
                        busy = busy,
                        onDelete = onDelete?.let { delete -> { delete(current) } },
                        onClose = onClose,
                    )
                }
            }
        }
    }
}

@Composable
private fun ViewerTopBar(
    file: AttachmentDto,
    position: String?,
    staged: LocalMediaFile?,
    media: MediaFiles,
    busy: Boolean,
    onDelete: (() -> Unit)?,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .padding(horizontal = Kit.spacing.xs, vertical = Kit.spacing.xs)
            // Taps on the bar's empty space must not reach the page under it and hide the bar.
            .pointerInput(Unit) { detectTapGestures { } },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Kit.spacing.xs),
    ) {
        IconButton(
            icon = Lucide.X,
            contentDescription = strings.close,
            onClick = onClose,
            modifier = Modifier.testTag("attachment:close"),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(text = file.fileName, variant = TextVariant.Small, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val details = listOfNotNull(position, sizeLabel(file)).joinToString(" · ")
            if (details.isNotEmpty()) {
                Text(
                    text = details,
                    style = Kit.textStyles.caption,
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    modifier = Modifier.testTag("attachment:position"),
                )
            }
        }
        IconButton(
            icon = Lucide.ExternalLink,
            contentDescription = strings.attachmentOpenWith,
            onClick = { staged?.let(media::open) },
            modifier = Modifier.testTag("attachment:open"),
            enabled = staged != null,
        )
        IconButton(
            icon = Lucide.Share,
            contentDescription = strings.attachmentShare,
            onClick = { staged?.let(media::share) },
            modifier = Modifier.testTag("attachment:share"),
            enabled = staged != null,
        )
        if (onDelete != null) {
            if (busy) {
                Box(Modifier.padding(Kit.spacing.sm)) { Spinner(size = 18.dp) }
            } else {
                IconButton(
                    icon = Lucide.Trash2,
                    contentDescription = strings.attachmentDelete,
                    onClick = onDelete,
                    modifier = Modifier.testTag("attachment:delete"),
                )
            }
        }
    }
}

@Composable
private fun ViewerPage(
    file: AttachmentDto,
    load: AttachmentLoad,
    onScreen: Boolean,
    zoom: ZoomState,
    staged: LocalMediaFile?,
    media: MediaFiles,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
    onRetry: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        when (load) {
            is AttachmentLoad.Failed -> AttachmentFailed(load, onRetry)
            is AttachmentLoad.Loaded -> LoadedPage(file, load.bytes, onScreen, zoom, staged, media, onTap, onDismiss)
            else -> if (file.awaitsWorker) {
                // Half a minute of a spinner reads as a hang; naming the trip makes it a wait.
                Row(
                    modifier = Modifier.padding(Kit.spacing.lg).testTag("attachment:viewer-worker-loading"),
                    horizontalArrangement = Arrangement.spacedBy(Kit.spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spinner(size = 16.dp)
                    Text(text = strings.attachmentFromWorker, variant = TextVariant.Muted)
                }
            } else {
                Box(Modifier.testTag("attachment:viewer-loading")) { Spinner(size = 24.dp) }
            }
        }
    }
}

/** A picture's decode: still running, done, or not a picture this platform can draw. */
private sealed interface Decoded {
    data object Running : Decoded
    data object Failed : Decoded
    class Ready(val bitmap: ImageBitmap) : Decoded
}

@Composable
private fun LoadedPage(
    file: AttachmentDto,
    bytes: ByteArray,
    onScreen: Boolean,
    zoom: ZoomState,
    staged: LocalMediaFile?,
    media: MediaFiles,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    val unviewable: @Composable (String) -> Unit = { text -> Unviewable(text, staged, media) }
    when {
        file.isVideo || file.isAudio -> Box(Modifier.fillMaxSize().testTag("attachment:viewer-video"), contentAlignment = Alignment.Center) {
            // Only the page on screen holds a player: a neighbour composed mid-swipe must not start
            // playing, and leaving the page releases it.
            if (staged != null && onScreen) {
                VideoPlayer(staged, Modifier.fillMaxSize())
            } else {
                Box(Modifier.testTag("attachment:viewer-loading")) { Spinner(size = 24.dp) }
            }
        }
        file.isPdf -> if (staged != null) {
            PdfPagesView(file = staged, zoom = zoom, onTap = onTap, unreadable = { unviewable(strings.attachmentPdfUnreadable) })
        } else {
            Box(Modifier.testTag("attachment:viewer-loading")) { Spinner(size = 24.dp) }
        }
        file.isText -> TextPage(bytes)
        else -> {
            // Decoded off the main thread: a 12-megapixel photo takes long enough to stutter a swipe.
            // Anything that is not a known non-image is tried — a worker may serve a PNG untyped.
            val decoded by produceState<Decoded>(Decoded.Running, file.id, bytes) {
                value = withContext(Dispatchers.Default) {
                    runCatching { bytes.decodeToImageBitmap() }.getOrNull()?.let { Decoded.Ready(it) } ?: Decoded.Failed
                }
            }
            when (val image = decoded) {
                Decoded.Running -> Box(Modifier.testTag("attachment:viewer-loading")) { Spinner(size = 24.dp) }
                // A HEIC the platform cannot decode, a document, an archive: the platform's viewer.
                Decoded.Failed -> unviewable(strings.attachmentUnviewable)
                is Decoded.Ready -> ZoomableImage(
                    bitmap = image.bitmap,
                    contentDescription = file.fileName,
                    state = zoom,
                    onTap = onTap,
                    onDismiss = onDismiss,
                    modifier = Modifier.testTag("attachment:viewer-image"),
                )
            }
        }
    }
}

/** Plain text, printed as it is and selectable — a log or a JSON an agent left is read, not opened. */
@Composable
private fun TextPage(bytes: ByteArray) {
    val shown = minOf(bytes.size, TEXT_PREVIEW_BYTES)
    val text = remember(bytes) { bytes.copyOf(shown).decodeToString() }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(top = 56.dp)
            .verticalScroll(rememberScrollState())
            .padding(Kit.spacing.md)
            .testTag("attachment:viewer-text"),
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        // Long lines scroll sideways rather than wrap: a log or a diff is read column by column.
        SelectionContainer(Modifier.horizontalScroll(rememberScrollState())) {
            Text(text = text, style = Kit.textStyles.caption.copy(fontFamily = FontFamily.Monospace), color = Color.White)
        }
        if (shown < bytes.size) {
            Text(text = strings.attachmentTextTruncated(shown.toLong()), variant = TextVariant.Muted)
        }
    }
}

/**
 * A file the app does not draw itself still deserves an answer: what it is, and the way to look at
 * it with the platform's own viewer.
 */
@Composable
private fun Unviewable(text: String, staged: LocalMediaFile?, media: MediaFiles) {
    Column(
        modifier = Modifier.widthIn(max = 420.dp).padding(Kit.spacing.xl).testTag("attachment:viewer-unviewable"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Kit.spacing.md),
    ) {
        Text(text = text, variant = TextVariant.Muted, textAlign = TextAlign.Center)
        Button(
            text = strings.attachmentOpenWith,
            onClick = { staged?.let(media::open) },
            enabled = staged != null,
            leadingIcon = Lucide.ExternalLink,
            modifier = Modifier.testTag("attachment:open-unviewable"),
        )
    }
}

/** A download that failed: what happened, in the server's words, and the way to ask again. */
@Composable
private fun AttachmentFailed(load: AttachmentLoad.Failed, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.widthIn(max = 420.dp).padding(Kit.spacing.lg).testTag("attachment:viewer-failed"),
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
