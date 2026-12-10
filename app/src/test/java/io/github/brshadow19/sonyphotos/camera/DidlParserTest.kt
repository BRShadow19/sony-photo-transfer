package io.github.brshadow19.sonyphotos.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DidlParserTest {
    private val base = "http://192.168.122.1:60151"

    @Test fun picksOriginalThumbAndPreview() {
        val xml = Fixtures.browse(Fixtures.jpegItem(base, "DSC01234.JPG", "2026-12-01T10:15:00", 9_876_543), 1, 1)
        val r = DidlParser.parseBrowseResponse(xml)
        val p = r.photos.single()
        assertEquals("DSC01234.JPG", p.fileName)
        assertEquals("$base/ORG/DSC01234.JPG", p.downloadUrl)
        assertEquals(9_876_543L, p.downloadSize)
        assertEquals("$base/TN/DSC01234.JPG", p.thumbnailUrl)
        assertEquals("$base/LRG/DSC01234.JPG", p.previewUrl)
        assertEquals("2026-12-01T10:15:00", p.date)
        assertTrue(p.isOriginal)
    }

    @Test fun rawOnlyFallsBackToLargeJpegAndRenames() {
        val r = DidlParser.parseBrowseResponse(Fixtures.browse(Fixtures.rawOnlyItem(base, "DSC00042.ARW"), 1, 1))
        val p = r.photos.single()
        assertFalse(p.isOriginal)
        assertEquals("$base/LRG/DSC00042.ARW", p.downloadUrl)
        assertEquals("DSC00042.JPG", p.fileName)
    }

    @Test fun skipsVideosAndReadsContainersAndCounts() {
        val inner = Fixtures.container("D_2026-12-01", "2026-12-01") + Fixtures.videoItem(base, "C0001.MP4")
        val r = DidlParser.parseBrowseResponse(Fixtures.browse(inner, 2, 7))
        assertEquals(listOf(CameraContainer("D_2026-12-01", "2026-12-01")), r.containers)
        assertTrue(r.photos.isEmpty())
        assertEquals(2, r.numberReturned)
        assertEquals(7, r.totalMatches)
    }

    @Test fun deviceName() {
        val xml = """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <friendlyName>ILCE-6400</friendlyName><modelName>SonyImagingDevice</modelName></device></root>"""
        assertEquals("ILCE-6400", DidlParser.parseDeviceName(xml))
    }
}
