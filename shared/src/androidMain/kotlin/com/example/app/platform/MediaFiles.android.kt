package com.example.app.platform

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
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
}

/**
 * The platform `VideoView` with its stock controls, started as soon as it is prepared. No player
 * library: the app plays the screen recordings an agent produced, and the framework's player reads
 * every container those come in (mp4, webm) without one.
 */
@Composable
actual fun VideoPlayer(file: LocalMediaFile, modifier: Modifier) = key(file.location) {
    AndroidView(
        modifier = modifier.fillMaxWidth().height(320.dp).testTag("media:video"),
        factory = { context ->
            VideoView(context).apply {
                val controller = MediaController(context)
                controller.setAnchorView(this)
                setMediaController(controller)
                setOnPreparedListener { player ->
                    player.isLooping = false
                    start()
                    controller.show()
                }
                setVideoPath(file.location)
            }
        },
        onRelease = { view -> view.stopPlayback() },
    )
}

private const val CACHE_DIR = "attachments"

/** Spelled the same in `AndroidManifest.xml`, after `${applicationId}`. */
private const val AUTHORITY_SUFFIX = ".agentiz.files"
