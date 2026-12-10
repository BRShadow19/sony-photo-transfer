package io.github.brshadow19.sonyphotos.camera

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.io.OutputStream

/**
 * Talks to the a6400's "Send to Smartphone" server.
 *
 * Protocol facts below come from ImagingEdge4Linux, which lists the ILCE-6400
 * as tested: https://github.com/schorschii/ImagingEdge4Linux
 *  - DLNA media server at http://<camera>:64321
 *  - Device description: /DmsDescPush.xml
 *  - ContentDirectory control: /upnp/control/ContentDirectory
 *  - Sony push-list control: /upnp/control/XPushList (X_TransferStart / X_TransferEnd)
 *  - "Select on This Device" exposes ObjectID PushRoot; "Select on Smartphone" exposes PhotoRoot.
 */
class CameraClient(
    private val http: OkHttpClient,
    host: String,
    port: Int = DEFAULT_PORT,
) {
    private val base = "http://$host:$port"

    suspend fun deviceName(): String? = withContext(Dispatchers.IO) {
        DidlParser.parseDeviceName(getText("/DmsDescPush.xml"))
    }

    /** GET a path on the camera's server and return the body. */
    fun getText(path: String): String {
        val req = Request.Builder().url(base + path).get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw CameraException("Camera answered HTTP ${resp.code} for $path")
            return resp.body.string()
        }
    }

    /** GET an absolute URL and return the bytes (small files only). */
    fun getBytes(url: String): ByteArray {
        val req = Request.Builder().url(url).get().build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw CameraException("HTTP ${resp.code} for $url")
            return resp.body.bytes()
        }
    }

    /**
     * Lists every photo the camera is offering, newest first when dates are present.
     * Tries the push list first (what you picked on the camera), then the full card.
     */
    suspend fun listPhotos(): List<CameraPhoto> = withContext(Dispatchers.IO) {
        val photos = try {
            browseTree(PUSH_ROOT)
        } catch (e: CameraException) {
            browseTree(PHOTO_ROOT)
        }
        photos.sortedByDescending { it.date ?: "" }
    }

    private fun browseTree(rootId: String): List<CameraPhoto> {
        val out = mutableListOf<CameraPhoto>()
        val seen = HashSet<String>()
        fun walk(id: String, depth: Int) {
            if (depth > MAX_DEPTH || !seen.add(id)) return
            var start = 0
            while (true) {
                val page = browse(id, start)
                out += page.photos
                page.containers.forEach { walk(it.id, depth + 1) }
                start += page.numberReturned
                if (page.numberReturned == 0 || start >= page.totalMatches) break
            }
        }
        walk(rootId, 0)
        return out
    }

    fun browse(objectId: String, startingIndex: Int): BrowseResult =
        DidlParser.parseBrowseResponse(browseRaw(objectId, startingIndex))

    /** The camera's raw SOAP reply, for diagnostics. */
    fun browseRaw(objectId: String, startingIndex: Int, count: Int = PAGE_SIZE): String {
        val body = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body>
<u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
<ObjectID>${xmlEscape(objectId)}</ObjectID>
<BrowseFlag>BrowseDirectChildren</BrowseFlag>
<Filter>*</Filter>
<StartingIndex>$startingIndex</StartingIndex>
<RequestedCount>$count</RequestedCount>
<SortCriteria></SortCriteria>
</u:Browse>
</s:Body>
</s:Envelope>"""
        return soap(
            path = "/upnp/control/ContentDirectory",
            action = "urn:schemas-upnp-org:service:ContentDirectory:1#Browse",
            body = body,
        )
    }

    /** Shows "Transferring" on the camera. Only meaningful in push mode; failures are ignored. */
    suspend fun transferStart() = withContext(Dispatchers.IO) {
        runCatching {
            soap(
                "/upnp/control/XPushList",
                "urn:schemas-sony-com:service:XPushList:1#X_TransferStart",
                envelope("<u:X_TransferStart xmlns:u=\"urn:schemas-sony-com:service:XPushList:1\"></u:X_TransferStart>"),
            )
        }
    }

    /** Ends Send-to-Smartphone mode on the camera. Failures are ignored. */
    suspend fun transferEnd() = withContext(Dispatchers.IO) {
        runCatching {
            soap(
                "/upnp/control/XPushList",
                "urn:schemas-sony-com:service:XPushList:1#X_TransferEnd",
                envelope("<u:X_TransferEnd xmlns:u=\"urn:schemas-sony-com:service:XPushList:1\"><ErrCode>0</ErrCode></u:X_TransferEnd>"),
            )
        }
    }

    /**
     * Streams [url] into [sink]. Returns bytes written. Throws if the camera
     * cut the transfer short (seen when a file was deleted but is still indexed).
     */
    suspend fun download(url: String, sink: OutputStream, onProgress: (written: Long, total: Long) -> Unit): Long =
        withContext(Dispatchers.IO) {
            val req = Request.Builder().url(url).get().build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw CameraException("Download failed: HTTP ${resp.code}")
                val total = resp.body.contentLength()
                var written = 0L
                val buf = ByteArray(64 * 1024)
                resp.body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        sink.write(buf, 0, n)
                        written += n
                        onProgress(written, total)
                    }
                }
                if (total > 0 && written != total) {
                    throw IOException("Transfer cut short: got $written of $total bytes")
                }
                written
            }
        }

    private fun envelope(inner: String) = """<?xml version="1.0" encoding="UTF-8"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>$inner</s:Body></s:Envelope>"""

    private fun soap(path: String, action: String, body: String): String {
        val req = Request.Builder()
            .url(base + path)
            .header("SOAPACTION", "\"$action\"")
            .post(body.toRequestBody(XML))
            .build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body.string()
            if (!resp.isSuccessful) throw CameraException("SOAP $action failed: HTTP ${resp.code}")
            return text
        }
    }

    private fun xmlEscape(s: String) = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    companion object {
        const val DEFAULT_HOST = "192.168.122.1"
        const val DEFAULT_PORT = 64321
        const val PUSH_ROOT = "PushRoot"
        const val PHOTO_ROOT = "PhotoRoot"
        private const val PAGE_SIZE = 500
        private const val MAX_DEPTH = 6
        private val XML = "text/xml; charset=\"utf-8\"".toMediaType()
    }
}
