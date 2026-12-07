package com.example.app.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import com.example.app.data.ApiException
import com.example.app.data.ApprovalDto
import com.example.app.data.ApprovalOptionDto
import com.example.app.data.AttachmentDto
import com.example.app.data.InboxItemDto
import com.example.app.i18n.strings
import cx.m42.superizer.kit.KitTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Files an agent produced on a worker: what the viewer says while the server fetches them, what it
 * says when the worker cannot help, and that a request's files show up above its options.
 */
@OptIn(ExperimentalTestApi::class)
class AttachmentViewerTest : RussianDecisionTest() {

    private val workerShot = AttachmentDto(
        id = "w1",
        fileName = "variant-a.png",
        mimeType = "image/png",
        sizeBytes = 0,
        source = "worker",
        available = false,
    )

    @Test
    fun `an old server's attachment and a worker file both parse, and only the worker size is unknown`() {
        val json = Json { ignoreUnknownKeys = true }
        val old = json.decodeFromString(AttachmentDto.serializer(), """{"id":"a","fileName":"x.png","sizeBytes":0}""")
        assertFalse(old.fromWorker)
        assertEquals(0L, old.knownSizeBytes)

        val worker = json.decodeFromString(
            AttachmentDto.serializer(),
            """{"id":"b","fileName":"demo.mp4","mimeType":"video/mp4","sizeBytes":0,"source":"worker","available":false}""",
        )
        assertTrue(worker.isVideo && worker.awaitsWorker)
        assertNull(worker.knownSizeBytes)

        val item = json.decodeFromString(InboxItemDto.serializer(), """{"id":"i","request":{"question":"?"}}""")
        assertEquals(emptyList(), item.request?.files)
    }

    @Test
    fun `a worker file still on its way says so instead of a skeleton`() = runComposeUiTest {
        setContent {
            KitTheme {
                AttachmentViewer(
                    attachment = workerShot,
                    load = AttachmentLoad.Loading,
                    busy = false,
                    onRetry = {},
                    onDelete = null,
                    onClose = {},
                )
            }
        }
        onNodeWithTag("attachment:viewer-worker-loading").assertExists()
        onNodeWithText(strings.attachmentFromWorker).assertExists()
        onNodeWithTag("attachment:share").assertIsNotEnabled()
        onNodeWithTag("attachment:delete").assertDoesNotExist()
    }

    @Test
    fun `a worker that is offline is the server's message and a retry`() = runComposeUiTest {
        var fails = true
        val gate = CompletableDeferred<Unit>()
        setContent {
            KitTheme {
                val loader = rememberAttachmentLoader("t1") {
                    if (fails) {
                        fails = false
                        throw ApiException(504, "Воркер worker-1 не в сети")
                    }
                    gate.await()
                    byteArrayOf(1, 2, 3)
                }
                AttachmentViewer(attachment = workerShot, loader = loader, onClose = {})
            }
        }
        waitForIdle()
        onNodeWithTag("attachment:viewer-failed").assertExists()
        onNodeWithText(strings.attachmentWorkerUnavailable).assertExists()
        onNodeWithText("Воркер worker-1 не в сети").assertExists()

        onNodeWithTag("attachment:retry").performClick()
        waitForIdle()
        onNodeWithTag("attachment:viewer-worker-loading").assertExists()
        gate.complete(Unit)
        waitForIdle()
        // Three bytes are no PNG: the file arrived, the app cannot draw it, and it can be shared.
        onNodeWithTag("attachment:viewer-unviewable").assertExists()
        waitUntil { runCatching { onNodeWithTag("attachment:share").assertIsEnabled() }.isSuccess }
    }

    @Test
    fun `a video opens on a play poster rather than as an unviewable file`() = runComposeUiTest {
        val video = AttachmentDto(id = "v1", fileName = "flow.mp4", mimeType = "video/mp4", sizeBytes = 3)
        setContent {
            KitTheme {
                AttachmentViewer(
                    attachment = video,
                    load = AttachmentLoad.Loaded(byteArrayOf(0, 0, 0)),
                    busy = false,
                    onRetry = {},
                    onDelete = {},
                    onClose = {},
                )
            }
        }
        waitUntil { runCatching { onNodeWithTag("attachment:viewer-video").assertExists() }.isSuccess }
        onNodeWithTag("media:play").assertExists()
        onNodeWithTag("attachment:viewer-unviewable").assertDoesNotExist()
        onNodeWithTag("attachment:delete").assertExists()
    }

