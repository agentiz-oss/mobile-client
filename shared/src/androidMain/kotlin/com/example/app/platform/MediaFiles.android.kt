package com.example.app.platform

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Files live in `cacheDir/attachments/<key>/<name>` — the directory `res/xml/agentiz_file_paths.xml`
 * exposes through the [FileProvider] declared in this module's manifest, and nothing else of the
 * app's storage. The cache is the system's to clear; a file it dropped is simply staged again the
 * next time a viewer opens it.
 */
@Composable
actual fun rememberMediaFiles(): MediaFiles {
    val context = LocalContext.current
    return remember(context) { AndroidMediaFiles(context) }
}

private class AndroidMediaFiles(private val context: Context) : MediaFiles {

    override suspend fun stage(key: String, fileName: String, mimeType: String?, bytes: ByteArray): LocalMediaFile? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(File(context.cacheDir, CACHE_DIR), safeFileName(key, "attachment")).apply { mkdirs() }
                val file = File(dir, safeFileName(fileName))
                if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
                LocalMediaFile(location = file.absolutePath, fileName = fileName, mimeType = mimeType)
            }.getOrNull()
        }

    override fun share(file: LocalMediaFile) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, File(file.location))
        }.getOrNull() ?: return
        val send = Intent(Intent.ACTION_SEND).apply {
            type = file.mimeType ?: "application/octet-stream"
            putExtra(Intent.EXTRA_STREAM, uri)
            // The ClipData is what carries the read grant through the chooser to the target app on
            // Android 10+; EXTRA_STREAM alone leaves some receivers without permission to read.
            clipData = ClipData.newRawUri(file.fileName, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(send, null).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            // Nothing on the device can receive a file: there is no better answer than none.
        }
    }

    override fun open(file: LocalMediaFile) {
        val uri = runCatching {
            FileProvider.getUriForFile(context, context.packageName + AUTHORITY_SUFFIX, File(file.location))
        }.getOrNull() ?: return
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, file.mimeType ?: "application/octet-stream")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // A chooser rather than the default handler: "open with" is a question the person answers
        // per file, and a type nobody registered for still gets a sheet saying so instead of nothing.
        val chooser = Intent.createChooser(view, null).apply {
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(chooser)
        } catch (_: ActivityNotFoundException) {
            // No viewer for this type on the device; «Поделиться» is still there.
        }
    }
}

/**
 * The framework's `PdfRenderer`: no library, every Android the app supports has it. It allows one
 * open page at a time and is not thread-safe, so every touch of it holds [lock] — a page rendered
 * on the IO pool must not race the next one, nor [close] from the main thread.
 */
actual suspend fun openPdf(file: LocalMediaFile): PdfPages? = withContext(Dispatchers.IO) {
    runCatching {
        val descriptor = ParcelFileDescriptor.open(File(file.location), ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = try {
            PdfRenderer(descriptor)
        } catch (e: Throwable) {
            descriptor.close()
            throw e
        }
        val ratios = (0 until renderer.pageCount).map { index ->
            renderer.openPage(index).use { page -> page.width.toFloat() / page.height.coerceAtLeast(1) }
        }
        AndroidPdfPages(renderer, descriptor, ratios)
    }.getOrNull()
}

private class AndroidPdfPages(
    private val renderer: PdfRenderer,
    private val descriptor: ParcelFileDescriptor,
    private val ratios: List<Float>,
) : PdfPages {
    private val lock = Any()
    private var closed = false

    override val pageCount: Int get() = ratios.size

    override fun aspectRatio(index: Int): Float = ratios.getOrElse(index) { 1f / 1.414f }

    override suspend fun render(index: Int, widthPx: Int): ImageBitmap? = withContext(Dispatchers.IO) {
        synchronized(lock) {
            if (closed || index !in ratios.indices) return@synchronized null
            runCatching {
                renderer.openPage(index).use { page ->
                    val width = widthPx.coerceIn(1, MAX_PDF_PAGE_PX)
                    val height = (width / aspectRatio(index)).toInt().coerceIn(1, MAX_PDF_PAGE_PX * 2)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    // A page is drawn over transparency; most PDFs assume paper under them.
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.asImageBitmap()
                }
            }.getOrNull()
        }
    }

    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            runCatching { renderer.close() }
            runCatching { descriptor.close() }
        }
    }
}

/**
 * Immersive mode on the activity's window: the viewer is a popup over it, and the bars belong to
 * the activity. Swiping from an edge shows them transiently, as in the platform's own gallery.
 */
@Composable
actual fun SystemBarsHidden(hidden: Boolean) {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }
    DisposableEffect(window, hidden) {
        val controller = window?.let { WindowCompat.getInsetsController(it, it.decorView) }
        if (controller != null && hidden) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
        onDispose { if (hidden) controller?.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * The platform `VideoView` with its stock controls, started as soon as it is prepared. No player
 * library: the app plays the screen recordings an agent produced, and the framework's player reads
 * every container those come in (mp4, webm) — and audio, which is how a voice note plays here.
 *
 * The view sits centred in a frame that fills [modifier]'s box: `VideoView` keeps the picture's
 * aspect only when it is allowed to choose its own size, so the frame gives it the room and the
 * gravity. A tap shows the controls again, as in the platform's own player.
 */
@Composable
actual fun VideoPlayer(file: LocalMediaFile, modifier: Modifier) = key(file.location) {
    AndroidView(
        modifier = modifier.fillMaxSize().testTag("media:video"),
        factory = { context ->
            val video = VideoView(context)
            val controller = MediaController(context)
            controller.setAnchorView(video)
            video.setMediaController(controller)
            video.setOnPreparedListener { player ->
                player.isLooping = false
                video.start()
                controller.show()
            }
            video.setVideoPath(file.location)
            FrameLayout(context).apply {
                addView(
                    video,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.CENTER,
                    ),
                )
            }
        },
        onRelease = { frame -> (frame.getChildAt(0) as? VideoView)?.stopPlayback() },
    )
}

private const val CACHE_DIR = "attachments"

/** The widest page bitmap drawn: a 2048 px page is sharp at 2× zoom and ~17 MB, not ~70. */
private const val MAX_PDF_PAGE_PX = 2048

/** Spelled the same in `AndroidManifest.xml`, after `${applicationId}`. */
private const val AUTHORITY_SUFFIX = ".agentiz.files"
