package io.github.brshadow19.sonyphotos.camera

/** One photo as the camera's DLNA ContentDirectory describes it. */
data class CameraPhoto(
    val id: String,
    val fileName: String,
    /** ISO-ish timestamp from dc:date, if the camera sends one. */
    val date: String?,
    val mimeType: String,
    /** Small (~160 px) JPEG for the grid. */
    val thumbnailUrl: String?,
    /** Larger JPEG for a full-screen preview. */
    val previewUrl: String?,
    /** The file we save to the gallery. */
    val downloadUrl: String,
    /** Size in bytes of [downloadUrl], if advertised. */
    val downloadSize: Long?,
    /**
     * False when the camera only offered a resized JPEG (e.g. a RAW-only shot):
     * the Send-to-Smartphone API never serves ARW files.
     */
    val isOriginal: Boolean,
)

data class CameraContainer(val id: String, val title: String)

data class BrowseResult(
    val containers: List<CameraContainer>,
    val photos: List<CameraPhoto>,
    val numberReturned: Int,
    val totalMatches: Int,
)

class CameraException(message: String, cause: Throwable? = null) : Exception(message, cause)
