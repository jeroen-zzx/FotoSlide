package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.data.Duplicates
import io.github.jeroenzzx.fotoslide.data.Fingerprint
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.net.NextcloudAccount
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.NextcloudHttpException
import io.github.jeroenzzx.fotoslide.net.RemoteFile
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.awt.Color
import java.awt.GradientPaint
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

/**
 * What the app asks of a server, asked of a real one: it deletes and changes things there, so only ever point it at a
 * server made for this. Without FOTOSLIDE_TEST_SERVER it is skipped. It takes the accounts `tester` and `friend`, both
 * with the password in FOTOSLIDE_TEST_PASSWORD.
 */
class RealServerTest {
    private val address = System.getenv("FOTOSLIDE_TEST_SERVER").orEmpty()
    private val password = System.getenv("FOTOSLIDE_TEST_PASSWORD").orEmpty()
    private val account = NextcloudAccount(address, "tester", "tester", password)
    private val client = NextcloudClient()
    private val plain = OkHttpClient()
    private val folder = "/Test ${System.nanoTime()} é & co"

    @Before
    fun prepare() {
        assumeTrue(address.isNotEmpty())
        call("tester", "MKCOL", "remote.php/dav/files/tester$folder")
    }

    @After
    fun tidy() {
        if (address.isNotEmpty()) call("tester", "DELETE", "remote.php/dav/files/tester$folder")
    }

    private fun call(user: String, method: String, path: String, body: RequestBody? = null, taken: Long? = null): String {
        val url = address + "/" + path.replace(" ", "%20").replace("&", "%26")
        val request = Request.Builder().url(url).method(method, body)
            .header("Authorization", Credentials.basic(user, password)).header("OCS-APIRequest", "true")
        if (taken != null) request.header("X-OC-MTime", "$taken")
        return plain.newCall(request.build()).execute().use {
            assertTrue("$method $path: ${it.code}", it.isSuccessful)
            it.body.string()
        }
    }

    private fun picture(turned: Boolean, width: Int = 800, height: Int = 600): ByteArray {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply {
            paint = if (turned) GradientPaint(0f, 0f, Color.WHITE, 0f, height.toFloat(), Color.BLUE) else GradientPaint(0f, 0f, Color.BLACK, width.toFloat(), height.toFloat(), Color.ORANGE)
            fillRect(0, 0, width, height)
            color = Color.RED
            fillOval(width / 3, height / 4, width / 4, height / 3)
        }
        return ByteArrayOutputStream().also { ImageIO.write(image, "jpg", it) }.toByteArray()
    }

    private fun upload(name: String, bytes: ByteArray, taken: Long = 1_700_000_000) =
        call("tester", "PUT", "remote.php/dav/files/tester$folder/$name", bytes.toRequestBody(), taken)

    private fun list(): Map<String, RemoteFile> {
        val files = ArrayList<RemoteFile>()
        client.listMedia(account, folder, pageSize = 2) { files += it }
        return files.associateBy(RemoteFile::fileName)
    }

    @Test
    fun `signs in and knows the server`() {
        assertTrue(client.serverStatus(address).installed)
        assertEquals("tester", client.userId(account))
        assertTrue(client.hasTrashBin(account))
        val flow = client.startLogin(address)
        assertNull(client.pollLogin(address, flow))
        assertFalse(client.mustWipe(account))
        val refused = assertThrows(NextcloudHttpException::class.java) { client.userId(account.copy(appPassword = "wrong")) }
        assertEquals(401, refused.statusCode)
    }

    @Test
    fun `lists photos with their size, date and owner, page by page`() {
        for (number in 1..5) upload("photo $number.jpg", picture(false), 1_700_000_000L + number / 2)
        upload("notes.txt", "text".toByteArray())
        val files = list()
        assertEquals((1..5).map { "photo $it.jpg" }.toSet(), files.keys)
        val file = files.getValue("photo 4.jpg")
        assertEquals(1_700_000_002_000, file.originalDateTimeMillis ?: file.lastModifiedMillis)
        assertEquals(800 to 600, file.width to file.height)
        assertTrue(file.isOwn)
        assertEquals(setOf(file.fileId), client.listFilesById(account, listOf(file.fileId)).map(RemoteFile::fileId).toSet())
    }

    @Test
    fun `a photo someone else shared is not the user's own`() {
        val name = "shared${System.nanoTime()}.jpg"
        call("friend", "PUT", "remote.php/dav/files/friend/$name", picture(true).toRequestBody())
        val form = FormBody.Builder().add("path", "/$name").add("shareType", "0").add("shareWith", "tester").add("permissions", "31").build()
        call("friend", "POST", "ocs/v2.php/apps/files_sharing/api/v1/shares", form)
        val files = ArrayList<RemoteFile>()
        client.listMedia(account, "/") { files += it }
        assertFalse(files.single { it.fileName == name }.isOwn)
        call("friend", "DELETE", "remote.php/dav/files/friend/$name")
    }

