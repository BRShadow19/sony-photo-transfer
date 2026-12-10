package io.github.brshadow19.sonyphotos.camera

import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket
import java.time.ZonedDateTime

/**
 * Collects what we still have to guess about the a6400 into one text report:
 * the real device/service descriptions, real Browse XML, the pixel size of each
 * JPEG rendition the camera offers, and whether a PTP/IP port is open.
 */
object Diagnostics {

    suspend fun run(client: CameraClient, host: String): String = withContext(Dispatchers.IO) {
        val out = StringBuilder()
        fun section(title: String, block: () -> String) {
            out.append("\n===== ").append(title).append(" =====\n")
            out.append(runCatching(block).getOrElse { "ERROR: ${it::class.simpleName}: ${it.message}" }).append('\n')
        }

        out.append("sony-photo-transfer diagnostics, ").append(ZonedDateTime.now()).append('\n')
        out.append("camera host: ").append(host).append('\n')

        section("TCP ports") {
            listOf(64321, 15740, 10000, 8080).joinToString("\n") { port -> "$port: ${probe(host, port)}" }
        }
        section("GET /DmsDescPush.xml") { client.getText("/DmsDescPush.xml") }
        section("GET /XPlsDesc.xml") { client.getText("/XPlsDesc.xml") }

        var firstItems: List<CameraPhoto> = emptyList()
        for (root in listOf(CameraClient.PUSH_ROOT, CameraClient.PHOTO_ROOT)) {
            section("Browse $root (first 5)") { client.browseRaw(root, 0, 5) }
        }
        section("Walk to first photos") {
            // Descend PhotoRoot (then PushRoot) through first containers until we hit items.
            val sb = StringBuilder()
            for (root in listOf(CameraClient.PHOTO_ROOT, CameraClient.PUSH_ROOT)) {
                var id = root
                for (depth in 0 until 6) {
                    val raw = try {
                        client.browseRaw(id, 0, 5)
                    } catch (e: Exception) {
                        sb.append("$id: ${e.message}\n"); break
                    }
                    val parsed = DidlParser.parseBrowseResponse(raw)
                    if (parsed.photos.isNotEmpty() || parsed.containers.isEmpty()) {
                        sb.append("---- items under $id ----\n").append(raw).append('\n')
                        if (firstItems.isEmpty()) firstItems = parsed.photos
                        break
                    }
                    id = parsed.containers.first().id
                }
                if (firstItems.isNotEmpty()) break
            }
            sb.toString()
        }
        section("Rendition sizes of first photos") {
            firstItems.take(3).joinToString("\n\n") { p ->
                val urls = listOf(
                    "thumb" to p.thumbnailUrl, "preview" to p.previewUrl, "download" to p.downloadUrl,
                ).mapNotNull { (k, v) -> v?.let { k to it } }.distinctBy { it.second }
                p.fileName + " (isOriginal=${p.isOriginal})\n" + urls.joinToString("\n") { (label, url) ->
                    val bytes = client.getBytes(url)
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                    "  $label: ${o.outWidth}x${o.outHeight}, ${bytes.size} bytes, $url"
                }
            }
        }
        out.toString()
    }

    private fun probe(host: String, port: Int): String = try {
        Socket().use { it.connect(InetSocketAddress(host, port), 2000) }
        "open"
    } catch (e: Exception) {
        "closed (${e::class.simpleName})"
    }
}
