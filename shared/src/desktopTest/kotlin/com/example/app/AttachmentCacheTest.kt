package com.example.app

import com.example.app.data.AttachmentCache
import com.example.app.data.AttachmentPrefetch
import com.example.app.data.PrefetchFile
import kotlinx.coroutines.runBlocking
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The retention rules of the prefetch cache: viewed → 1 day, unviewed → 7 days, caps drop the oldest. */
class AttachmentCacheTest {
    private val day = 24L * 3600 * 1000

    @BeforeTest @AfterTest fun reset() = AttachmentCache.clear()

    @Test fun roundTripsBytesAcrossChunks() {
        val bytes = ByteArray(1_300_000) { (it % 251).toByte() }
        assertTrue(AttachmentCache.put("t", "a", bytes, at = 0))
        assertContentEquals(bytes, AttachmentCache.get("a", at = 1))
    }

    @Test fun refusesAFileOverThePerFileLimit() {
        assertFalse(AttachmentCache.put("t", "big", ByteArray((AttachmentCache.MAX_FILE_BYTES + 1).toInt()), at = 0))
        assertFalse(AttachmentCache.has("big"))
    }

    @Test fun droppsViewedAfterADayAndUnviewedAfterAWeek() {
        AttachmentCache.put("t", "viewed", byteArrayOf(1), at = 0)
        AttachmentCache.put("t", "unviewed", byteArrayOf(2), at = 0)
        AttachmentCache.get("viewed", at = 1000)
        AttachmentCache.sweep(at = 1000 + day - 1)
        assertTrue(AttachmentCache.has("viewed"))
        AttachmentCache.sweep(at = 1000 + day + 1)
        assertFalse(AttachmentCache.has("viewed"))
        assertTrue(AttachmentCache.has("unviewed"))
        AttachmentCache.sweep(at = 7 * day + 1)
        assertFalse(AttachmentCache.has("unviewed"))
        assertNull(AttachmentCache.get("unviewed"))
    }

    @Test fun keepsAtMostAHundredFilesDroppingTheOldest() {
        for (i in 0 until AttachmentCache.MAX_FILES + 5) AttachmentCache.put("t", "f$i", byteArrayOf(1), at = i.toLong())
        assertEquals(AttachmentCache.MAX_FILES, AttachmentCache.entries().size)
        assertFalse(AttachmentCache.has("f0"))
        assertTrue(AttachmentCache.has("f104"))
    }

    @Test fun prefetchSkipsKnownAndOversizedAndSurvivesFailures() = runBlocking {
        AttachmentCache.put("t", "have", byteArrayOf(9), at = 0)
        val asked = mutableListOf<String>()
        val fetched = AttachmentPrefetch.run(
            "t",
            listOf(
                PrefetchFile("have", 1), PrefetchFile("huge", AttachmentCache.MAX_FILE_BYTES + 1),
                PrefetchFile("boom", 1), PrefetchFile("ok", 1),
            ),
        ) { _, id -> asked += id; if (id == "boom") error("net") else byteArrayOf(1, 2) }
        assertEquals(1, fetched)
        assertEquals(listOf("boom", "ok"), asked)
        assertTrue(AttachmentCache.has("ok"))
    }

    @Test fun parsesTheServersFilesField() {
        val files = AttachmentPrefetch.parseFiles("""[{"id":"a","size":10,"sha256":null,"mime":"image/png"}]""")
        assertEquals(listOf(PrefetchFile("a", 10, null, "image/png")), files)
        assertEquals(emptyList(), AttachmentPrefetch.parseFiles("nonsense"))
    }
}
