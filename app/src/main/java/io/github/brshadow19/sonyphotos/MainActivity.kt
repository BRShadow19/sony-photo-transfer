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
        val message = Ndef.get(tag)?.cachedNdefMessage
        val record = message?.records?.firstOrNull {
            it.tnf == NdefRecord.TNF_MIME_MEDIA && String(it.type, Charsets.US_ASCII) == SonyNfc.MIME_TYPE
        }
        val creds = record?.payload?.let(SonyNfc::parse)
        runOnUiThread {
            if (creds != null) vm.onNfcCredentials(creds.ssid, creds.password)
            else vm.onUnknownTag()
        }
    }
}
