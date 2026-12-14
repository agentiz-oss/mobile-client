package com.example.app

import com.example.app.data.AttachmentCache
import com.example.app.data.AttachmentDto
import com.example.app.data.DownloadCenter
import com.example.app.data.DownloadState
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The «Скачать» queue: one at a time, progress visible, failures kept, the platform told when it is busy. */
class DownloadCenterTest {
    private fun file(id: String, size: Long = 3) = AttachmentDto(id = id, fileName = "$id.bin", sizeBytes = size)
    private val originalFetch = DownloadCenter.fetch

    @BeforeTest @AfterTest fun reset() {
        DownloadCenter.cancelAll()
        DownloadCenter.clearFinished()
        DownloadCenter.keepAlive = {}
        DownloadCenter.fetch = originalFetch
        AttachmentCache.clear()
    }

    private suspend fun idle() = withTimeout(5_000) { while (DownloadCenter.active > 0) delay(10) }

    @Test fun fetchesQueuedFilesIntoTheCacheAndTellsThePlatform() = runBlocking {
        val alive = mutableListOf<Boolean>()
        DownloadCenter.keepAlive = { alive += it }
        DownloadCenter.fetch = { _, progress -> progress(1, 3); progress(3, 3); byteArrayOf(1, 2, 3) }
        DownloadCenter.enqueue("t", listOf(file("a"), file("b")))
        idle(); delay(100)
        assertTrue(AttachmentCache.has("a") && AttachmentCache.has("b"))
        assertEquals(listOf(DownloadState.DONE, DownloadState.DONE), DownloadCenter.jobs.value.map { it.state })
        assertEquals(listOf(true, false), alive)
    }

    @Test fun keepsAFailureAndRetriesIt() = runBlocking {
        var fail = true
        DownloadCenter.fetch = { _, _ -> if (fail) error("net") else byteArrayOf(9) }
        DownloadCenter.enqueue("t", listOf(file("a")))
        idle()
        assertEquals(DownloadState.FAILED, DownloadCenter.job("a")?.state)
        fail = false
        DownloadCenter.enqueue("t", listOf(file("a")))
        idle(); delay(100)
        assertEquals(DownloadState.DONE, DownloadCenter.job("a")?.state)
    }

    @Test fun skipsWhatIsAlreadyOnTheDevice() = runBlocking {
        AttachmentCache.put("t", "a", byteArrayOf(1))
        var calls = 0
        DownloadCenter.fetch = { _, _ -> calls++; byteArrayOf(1) }
        DownloadCenter.enqueue("t", listOf(file("a")))
        delay(100)
        assertEquals(0, calls)
        assertEquals(null, DownloadCenter.job("a"))
    }

    @Test fun anOversizedFileFailsInsteadOfBeingCached() = runBlocking {
        DownloadCenter.fetch = { _, _ -> ByteArray((AttachmentCache.MAX_FILE_BYTES + 1).toInt()) }
        DownloadCenter.enqueue("t", listOf(file("big")))
        idle()
        assertEquals(DownloadState.FAILED, DownloadCenter.job("big")?.state)
        assertTrue(!AttachmentCache.has("big"))
    }
}
