package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.net.NextcloudAccount
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.NextcloudHttpException
import io.github.jeroenzzx.fotoslide.net.RemoteFile
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NextcloudClientTest {
    private val server = MockWebServer()
    private val client = NextcloudClient()
    private lateinit var account: NextcloudAccount

    @Before
    fun start() {
        server.start()
        account = NextcloudAccount("http://127.0.0.1:${server.port}/nc", "a@example.com", "alice", "secret")
    }

    @After
    fun stop() = server.close()

    private fun answer(code: Int, body: String = "") = server.enqueue(MockResponse(code = code, body = body))

    private fun multistatus(vararg responses: String) =
        """<d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns" xmlns:nc="http://nextcloud.org/ns">${responses.joinToString("")}</d:multistatus>"""

    private fun response(href: String, props: String) =
        "<d:response><d:href>$href</d:href><d:propstat><d:prop>$props</d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    @Test
    fun `adding to an album copies the file into it`() {
        answer(201)
        client.addToAlbum(account, "/nc/remote.php/dav/files/alice/In%20stap/a%20%26%20b.jpg", "/nc/remote.php/dav/photos/alice/albums/Zee%20%26%20zon/")
        val request = server.takeRequest()
        assertEquals("COPY", request.method)
        assertEquals("/nc/remote.php/dav/files/alice/In%20stap/a%20%26%20b.jpg", request.url.encodedPath)
        assertEquals("${account.baseUrl}/remote.php/dav/photos/alice/albums/Zee%20%26%20zon/a%20%26%20b.jpg", request.headers["Destination"])
        assertTrue(request.headers["Authorization"]!!.startsWith("Basic "))
    }

    @Test
    fun `a photo that is in the album already is no error, a refused one is`() {
        answer(409)
        client.addToAlbum(account, "/nc/remote.php/dav/files/alice/a.jpg", "/nc/remote.php/dav/photos/alice/albums/A/")
        answer(403)
        val error = assertThrows(NextcloudHttpException::class.java) {
            client.addToAlbum(account, "/nc/remote.php/dav/files/alice/a.jpg", "/nc/remote.php/dav/photos/alice/albums/A/")
        }
        assertEquals(403, error.statusCode)
    }

    @Test
    fun `removing from an album never touches the file itself`() {
        answer(204)
        client.removeFromAlbum(account, "/nc/remote.php/dav/photos/alice/albums/A/", "12", "a b.jpg")
        assertEquals("DELETE /nc/remote.php/dav/photos/alice/albums/A/12-a%20b.jpg", server.takeRequest().run { "$method ${url.encodedPath}" })
        assertThrows(IllegalArgumentException::class.java) { client.removeFromAlbum(account, "/nc/remote.php/dav/files/alice/", "12", "a.jpg") }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `album deletion refuses anything that is not one album`() {
        for (path in listOf("/nc/remote.php/dav/files/alice/Photos/", "/nc/remote.php/dav/photos/alice/albums/", "/nc/remote.php/dav/photos/alice/albums/A/1-a.jpg")) {
            assertThrows(path, IllegalArgumentException::class.java) { client.deleteAlbum(account, path) }
        }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `only the version of a file that was seen is deleted, never a folder`() {
        answer(204)
        client.deleteFile(account, "/nc/remote.php/dav/files/alice/a.jpg", "abc")
        assertEquals("\"abc\"", server.takeRequest().headers["If-Match"])
        answer(412)
        assertThrows(NextcloudHttpException::class.java) { client.deleteFile(account, "/nc/remote.php/dav/files/alice/a.jpg", "abc") }
        for (path in listOf("/nc/remote.php/dav/files/alice/Photos/", "/nc/remote.php/dav/photos/alice/albums/A/1-a.jpg")) {
            assertThrows(IllegalArgumentException::class.java) { client.deleteFile(account, path, "") }
        }
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `albums are created and renamed by name`() {
        answer(201)
        client.createAlbum(account, "Zomer #1 é")
        assertEquals("MKCOL /nc/remote.php/dav/photos/alice/albums/Zomer%20%231%20%C3%A9", server.takeRequest().run { "$method ${url.encodedPath}" })
        answer(201)
        client.renameAlbum(account, "/nc/remote.php/dav/photos/alice/albums/A/", "B")
        assertEquals("${account.baseUrl}/remote.php/dav/photos/alice/albums/B", server.takeRequest().headers["Destination"])
        for (name in listOf("", " ", "a/b", "..", "a\\b")) assertFalse(name, NextcloudClient.isValidAlbumName(name))
    }

    @Test
    fun `lists own and shared albums`() {
        val root = "/nc/remote.php/dav/photos/alice"
        answer(207, multistatus(response("$root/albums/", ""), response("$root/albums/Zee%20zon/", "<nc:nbItems>3</nc:nbItems><nc:last-photo>7</nc:last-photo>")))
        answer(207, multistatus(response("$root/sharedalbums/", ""), response("$root/sharedalbums/Reis%20(bob)/", "<nc:nbItems>0</nc:nbItems><nc:last-photo>-1</nc:last-photo>")))
        val albums = client.listAlbums(account)!!
        assertEquals(listOf("Zee zon", "Reis (bob)"), albums.map { it.name })
        assertEquals(listOf(false, true), albums.map { it.isShared })
        assertEquals(listOf("7", null), albums.map { it.coverId })
        answer(404)
        assertNull(client.listAlbums(account))
    }

    @Test
    fun `lists photos page by page, each once`() {
        fun file(id: Int, second: Int) = response(
            "/nc/remote.php/dav/files/alice/$id.jpg",
            "<oc:fileid>$id</oc:fileid><d:getetag>&quot;e$id&quot;</d:getetag><d:getcontenttype>image/jpeg</d:getcontenttype>" +
                "<d:getlastmodified>Thu, 01 Feb 2024 10:00:0$second GMT</d:getlastmodified>",
        )
        answer(207, multistatus(file(1, 9), file(2, 8)))
        answer(207, multistatus(file(2, 8), file(3, 8)))
        answer(207, multistatus(file(4, 7)))
        val seen = ArrayList<RemoteFile>()
        client.listMedia(account, "/Foto's & zo", pageSize = 2) { seen += it }
        assertEquals(listOf("1", "2", "3", "4"), seen.map { it.fileId })
        assertEquals("e1", seen.first().etag)
        assertTrue(server.takeRequest().body!!.utf8().contains("<d:href>/files/alice/Foto's &amp; zo</d:href>"))
    }

    @Test
    fun `an album's photos come by their own paths, newest first`() {
        fun file(id: Int, second: Int, type: String = "image/jpeg") = response(
            "/nc/remote.php/dav/files/alice/$id", "<oc:fileid>$id</oc:fileid><d:getcontenttype>$type</d:getcontenttype><d:getlastmodified>Thu, 01 Feb 2024 10:00:0$second GMT</d:getlastmodified>",
        )
        answer(207, multistatus(file(1, 1), file(2, 9), file(3, 5, "text/plain")))
        answer(207, multistatus(file(101, 5)))
        val files = client.listFilesById(account, (1..101).map(Int::toString))
        assertEquals(listOf("2", "101", "1"), files.map { it.fileId })
        assertTrue(files.all { "/dav/files/" in it.href })
        assertEquals(100, Regex("<oc:fileid/></d:prop><d:literal>").findAll(server.takeRequest().body!!.utf8()).count())
        assertFalse("<d:or>" in server.takeRequest().body!!.utf8())
        assertTrue(client.listFilesById(account, emptyList()).isEmpty())
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `scrolling past many previews never leaves the server with more than a few`() {
        val busy = java.util.concurrent.atomic.AtomicInteger()
        val most = java.util.concurrent.atomic.AtomicInteger()
        val served = java.util.concurrent.atomic.AtomicInteger()
        server.dispatcher = object : mockwebserver3.Dispatcher() {
            override fun dispatch(request: mockwebserver3.RecordedRequest): MockResponse {
                most.accumulateAndGet(busy.incrementAndGet(), ::maxOf)
                Thread.sleep(100) // As PHP does, it goes on when the client has gone.
                busy.decrementAndGet()
                served.incrementAndGet()
                return MockResponse(code = 200, body = "x")
            }
        }
        val done = java.util.concurrent.CountDownLatch(1)
        val factory = client.callFactory { account }
        fun enqueue(id: Int, onEnd: () -> Unit = {}) = factory.newCall(okhttp3.Request.Builder().url(client.previewUrl(account, "$id", "e", 256)).build()).apply {
            enqueue(object : okhttp3.Callback {
                override fun onFailure(call: okhttp3.Call, e: java.io.IOException) = onEnd()
                override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) = response.close().also { onEnd() }
            })
        }
        repeat(60) { id ->
            val call = enqueue(id)
            Thread.sleep(5)
            call.cancel()
        }
        enqueue(1000) { done.countDown() }
        assertTrue(done.await(10, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue("at once: $most", most.get() <= 3)
        assertTrue("served: $served", served.get() < 30)
    }

    @Test
    fun `credentials stay with the server`() {
        val other = MockWebServer().apply { start(); enqueue(MockResponse()) }
        val calls = client.callFactory { account }
        calls.newCall(Request.Builder().url("http://127.0.0.1:${other.port}/x").build()).execute().close()
        assertNull(other.takeRequest().headers["Authorization"])
        other.close()
        assertThrows(java.io.IOException::class.java) { client.listAlbumFiles(account, "https://elsewhere.example/remote.php/dav/photos/a/albums/A/") }
    }

    @Test
    fun `a downloaded original appears only when it is complete`() {
        val folder = kotlin.io.path.createTempDirectory().toFile()
        val target = java.io.File(folder, "1-e/a.jpg")
        val href = "/nc/remote.php/dav/files/alice/a.jpg"
        answer(404)
        assertThrows(NextcloudHttpException::class.java) { client.download(account, href, target) {} }
        answer(200, "x".repeat(200_000))
        assertThrows(IllegalStateException::class.java) { client.download(account, href, target) { error("stopped") } }
        assertTrue(folder.walk().none { it.isFile })
        var bytes = 0
        answer(200, "x".repeat(200_000))
        client.download(account, href, target) { bytes += it }
        assertEquals(200_000, bytes)
        assertEquals(200_000L, target.length())
        assertEquals(1, folder.walk().count { it.isFile })
        folder.deleteRecursively()
    }

    @Test
    fun `knows whether there is a trash bin`() {
        fun capabilities(files: String) = """{"ocs":{"data":{"capabilities":{$files}}}}"""
        answer(200, capabilities("\"files\":{\"undelete\":true}"))
        assertTrue(client.hasTrashBin(account))
        answer(200, capabilities("\"files\":{}"))
        assertFalse(client.hasTrashBin(account))
    }
}
