package io.github.brshadow19.sonyphotos.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.PatternMatcher
import io.github.brshadow19.sonyphotos.camera.CameraClient
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/** The camera network we're bound to, plus the camera's IP on it. */
data class CameraLink(val network: Network, val cameraHost: String)

/**
 * Gets the phone onto the camera's Wi-Fi and routes this app's sockets over it.
 *
 * The camera's access point has no internet, so Android would otherwise keep
 * sending our traffic over mobile data. We request the Wi-Fi network and then
 * call bindProcessToNetwork(): every socket this app opens (OkHttp, Coil) goes
 * to the camera, while other apps keep using mobile data.
 */
class CameraNetwork(context: Context) {
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null

    /**
     * Asks Android to join the camera's access point. Android shows its own
     * "connect to device" dialog. With a blank [ssid] the dialog lists every
     * `DIRECT-` network nearby, which is how Sony names camera hotspots.
     */
    suspend fun connect(ssid: String, passphrase: String, timeoutMs: Long = 60_000): CameraLink? {
        release()
        val spec = WifiNetworkSpecifier.Builder().apply {
            if (ssid.isNotBlank()) setSsid(ssid.trim())
            else setSsidPattern(PatternMatcher("DIRECT-", PatternMatcher.PATTERN_PREFIX))
            if (passphrase.isNotEmpty()) setWpa2Passphrase(passphrase)
        }.build()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .setNetworkSpecifier(spec)
            .build()
        return awaitNetwork(timeoutMs) { cb -> cm.requestNetwork(request, cb) }
    }

    /**
     * For when the user already joined the camera in Android's Wi-Fi settings:
     * find that Wi-Fi network and bind to it without a new request.
     */
    suspend fun useCurrentWifi(timeoutMs: Long = 4_000): CameraLink? {
        release()
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        return awaitNetwork(timeoutMs) { cb -> cm.registerNetworkCallback(request, cb) }
    }

    private suspend fun awaitNetwork(
        timeoutMs: Long,
        register: (ConnectivityManager.NetworkCallback) -> Unit,
    ): CameraLink? = withTimeoutOrNull(timeoutMs) {
        suspendCancellableCoroutine { cont ->
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                    if (cont.isActive) {
                        cm.bindProcessToNetwork(network)
                        cont.resume(CameraLink(network, cameraHostFrom(lp)))
                    }
                }

                override fun onUnavailable() {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onLost(network: Network) {
                    if (cm.boundNetworkForProcess == network) cm.bindProcessToNetwork(null)
                }
            }
            callback = cb
            register(cb)
            cont.invokeOnCancellation { release() }
        }
    }.also { if (it == null) release() }

    /** Unbinds and lets Android drop the camera network. */
    fun release() {
        cm.bindProcessToNetwork(null)
        callback?.let { cb -> try { cm.unregisterNetworkCallback(cb) } catch (_: IllegalArgumentException) { } }
        callback = null
    }

    private fun cameraHostFrom(lp: LinkProperties): String {
        // The camera is its own DHCP server and gateway. GUESS: it always is
        // 192.168.122.1 on Sony bodies; we prefer what DHCP tells us.
        lp.dhcpServerAddress?.hostAddress?.let { if (it != "0.0.0.0") return it }
        lp.routes.firstOrNull { it.isDefaultRoute && it.gateway != null }
            ?.gateway?.hostAddress?.let { return it }
        return CameraClient.DEFAULT_HOST
    }
}
