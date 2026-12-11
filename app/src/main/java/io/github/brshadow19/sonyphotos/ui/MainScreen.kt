package io.github.brshadow19.sonyphotos.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.github.brshadow19.sonyphotos.camera.CameraPhoto

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbar.showSnackbar(it, withDismissAction = true)
            vm.dismissMessage()
        }
    }

    when (val conn = state.connection) {
        is Connection.Connected -> GalleryScreen(conn.cameraName, state, vm, snackbar)
        else -> Scaffold(snackbarHost = { SnackbarHost(snackbar) }) { pad ->
            ConnectScreen(state, conn, vm, Modifier.padding(pad))
        }
    }
}

@Composable
private fun ConnectScreen(state: UiState, conn: Connection, vm: MainViewModel, modifier: Modifier) {
    val busy = conn is Connection.Connecting
    val pendingCurrentWifi = remember { booleanArrayOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Try either way; the request fails cleanly if the permission really was required.
        vm.connect(pendingCurrentWifi[0])
    }
    fun start(current: Boolean) {
        pendingCurrentWifi[0] = current
        permission.launch(Manifest.permission.NEARBY_WIFI_DEVICES)
    }

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 480.dp)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Connect to your camera", style = MaterialTheme.typography.headlineSmall)
            Text(
                "On the a6400: MENU › Network › Send to Smartphone › Select on Smartphone. " +
                    "The camera then shows its Wi-Fi name and password.",
                style = MaterialTheme.typography.bodyMedium,
            )
            OutlinedTextField(
                value = state.ssid,
                onValueChange = vm::onSsidChange,
                label = { Text("Camera Wi-Fi name (optional)") },
                placeholder = { Text("DIRECT-xxxx:ILCE-6400") },
                singleLine = true,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = state.password,
                onValueChange = vm::onPasswordChange,
                label = { Text("Camera Wi-Fi password") },
                singleLine = true,
                enabled = !busy,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
            )
            if (state.nfcAvailable && !busy) {
                Text(
                    "Or tap the phone on the camera's N mark while this screen is open. " +
                        "It fills these in and connects.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                "Saved on this phone, so next time you only tap Connect.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (busy) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.size(12.dp))
                    Text(conn.step)
                }
            } else {
                Button(
                    onClick = { start(false) },
                    enabled = state.password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Connect") }
                TextButton(onClick = { start(true) }, modifier = Modifier.fillMaxWidth()) {
                    Text("I already joined the camera in Wi-Fi settings")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GalleryScreen(cameraName: String, state: UiState, vm: MainViewModel, snackbar: SnackbarHostState) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(cameraName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val sub = if (state.selected.isEmpty()) "${state.photos.size} photos"
                        else "${state.selected.size} selected"
                        Text(sub, style = MaterialTheme.typography.bodySmall)
                    }
                },
                actions = {
                    if (state.selected.isNotEmpty() && state.transfer == null) {
                        IconButton(onClick = vm::clearSelection) { Icon(Icons.Default.Close, "Clear selection") }
                    }
                    if (state.diagnosticsRunning) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = vm::runDiagnostics, enabled = state.transfer == null) {
                            Icon(Icons.Default.BugReport, "Save diagnostics report")
                        }
                    }
                    IconButton(onClick = vm::refresh, enabled = state.transfer == null) {
                        Icon(Icons.Default.Refresh, "Refresh")
                    }
                    IconButton(onClick = { vm.disconnect() }) { Icon(Icons.Default.LinkOff, "Disconnect") }
                },
            )
        },
        bottomBar = { TransferBar(state, vm) },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when {
                state.loadingList && state.photos.isEmpty() ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.photos.isEmpty() ->
                    Text(
                        "No photos offered. Check the camera is in \"Select on Smartphone\" mode, then refresh.",
                        Modifier.align(Alignment.Center).padding(32.dp),
                    )
                else -> LazyVerticalGrid(
                    // Adaptive columns: ~3 on the cover screen, 6+ unfolded.
                    columns = GridCells.Adaptive(minSize = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(state.photos, key = { it.id }) { photo ->
                        PhotoCell(
                            photo = photo,
                            selected = photo.id in state.selected,
                            saved = photo.fileName in state.savedNames,
                            onClick = { vm.toggle(photo) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoCell(photo: CameraPhoto, selected: Boolean, saved: Boolean, onClick: () -> Unit) {
    val ctx = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    Box(
        Modifier
            .aspectRatio(1f)
            .clickable(onClick = onClick)
            .then(if (selected) Modifier.border(BorderStroke(3.dp, accent)) else Modifier),
    ) {
        AsyncImage(
            model = ImageRequest.Builder(ctx)
                .data(photo.thumbnailUrl)
                // Camera file names repeat across cards, so don't trust a disk cache.
                .diskCachePolicy(CachePolicy.DISABLED)
                .crossfade(true)
                .build(),
            contentDescription = photo.fileName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant),
        )
        if (selected) {
            Icon(
                Icons.Default.CheckCircle, "Selected", tint = accent,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp)
                    .clip(CircleShape).background(Color.White),
            )
        }
        if (saved) {
            Icon(
                Icons.Default.CloudDone, "Already in gallery", tint = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).size(18.dp),
            )
        }
        if (!photo.isOriginal) {
            Text(
                "JPEG preview",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    .background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
            )
        }
    }
}

@Composable
private fun TransferBar(state: UiState, vm: MainViewModel) {
    val t = state.transfer
    if (t == null && state.selected.isEmpty()) return
    Surface(tonalElevation = 3.dp) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            if (t != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Saving ${t.index} of ${t.total}: ${t.fileName}",
                        Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(onClick = vm::cancelTransfer) { Text("Cancel") }
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { t.fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                Button(onClick = vm::saveSelected, modifier = Modifier.fillMaxWidth()) {
                    Text("Save ${state.selected.size} to Gallery")
                }
            }
        }
    }
}
