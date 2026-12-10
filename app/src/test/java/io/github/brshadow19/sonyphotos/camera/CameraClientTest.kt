package io.github.brshadow19.sonyphotos.camera

import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream

class CameraClientTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()
    @After fun stop() = server.close()

    private fun client() = CameraClient(OkHttpClient(), server.hostName, server.port)

    @Test fun pullModeFallsBackToPhotoRootAndWalksFoldersWithPaging() = runBlocking {
        val base = server.url("/").toString().trimEnd('/')
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val body = request.body?.utf8().orEmpty()
                val id = Regex("<ObjectID>(.*?)</ObjectID>").find(body)?.groupValues?.get(1)
                val start = Regex("<StartingIndex>(\\d+)</StartingIndex>").find(body)?.groupValues?.get(1)?.toInt()
                val xml = when (id to start) {
                    // Pull mode ("Select on Smartphone"): PushRoot is refused.
                    "PushRoot" to 0 -> return MockResponse.Builder().code(500).build()
                    "PhotoRoot" to 0 -> Fixtures.browse(Fixtures.container("D1", "2026-12-01"), 1, 1)
                    "D1" to 0 -> Fixtures.browse(Fixtures.jpegItem(base, "DSC00001.JPG", "2026-12-01T09:00:00", 3), 1, 2)
                    "D1" to 1 -> Fixtures.browse(Fixtures.jpegItem(base, "DSC00002.JPG", "2026-12-01T10:00:00", 3), 1, 2)
                    else -> return MockResponse.Builder().code(404).build()
                }
                return MockResponse.Builder().body(xml).build()
            }
        }
        val photos = client().listPhotos()
        // Newest first.
        assertEquals(listOf("DSC00002.JPG", "DSC00001.JPG"), photos.map { it.fileName })
    }

    @Test fun downloadStreamsBytes() = runBlocking {
        server.enqueue(MockResponse.Builder().body("abcdef").build())
        val out = ByteArrayOutputStream()
        val n = client().download(server.url("/ORG/x.JPG").toString(), out) { _, _ -> }
        assertEquals(6L, n)
        assertEquals("abcdef", out.toString())
    }
}
