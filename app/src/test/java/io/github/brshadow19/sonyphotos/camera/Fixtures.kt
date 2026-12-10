package io.github.brshadow19.sonyphotos.camera

/**
 * Hand-written fixtures shaped like a Sony DLNA Browse reply.
 * GUESS: built from the DLNA spec and ImagingEdge4Linux's parsing logic, not
 * captured from a real a6400. Replace with a real capture once we have one.
 */
object Fixtures {
    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    fun browse(didlInner: String, returned: Int, total: Int): String {
        val didl = """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">$didlInner</DIDL-Lite>"""
        return """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/"><s:Body>
<u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
<Result>${escape(didl)}</Result>
<NumberReturned>$returned</NumberReturned>
<TotalMatches>$total</TotalMatches>
<UpdateID>1</UpdateID>
</u:BrowseResponse></s:Body></s:Envelope>"""
    }

    fun container(id: String, title: String) =
        """<container id="$id" parentID="PhotoRoot" restricted="1"><dc:title>$title</dc:title><upnp:class>object.container</upnp:class></container>"""

    fun jpegItem(base: String, name: String, date: String, size: Long) = """<item id="$name" parentID="x" restricted="1">
<dc:title>$name</dc:title><upnp:class>object.item.imageItem.photo</upnp:class><dc:date>$date</dc:date>
<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN;DLNA.ORG_CI=1">$base/TN/$name</res>
<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_SM;DLNA.ORG_CI=1">$base/SM/$name</res>
<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG;DLNA.ORG_CI=1">$base/LRG/$name</res>
<res protocolInfo="http-get:*:image/jpeg:*" size="$size" resolution="6000x4000">$base/ORG/$name</res>
</item>"""

    fun rawOnlyItem(base: String, name: String) = """<item id="$name" parentID="x" restricted="1">
<dc:title>$name</dc:title><upnp:class>object.item.imageItem.photo</upnp:class>
<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">$base/TN/$name</res>
<res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG">$base/LRG/$name</res>
</item>"""

    fun videoItem(base: String, name: String) = """<item id="$name" parentID="x" restricted="1">
<dc:title>$name</dc:title><upnp:class>object.item.videoItem</upnp:class>
<res protocolInfo="http-get:*:video/mp4:*" size="1000">$base/$name</res></item>"""
}
