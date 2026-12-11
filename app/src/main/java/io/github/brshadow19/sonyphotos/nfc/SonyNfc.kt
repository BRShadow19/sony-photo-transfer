package io.github.brshadow19.sonyphotos.nfc

/**
 * Reads the Wi-Fi credentials from the camera's NFC tag.
 *
 * The a6400's tag holds an NDEF MIME record of type `application/x-sony-pmm`
 * (plus an Android Application Record naming Sony's app). Its payload layout
 * isn't documented. What we know:
 *  - Brenden's tag dump shows "DIRECT-xxxx:ILCE-6400" followed by an
 *    8-character password.
 *  - timelapse-sony parses it as: SSID length byte at offset 8, the SSID,
 *    3 bytes, password length byte, the password.
 *    https://github.com/ThibaudM/timelapse-sony (NFCHandler.java)
 * We try that layout first and fall back to scanning the printable text.
 */
object SonyNfc {
    const val MIME_TYPE = "application/x-sony-pmm"

    data class Credentials(val ssid: String, val password: String)

    private val SSID = Regex("DIRECT-[A-Za-z0-9]{4}:[A-Za-z0-9-]+")
    private val TOKEN = Regex("[A-Za-z0-9]{8,63}")

    fun parse(payload: ByteArray): Credentials? = parseStructured(payload) ?: parseText(payload)

    private fun parseStructured(p: ByteArray): Credentials? {
        val ssidLenAt = 8
        if (p.size <= ssidLenAt) return null
        val ssidLen = p[ssidLenAt].toInt() and 0xff
        val ssidEnd = ssidLenAt + 1 + ssidLen
        if (ssidLen == 0 || ssidEnd > p.size) return null
        val ssid = String(p, ssidLenAt + 1, ssidLen, Charsets.US_ASCII)
        if (!ssid.startsWith("DIRECT-")) return null

        val passLenAt = ssidLenAt + ssidLen + 4
        if (passLenAt >= p.size) return null
        val passLen = p[passLenAt].toInt() and 0xff
        if (passLen !in 8..63 || passLenAt + 1 + passLen > p.size) return null
        val password = String(p, passLenAt + 1, passLen, Charsets.US_ASCII)
        if (!password.all { it.code in 0x21..0x7e }) return null
        return Credentials(ssid, password)
    }

    /** Fallback: non-printable bytes become spaces, so length bytes split the fields. */
    private fun parseText(p: ByteArray): Credentials? {
        val text = String(CharArray(p.size) { i ->
            val c = p[i].toInt() and 0xff
            if (c in 0x21..0x7e) c.toChar() else ' '
        })
        val ssidMatch = SSID.find(text) ?: return null
        val password = TOKEN.find(text, ssidMatch.range.last + 1)?.value ?: return null
        return Credentials(ssidMatch.value, password)
    }
}
