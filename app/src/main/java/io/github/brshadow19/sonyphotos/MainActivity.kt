package io.github.brshadow19.sonyphotos

import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import io.github.brshadow19.sonyphotos.nfc.SonyNfc
import io.github.brshadow19.sonyphotos.ui.AppTheme
import io.github.brshadow19.sonyphotos.ui.MainScreen
import io.github.brshadow19.sonyphotos.ui.MainViewModel

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var nfc: NfcAdapter? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfc = NfcAdapter.getDefaultAdapter(this)
        vm.setNfcAvailable(nfc?.isEnabled == true)
        setContent { AppTheme { MainScreen(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.setNfcAvailable(nfc?.isEnabled == true)
        // Reader mode makes this app take every tag tap while it's on screen, so
        // the tag's Android Application Record can't launch Sony's app instead.
        // The a6400 tag is FeliCa (NFC-F); NFC-A is there in case other bodies differ.
        nfc?.enableReaderMode(
            this,
            ::onTag,
            NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS,
            null,
        )
    }

    override fun onPause() {
        nfc?.disableReaderMode(this)
        super.onPause()
    }

    /** Runs on a binder thread. */
    private fun onTag(tag: Tag) {
        val ndef = Ndef.get(tag)
        val record = ndef?.cachedNdefMessage?.records?.firstOrNull {
            it.tnf == NdefRecord.TNF_MIME_MEDIA && String(it.type, Charsets.US_ASCII) == SonyNfc.MIME_TYPE
        }
        val creds = record?.payload?.let(SonyNfc::parse)
        if (creds == null) {
            runOnUiThread { vm.onUnknownTag() }
            return
        }
        runOnUiThread { vm.onNfcTagHeld() }
        // Don't connect while the phone is still on the tag. Connecting pops
        // Android's Wi-Fi dialog, which pauses this activity and ends reader
        // mode. If the tag is still in range, Android then reads it again
        // itself and follows its AAR to Sony's app or the Play Store.
        Thread {
            waitForTagRemoval(ndef)
            runOnUiThread { vm.onNfcCredentials(creds.ssid, creds.password) }
        }.start()
    }

    /** Blocks until [ndef] leaves the field, or a timeout passes. */
    private fun waitForTagRemoval(ndef: Ndef, timeoutMs: Long = 15_000) {
        val deadline = System.currentTimeMillis() + timeoutMs
        try {
            ndef.connect()
            while (System.currentTimeMillis() < deadline) {
                Thread.sleep(200)
                ndef.ndefMessage // throws once the tag is gone
            }
        } catch (_: Exception) {
            // TagLostException / IOException: tag removed.
        } finally {
            runCatching { ndef.close() }
        }
    }
}
