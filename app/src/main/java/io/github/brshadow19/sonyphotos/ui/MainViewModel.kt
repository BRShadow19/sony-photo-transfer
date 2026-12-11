package io.github.brshadow19.sonyphotos.ui

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.brshadow19.sonyphotos.camera.CameraClient
import io.github.brshadow19.sonyphotos.camera.CameraPhoto
import io.github.brshadow19.sonyphotos.camera.Diagnostics
import io.github.brshadow19.sonyphotos.net.CameraNetwork
import io.github.brshadow19.sonyphotos.storage.GallerySaver
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

sealed interface Connection {
    data object Disconnected : Connection
    data class Connecting(val step: String) : Connection
    data class Connected(val cameraName: String) : Connection
}

data class TransferProgress(val index: Int, val total: Int, val fileName: String, val fraction: Float)

data class UiState(
    val connection: Connection = Connection.Disconnected,
    val ssid: String = "",
    val password: String = "",
    val photos: List<CameraPhoto> = emptyList(),
    val loadingList: Boolean = false,
    val selected: Set<String> = emptySet(),
    val savedNames: Set<String> = emptySet(),
    val transfer: TransferProgress? = null,
    val message: String? = null,
    val diagnosticsRunning: Boolean = false,
    val nfcAvailable: Boolean = false,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("camera", Context.MODE_PRIVATE)
    private val network = CameraNetwork(app)
    private val saver = GallerySaver(app.contentResolver)

    // Sockets follow the process binding set in CameraNetwork, so a plain client works.
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private var client: CameraClient? = null
    private var cameraHost: String? = null
    private var transferJob: Job? = null

    private val _state = MutableStateFlow(
        UiState(
            ssid = prefs.getString("ssid", "").orEmpty(),
            password = prefs.getString("password", "").orEmpty(),
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    fun onSsidChange(v: String) = _state.update { it.copy(ssid = v) }
    fun onPasswordChange(v: String) = _state.update { it.copy(password = v) }
    fun dismissMessage() = _state.update { it.copy(message = null) }

    fun setNfcAvailable(available: Boolean) = _state.update { it.copy(nfcAvailable = available) }

    /** The camera's NFC tag was tapped: fill in its Wi-Fi details and connect. */
    fun onNfcTagHeld() {
        if (_state.value.connection !is Connection.Disconnected) return
        _state.update {
            it.copy(connection = Connection.Connecting("Got the camera's details. Move your phone away from the camera…"))
        }
    }

    fun onNfcCredentials(ssid: String, password: String) {
        val conn = _state.value.connection
        if (conn is Connection.Connected) return
        if (conn is Connection.Connecting && !conn.step.startsWith("Got the camera")) return
        _state.update { it.copy(ssid = ssid, password = password, connection = Connection.Disconnected) }
        connect(useCurrentWifi = false)
    }

    fun onUnknownTag() {
        if (_state.value.connection is Connection.Disconnected) {
            _state.update { it.copy(message = "That tag isn't a Sony camera tag") }
        }
    }

    /** [useCurrentWifi]: the phone already joined the camera in Wi-Fi settings. */
    fun connect(useCurrentWifi: Boolean) {
        if (_state.value.connection !is Connection.Disconnected) return
        val s = _state.value
        prefs.edit { putString("ssid", s.ssid.trim()); putString("password", s.password) }
        viewModelScope.launch {
            _state.update { it.copy(connection = Connection.Connecting("Joining camera Wi-Fi…"), message = null) }
            val link = if (useCurrentWifi) network.useCurrentWifi() else network.connect(s.ssid, s.password)
            if (link == null) {
                fail("Couldn't join the camera's Wi-Fi. Is the camera in Send to Smartphone mode?")
                return@launch
            }
            _state.update { it.copy(connection = Connection.Connecting("Talking to camera at ${link.cameraHost}…")) }
            val c = CameraClient(http, link.cameraHost)
            runCatching { c.deviceName() }.getOrElse {
                fail("Joined Wi-Fi but the camera didn't answer: ${it.message}")
                return@launch
            }
            // The DLNA friendlyName is a generic "SonyDigitalMediaServer"; the
            // SSID ("DIRECT-xxxx:ILCE-6400") carries the model.
            val name = s.ssid.substringAfter(':', "").ifBlank { null }
            client = c
            cameraHost = link.cameraHost
            c.transferStart()
            _state.update { it.copy(connection = Connection.Connected(name ?: "Sony camera")) }
            refresh()
        }
    }

    fun refresh() {
        val c = client ?: return
        viewModelScope.launch {
            _state.update { it.copy(loadingList = true) }
            val photos = runCatching { c.listPhotos() }
            val saved = runCatching { saver.savedNames() }.getOrDefault(emptySet())
            _state.update { st ->
                photos.fold(
                    onSuccess = { list ->
                        st.copy(
                            photos = list,
                            savedNames = saved,
                            loadingList = false,
                            selected = st.selected.intersect(list.map { it.id }.toSet()),
                        )
                    },
                    onFailure = { st.copy(loadingList = false, message = "Couldn't list photos: ${it.message}") },
                )
            }
        }
    }

    fun toggle(photo: CameraPhoto) = _state.update { st ->
        if (st.transfer != null) return@update st
        st.copy(selected = if (photo.id in st.selected) st.selected - photo.id else st.selected + photo.id)
    }

    fun clearSelection() = _state.update { it.copy(selected = emptySet()) }

    fun saveSelected() {
        val c = client ?: return
        if (transferJob?.isActive == true) return
        val todo = _state.value.photos.filter { it.id in _state.value.selected }
        if (todo.isEmpty()) return
        transferJob = viewModelScope.launch {
            var ok = 0
            val failures = mutableListOf<String>()
            todo.forEachIndexed { i, photo ->
                _state.update { it.copy(transfer = TransferProgress(i + 1, todo.size, photo.fileName, 0f)) }
                runCatching {
                    saver.save(photo, c) { written, total ->
                        val f = if (total > 0) written.toFloat() / total else 0f
                        _state.update { it.copy(transfer = it.transfer?.copy(fraction = f)) }
                    }
                }.onSuccess {
                    ok++
                    _state.update { it.copy(selected = it.selected - photo.id, savedNames = it.savedNames + photo.fileName) }
                }.onFailure { failures += "${photo.fileName}: ${it.message}" }
            }
            val msg = buildString {
                append("Saved $ok of ${todo.size} to Gallery › ${GallerySaver.ALBUM_PATH.substringAfter('/')}")
                if (failures.isNotEmpty()) append("\n" + failures.joinToString("\n"))
            }
            _state.update { it.copy(transfer = null, message = msg) }
        }
    }

    /** Dumps real camera responses to Download/sony-photo-transfer/ for debugging. */
    fun runDiagnostics() {
        val c = client ?: return
        val host = cameraHost ?: return
        if (_state.value.diagnosticsRunning) return
        viewModelScope.launch {
            _state.update { it.copy(diagnosticsRunning = true) }
            val msg = runCatching {
                val report = Diagnostics.run(c, host)
                val name = "diagnostics-${System.currentTimeMillis() / 1000}.txt"
                saver.saveReport(name, report)
                "Report saved to Download/sony-photo-transfer/$name"
            }.getOrElse { "Diagnostics failed: ${it.message}" }
            _state.update { it.copy(diagnosticsRunning = false, message = msg) }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
        _state.update { it.copy(transfer = null, message = "Transfer cancelled") }
    }

    /** [endOnCamera] also tells the camera to leave Send to Smartphone mode. */
    fun disconnect(endOnCamera: Boolean = true) {
        transferJob?.cancel()
        val c = client
        client = null
        viewModelScope.launch {
            if (endOnCamera) c?.transferEnd()
            network.release()
            _state.update { it.copy(connection = Connection.Disconnected, photos = emptyList(), selected = emptySet(), transfer = null) }
        }
    }

    private fun fail(msg: String) {
        network.release()
        client = null
        _state.update { it.copy(connection = Connection.Disconnected, message = msg) }
    }

    override fun onCleared() {
        // Give the phone its normal network back. We skip X_TransferEnd here:
        // a blocking network call on the main thread could freeze the UI.
        network.release()
    }
}
