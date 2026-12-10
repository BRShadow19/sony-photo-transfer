package io.github.brshadow19.sonyphotos.camera

import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Parses SOAP Browse responses from the camera's UPnP ContentDirectory.
 *
 * The SOAP body holds a `<Result>` whose text is itself an escaped DIDL-Lite
 * XML document, so we parse twice. Elements are matched by local name so we
 * don't depend on the exact namespace prefixes the camera uses.
 */
object DidlParser {

    private fun newBuilder() = DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        // The camera is untrusted input: no external entities or DTDs.
        trySet("http://apache.org/xml/features/disallow-doctype-decl", true)
        trySet("http://xml.org/sax/features/external-general-entities", false)
        trySet("http://xml.org/sax/features/external-parameter-entities", false)
        isExpandEntityReferences = false
    }.newDocumentBuilder()

    private fun DocumentBuilderFactory.trySet(feature: String, value: Boolean) {
        try { setFeature(feature, value) } catch (_: Exception) { /* not supported on this parser */ }
    }

    private fun parse(xml: String) = newBuilder().parse(InputSource(StringReader(xml.trim())))

    fun parseBrowseResponse(soapXml: String): BrowseResult {
        val soap = parse(soapXml)
        val root = soap.documentElement
        val resultText = root.firstDescendant("Result")?.textContent
            ?: throw CameraException("Browse response had no <Result>")
        val numberReturned = root.firstDescendant("NumberReturned")?.textContent?.trim()?.toIntOrNull() ?: 0
        val totalMatches = root.firstDescendant("TotalMatches")?.textContent?.trim()?.toIntOrNull() ?: 0

        if (resultText.isBlank()) return BrowseResult(emptyList(), emptyList(), numberReturned, totalMatches)

        val didl = parse(resultText).documentElement
        val containers = didl.childElements("container").map {
            CameraContainer(
                id = it.getAttribute("id"),
                title = it.firstDescendant("title")?.textContent?.trim().orEmpty(),
            )
        }
        val photos = didl.childElements("item").mapNotNull(::parseItem)
        return BrowseResult(containers, photos, numberReturned, totalMatches)
    }

    private data class Res(val url: String, val protocolInfo: String, val size: Long?)

    private fun parseItem(item: Element): CameraPhoto? {
        val upnpClass = item.firstDescendant("class")?.textContent.orEmpty()
        // v1 handles stills only. Videos show up as object.item.videoItem.
        if (upnpClass.isNotEmpty() && !upnpClass.contains("imageItem")) return null

        val title = item.firstDescendant("title")?.textContent?.trim().orEmpty()
        val date = item.firstDescendant("date")?.textContent?.trim()
        val resList = item.descendants("res").mapNotNull { el ->
            val url = el.textContent?.trim().orEmpty()
            if (url.isEmpty()) return@mapNotNull null
            Res(
                url = url,
                protocolInfo = el.getAttribute("protocolInfo"),
                size = el.getAttribute("size").takeIf { it.isNotEmpty() }?.toLongOrNull(),
            )
        }
        if (resList.isEmpty()) return null

        fun byProfile(tag: String) = resList.firstOrNull { it.protocolInfo.contains(tag) }

        // Same rule as ImagingEdge4Linux: the original is the res with the largest
        // advertised size. RAW-only shots advertise no size, so fall back to the
        // large JPEG, then to the last res.
        val original = resList.filter { it.size != null }.maxByOrNull { it.size!! }
        val download = original ?: byProfile("JPEG_LRG") ?: resList.last()
        val thumb = byProfile("JPEG_TN") ?: byProfile("JPEG_SM")
        val preview = byProfile("JPEG_LRG") ?: byProfile("JPEG_SM") ?: original

        val mime = download.protocolInfo.split(':').getOrNull(2)?.takeIf { it.contains('/') } ?: "image/jpeg"
        val fileName = when {
            title.isEmpty() -> download.url.substringAfterLast('/')
            // A RAW-only shot is titled DSCxxxxx.ARW but we get a JPEG; fix the extension.
            original == null && mime == "image/jpeg" && !title.endsWith(".JPG", ignoreCase = true) ->
                title.substringBeforeLast('.') + ".JPG"
            else -> title
        }

        return CameraPhoto(
            id = item.getAttribute("id"),
            fileName = fileName,
            date = date,
            mimeType = mime,
            thumbnailUrl = thumb?.url ?: preview?.url,
            previewUrl = preview?.url,
            downloadUrl = download.url,
            downloadSize = download.size,
            isOriginal = original != null,
        )
    }

    /** Pulls `<friendlyName>` / `<modelName>` out of the device description. */
    fun parseDeviceName(descriptionXml: String): String? {
        val root = parse(descriptionXml).documentElement
        return root.firstDescendant("friendlyName")?.textContent?.trim()
            ?: root.firstDescendant("modelName")?.textContent?.trim()
    }

    private fun Node.localNameOrTag(): String = localName ?: nodeName.substringAfter(':')

    private fun Element.childElements(name: String): List<Element> {
        val out = mutableListOf<Element>()
        val kids = childNodes
        for (i in 0 until kids.length) {
            val n = kids.item(i)
            if (n is Element && n.localNameOrTag() == name) out += n
        }
        return out
    }

    private fun Element.descendants(name: String): List<Element> {
        val all = getElementsByTagNameNS("*", name)
        return (0 until all.length).map { all.item(it) as Element }
    }

    private fun Element.firstDescendant(name: String): Element? = descendants(name).firstOrNull()
}