    @Test
    fun `an agent's request shows its files above the options`() = runComposeUiTest {
        val asked = mutableListOf<String>()
        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(
                        id = "r1",
                        title = "Главная",
                        question = "Выбрать вариант цвета и стиля главной",
                        options = listOf(ApprovalOptionDto(key = "a", label = "А"), ApprovalOptionDto(key = "b", label = "Б")),
                    ),
                    busy = false,
                    files = listOf(
                        workerShot,
                        AttachmentDto(id = "w2", fileName = "walkthrough.webm", mimeType = "video/webm", source = "worker"),
                    ),
                    fetchFile = { file -> asked += file.id; byteArrayOf() },
                    onDecide = {},
                )
            }
        }
        onNodeWithTag("request:files").assertExists()
        onNodeWithTag("attachment:card-w1").assertExists()
        // A recording is a play glyph, never a download just to draw a card.
        onNodeWithTag("attachment:glyph-w2", useUnmergedTree = true).assertExists()
        waitForIdle()
        assertEquals(listOf("w1"), asked)

        onNodeWithTag("attachment:card-w2").performClick()
        waitForIdle()
        onNodeWithTag("attachment:close").assertExists()
        assertEquals(listOf("w1", "w2"), asked)
    }

    @Test
    fun `a request without files, or with nowhere to fetch them, draws no strip`() = runComposeUiTest {
        setContent {
            KitTheme {
                ApprovalDecisionSection(
                    approval = ApprovalDto(id = "r2", question = "?", options = listOf(ApprovalOptionDto(key = "a", label = "A"))),
                    busy = false,
                    files = listOf(workerShot),
                    fetchFile = null,
                    onDecide = {},
                )
            }
        }
        onNodeWithTag("request:question").assertTextEquals("?")
        onNodeWithTag("request:files").assertDoesNotExist()
    }

    @Test
    fun `the viewer opens on the tapped file of a strip and a swipe goes to the next one`() = runComposeUiTest {
        val files = listOf(
            AttachmentDto(id = "a", fileName = "a.log", mimeType = "text/plain", sizeBytes = 5),
            AttachmentDto(id = "b", fileName = "b.log", mimeType = "text/plain", sizeBytes = 5),
            AttachmentDto(id = "c", fileName = "c.log", mimeType = "text/plain", sizeBytes = 5),
        )
        setContent {
            KitTheme {
                val loader = rememberAttachmentLoader("t") { file -> "file ${file.id}".encodeToByteArray() }
                AttachmentViewer(attachments = files, initial = files[1], loader = loader, onClose = {})
            }
        }
        waitForIdle()
        onNodeWithText(strings.attachmentPosition(2, 3), substring = true).assertExists()
        onNodeWithText("file b").assertExists()

        onNodeWithTag("attachment:viewer").performTouchInput { swipeLeft() }
        waitForIdle()
        onNodeWithText(strings.attachmentPosition(3, 3), substring = true).assertExists()
        onNodeWithText("file c").assertExists()
    }

    @Test
    fun `a log is printed as text, cut for the screen when it is long`() = runComposeUiTest {
        val log = AttachmentDto(id = "l", fileName = "run.log", mimeType = "application/octet-stream", sizeBytes = 0)
        val long = ByteArray(600 * 1024) { 'x'.code.toByte() }
        setContent {
            KitTheme {
                AttachmentViewer(attachment = log, load = AttachmentLoad.Loaded(long), busy = false, onRetry = {}, onDelete = null, onClose = {})
            }
        }
        waitForIdle()
        onNodeWithTag("attachment:viewer-text").assertExists()
        onNodeWithText(strings.attachmentTextTruncated(512L * 1024)).assertExists()
    }

    @Test
    fun `a PDF with no renderer on this platform offers the system viewer`() = runComposeUiTest {
        val pdf = AttachmentDto(id = "p", fileName = "spec.pdf", mimeType = "application/pdf", sizeBytes = 4)
        setContent {
            KitTheme {
                AttachmentViewer(attachment = pdf, load = AttachmentLoad.Loaded("%PDF".encodeToByteArray()), busy = false, onRetry = {}, onDelete = null, onClose = {})
            }
        }
        waitUntil { runCatching { onNodeWithTag("attachment:viewer-unviewable").assertExists() }.isSuccess }
        onNodeWithText(strings.attachmentPdfUnreadable).assertExists()
        waitUntil { runCatching { onNodeWithTag("attachment:open-unviewable").assertIsEnabled() }.isSuccess }
        onNodeWithTag("attachment:open").assertIsEnabled()
    }

    @Test
    fun `a zoom keeps the point under the fingers and never leaves an empty edge`() {
        val zoom = ZoomState().apply {
            container = Size(1000f, 2000f)
            content = Size(1000f, 500f)
        }
        // Pinch ×2 at the right edge of the centre line: that point stays where it was.
        zoom.transform(2f, Offset(1000f, 1000f), Offset.Zero)
        assertEquals(2f, zoom.scale)
        assertEquals(-500f, zoom.offset.x)
        // The picture is 1000 tall at 2× in a 2000 box: no vertical room to move.
        zoom.transform(1f, Offset.Zero, Offset(-900f, 300f))
        assertEquals(-500f, zoom.offset.x)
        assertEquals(0f, zoom.offset.y)
        zoom.transform(100f, Offset(500f, 1000f), Offset.Zero)
        assertEquals(MAX_ZOOM, zoom.scale)
        zoom.reset()
        assertFalse(zoom.zoomed)
        assertEquals(Size(1000f, 500f), fittedSize(Size(4000f, 2000f), Size(1000f, 2000f)))
    }
}
