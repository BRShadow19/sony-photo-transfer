package io.github.brshadow19.sonyphotos.storage

import android.content.ContentResolver
import android.content.ContentValues
import android.net.Uri
import android.provider.MediaStore
import io.github.brshadow19.sonyphotos.camera.CameraClient
import io.github.brshadow19.sonyphotos.camera.CameraPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Writes photos into the shared gallery with MediaStore. Since Android 10
 * an app can add its own files there without any storage permission.
 */
class GallerySaver(private val resolver: ContentResolver) {

    private val collection: Uri = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /** File names we've already saved to our album (so the grid can mark them). */
    suspend fun savedNames(): Set<String> = withContext(Dispatchers.IO) {
        val names = HashSet<String>()
        resolver.query(
            collection,
            arrayOf(MediaStore.Images.Media.DISPLAY_NAME),
            "${MediaStore.Images.Media.RELATIVE_PATH} = ?",
            arrayOf("$ALBUM_PATH/"),
            null,
        )?.use { c ->
            while (c.moveToNext()) names += c.getString(0)
        }
        names
    }

    suspend fun save(
        photo: CameraPhoto,
        client: CameraClient,
        onProgress: (written: Long, total: Long) -> Unit,
    ): Uri = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, photo.fileName)
            put(MediaStore.Images.Media.MIME_TYPE, photo.mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, ALBUM_PATH)
            put(MediaStore.Images.Media.IS_PENDING, 1)
            parseDateMillis(photo.date)?.let { put(MediaStore.Images.Media.DATE_TAKEN, it) }
        }
        val uri = resolver.insert(collection, values)
            ?: error("MediaStore refused to create ${photo.fileName}")
        try {
            resolver.openOutputStream(uri)!!.use { out ->
                client.download(photo.downloadUrl, out, onProgress)
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
    }

    /** Writes a text report to Downloads/ so it can be shared after disconnecting. */
    suspend fun saveReport(name: String, text: String): Uri = withContext(Dispatchers.IO) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/sony-photo-transfer")
        }
        val uri = resolver.insert(MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("MediaStore refused to create $name")
        resolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
        uri
    }

    private fun parseDateMillis(date: String?): Long? {
        if (date.isNullOrBlank()) return null
        return runCatching { OffsetDateTime.parse(date).toInstant().toEpochMilli() }.getOrNull()
            ?: runCatching {
                LocalDateTime.parse(date).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.getOrNull()
    }

    companion object {
        /** Samsung Gallery shows DCIM sub-folders as albums. */
        const val ALBUM_PATH = "DCIM/Sony a6400"
    }
}
