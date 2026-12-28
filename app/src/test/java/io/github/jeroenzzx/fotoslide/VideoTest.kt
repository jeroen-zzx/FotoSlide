package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.clock
import io.github.jeroenzzx.fotoslide.net.RemoteVideo
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class VideoTest {
    private val piece = RemoteVideo.PIECE.toInt()
    private val file = ByteArray(piece * 3 + 100) { (it * 31 / 7).toByte() }

    private fun serve(ranges: Boolean = true, test: (MockWebServer) -> Unit) = MockWebServer().use { server ->
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (!ranges) return MockResponse.Builder().code(200).body(Buffer().write(file)).build()
                val (from, to) = request.headers["Range"]!!.removePrefix("bytes=").split('-').map(String::toInt)
                val part = file.copyOfRange(from, minOf(to + 1, file.size))
                return MockResponse.Builder().code(206).addHeader("Content-Range", "bytes $from-${from + part.size - 1}/${file.size}")
                    .body(Buffer().write(part)).build()
            }
        }
        server.start()
        test(server)
    }

    private fun open(server: MockWebServer, limit: Long = Long.MAX_VALUE) = RemoteVideo(OkHttpClient(), server.url("/film.mov").toString(), limit)

    private fun RemoteVideo.read(position: Long, size: Int): ByteArray {
        val buffer = ByteArray(size)
        var done = 0
        while (done < size) {
            val count = readAt(position + done, buffer, done, size - done)
            if (count < 0) break
            done += count
        }
        return buffer.copyOf(done)
    }

    @Test fun fetchesOnlyThePiecesThatAreRead() = serve { server ->
        val video = open(server)
        assertEquals(file.size.toLong(), video.size)
        assertArrayEquals(file.copyOfRange(10, 60), video.read(10, 50))
        assertEquals(1, server.requestCount)
        assertArrayEquals(file.copyOfRange(file.size - 150, file.size), video.read(file.size - 150L, 500))
        assertEquals(3, server.requestCount)
        assertEquals(-1, video.readAt(file.size.toLong(), ByteArray(4), 0, 4))
    }

    @Test fun stopsAtTheLimit() = serve { server ->
        val video = open(server, limit = RemoteVideo.PIECE)
        video.read(0, 10)
        assertThrows(IOException::class.java) { video.read(RemoteVideo.PIECE, 10) }
        assertEquals(1, server.requestCount)
    }

    @Test fun neverTakesTheWholeVideo() = serve(ranges = false) { server ->
        assertThrows(IOException::class.java) { open(server).read(0, 10) }
    }

    @Test fun readsNothingOnceClosed() = serve { server ->
        val video = open(server)
        video.close()
        assertThrows(IOException::class.java) { video.read(0, 10) }
        assertEquals(0, server.requestCount)
    }

    @Test fun showsTimeAsAPlayerDoes() {
        assertEquals("0:00", clock(-5))
        assertEquals("0:07", clock(7_900))
        assertEquals("12:34", clock(754_000))
        assertEquals("1:02:03", clock(3_723_000))
    }
}
