package com.example.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser

/**
 * The workstation build: files in the JVM's temp directory, "share" is a save dialog (a desktop has
 * no share sheet worth the name), and a video opens in the operating system's own player. Both
 * dialogs and `Desktop.open` block, hence the jump off the UI thread.
 */
@Composable
actual fun rememberMediaFiles(): MediaFiles {
    val scope = rememberCoroutineScope()
    return remember(scope) { DesktopMediaFiles(scope) }
}

private class DesktopMediaFiles(private val scope: CoroutineScope) : MediaFiles {

    override suspend fun stage(key: String, fileName: String, mimeType: String?, bytes: ByteArray): LocalMediaFile? =
        withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(File(System.getProperty("java.io.tmpdir"), "agentiz-attachments"), safeFileName(key, "attachment"))
                dir.mkdirs()
                val file = File(dir, safeFileName(fileName))
                if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
                LocalMediaFile(location = file.absolutePath, fileName = fileName, mimeType = mimeType)
            }.getOrNull()
        }

    override fun share(file: LocalMediaFile) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val chooser = JFileChooser().apply { selectedFile = File(safeFileName(file.fileName)) }
                if (chooser.showSaveDialog(null) == JFileChooser.APPROVE_OPTION) {
                    Files.copy(File(file.location).toPath(), chooser.selectedFile.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
            }
        }
    }

    override fun open(file: LocalMediaFile) {
        scope.launch(Dispatchers.IO) {
            runCatching { if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(File(file.location)) }
        }
    }
}

/** No PDF renderer in the JVM: the viewer offers the operating system's reader instead. */
actual suspend fun openPdf(file: LocalMediaFile): PdfPages? = null

@Composable
actual fun SystemBarsHidden(hidden: Boolean) = Unit

@Composable
actual fun VideoPlayer(file: LocalMediaFile, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    VideoPoster(
        onPlay = {
            scope.launch(Dispatchers.IO) {
                runCatching {
                    if (Desktop.isDesktopSupported()) Desktop.getDesktop().open(File(file.location))
                }
            }
        },
        modifier = modifier,
    )
}