    @Test
    fun `albums are made, filled, renamed and removed, and the photos stay`() {
        upload("a & b.jpg", picture(false))
        val photo = list().values.single()
        val name = "Zee & zon ${System.nanoTime()}"
        client.createAlbum(account, name)
        fun album(name: String) = client.listAlbums(account)!!.single { it.name == name }
        client.addToAlbum(account, photo.href, album(name).href)
        client.addToAlbum(account, photo.href, album(name).href)
        assertEquals(1, album(name).itemCount)
        assertEquals(photo.fileId, album(name).coverId)
        assertEquals(photo.fileId, client.listAlbumFiles(account, album(name).href).single().fileId)
        client.renameAlbum(account, album(name).href, "$name 2")
        client.removeFromAlbum(account, album("$name 2").href, photo.fileId, photo.fileName)
        assertEquals(0, album("$name 2").itemCount)
        client.deleteAlbum(account, album("$name 2").href)
        assertTrue(client.listAlbums(account)!!.none { it.name.startsWith(name) })
        assertEquals(photo.fileId, list().values.single().fileId)
    }

    @Test
    fun `deletes only the version the user saw`() {
        upload("a.jpg", picture(false))
        val seen = list().values.single()
        Thread.sleep(1100)
        upload("a.jpg", picture(true), 1_700_000_100)
        val refused = assertThrows(NextcloudHttpException::class.java) { client.deleteFile(account, seen.href, seen.etag) }
        assertEquals(412, refused.statusCode)
        val now = list().values.single()
        client.deleteFile(account, now.href, now.etag)
        assertTrue(list().isEmpty())
    }

    @Test
    fun `downloads an original`() {
        val bytes = picture(false)
        upload("a.jpg", bytes)
        val target = File.createTempFile("original", ".jpg").also(File::delete)
        client.download(account, list().values.single().href, target) { }
        assertTrue(bytes.contentEquals(target.readBytes()))
        target.delete()
    }

    @Test
    fun `finds duplicates by the server's own previews`() {
        val bytes = picture(false)
        upload("IMG_0001.jpg", bytes)
        upload("IMG_0001 (1).jpg", bytes, 1_600_000_000)
        upload("IMG_0002.jpg", picture(true))
        upload("IMG_0003.jpg", picture(false, 400, 300), 1_700_000_001)
        val entries = list().values.map {
            MediaEntry(Source.CLOUD, it.fileId, it.href, it.fileName, it.mimeType, it.originalDateTimeMillis ?: it.lastModifiedMillis, it.sizeBytes, it.etag, width = it.width, height = it.height)
        }
        val calls = client.callFactory { account }
        val prints = entries.associate { entry ->
            val request = Request.Builder().url(client.previewUrl(account, entry.id, entry.etag, MainViewModel.THUMBNAIL)).build()
            val image = calls.newCall(request).execute().use { ImageIO.read(ByteArrayInputStream(it.body.bytes())) }
            entry.id to Fingerprint.of(image.getRGB(0, 0, image.width, image.height, null, 0, image.width), image.width, image.height)
        }
        val group = Duplicates.candidates(entries).flatMap { set -> Duplicates.groups(set) { prints[it.id] } }.single()
        assertEquals(setOf("IMG_0001.jpg", "IMG_0001 (1).jpg", "IMG_0003.jpg"), group.entries.map { it.name }.toSet())
        assertEquals("IMG_0001.jpg", Duplicates.ranked(group.entries) { false }.first().name)
    }

    @Test
    fun `makes a favourite and takes it back`() {
        upload("a & b.jpg", picture(false))
        upload("c.jpg", picture(true))
        val photo = list().getValue("a & b.jpg")
        assertFalse(photo.isFavorite)
        fun favorites() = client.listFavorites(account).map(RemoteFile::fileId).toSet()
        val before = favorites()
        client.setFavorite(account, photo.href, true)
        val listed = list()
        assertTrue(listed.getValue("a & b.jpg").isFavorite)
        assertEquals("the file itself doesn't change", photo.etag, listed.getValue("a & b.jpg").etag)
        assertFalse(listed.getValue("c.jpg").isFavorite)
        assertEquals(before + photo.fileId, favorites())
        client.setFavorite(account, photo.href, false)
        assertEquals(before, favorites())
        val missing = assertThrows(NextcloudHttpException::class.java) { client.setFavorite(account, photo.href.replace("%26", "x"), true) }
        assertEquals(404, missing.statusCode)
    }

    @Test
    fun `fetches only the start of a file`() {
        val bytes = picture(false)
        upload("a.jpg", bytes)
        val href = list().values.single().href
        assertTrue(bytes.copyOf(1000).contentEquals(client.start(account, href, 1000)))
        assertTrue(bytes.contentEquals(client.start(account, href, 10_000_000)))
    }
}
