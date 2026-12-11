package io.github.brshadow19.sonyphotos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Replies captured from a real a6400 (firmware as of 2026-12) in "Select on Smartphone" mode. */
class RealCameraFixturesTest {
    private fun res(name: String) =
        javaClass.getResource("/a6400/$name")!!.readText()

    @Test fun photoRootHasOneDateContainer() {
        val r = DidlParser.parseBrowseResponse(res("browse-photoroot.xml"))
        assertEquals(1, r.containers.size)
        assertEquals("Date", r.containers[0].title)
        assertTrue(r.photos.isEmpty())
    }

    @Test fun rawOnlyItemsUseLargeJpeg() {
        val r = DidlParser.parseBrowseResponse(res("browse-items-raw.xml"))
        assertTrue(r.photos.isNotEmpty())
        val p = r.photos[0]
        assertEquals("DSC00001.JPG", p.fileName)
        assertEquals("2026-12-01T20:52:37", p.date)
        assertFalse(p.isOriginal)
        assertTrue(p.downloadUrl.startsWith("http://192.168.122.1:60151/LRG_DSC00001.ARW?"))
        assertTrue(p.thumbnailUrl!!.startsWith("http://192.168.122.1:60151/TN_DSC00001.ARW?"))
    }

    @Test fun deviceDescriptionName() {
        assertEquals("SonyDigitalMediaServer", DidlParser.parseDeviceName(res("DmsDescPush.xml")))
    }
}
