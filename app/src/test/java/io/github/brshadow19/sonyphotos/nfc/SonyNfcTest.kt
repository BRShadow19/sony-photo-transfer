package io.github.brshadow19.sonyphotos.nfc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SonyNfcTest {
    // Made-up credentials in the same shape as a real a6400 tag.
    private val ssid = "DIRECT-AB12:ILCE-6400"
    private val pass = "Xy7pQr2Z"

    /** Layout per timelapse-sony: 8 header bytes, len+SSID, 3 bytes, len+password. */
    private fun structured(): ByteArray =
        ByteArray(8) { 0x01 } +
            byteArrayOf(ssid.length.toByte()) + ssid.toByteArray() +
            byteArrayOf(0x00, 0x10, 0x02) +
            byteArrayOf(pass.length.toByte()) + pass.toByteArray() +
            byteArrayOf(0x00, 0x00)

    @Test fun parsesStructuredPayload() {
        assertEquals(SonyNfc.Credentials(ssid, pass), SonyNfc.parse(structured()))
    }

    @Test fun fallsBackToTextScanWhenOffsetsDiffer() {
        val p = byteArrayOf(0x00, 0x05) + byteArrayOf(ssid.length.toByte()) + ssid.toByteArray() +
            byteArrayOf(0x00, 0x08) + pass.toByteArray()
        assertEquals(SonyNfc.Credentials(ssid, pass), SonyNfc.parse(p))
    }

    @Test fun rejectsUnrelatedPayload() {
        assertNull(SonyNfc.parse("hello world".toByteArray()))
    }
}
