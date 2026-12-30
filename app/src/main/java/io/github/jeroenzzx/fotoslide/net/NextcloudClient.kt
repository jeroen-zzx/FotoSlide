// Adapted from nc-media-provider, Copyright (c) 2026 Keith Vassallo, MIT License.
// See third_party/nc-media-provider-LICENSE.txt.
package io.github.jeroenzzx.fotoslide.net

import io.github.jeroenzzx.fotoslide.BuildConfig
import okhttp3.Call
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSource
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.util.concurrent.TimeUnit

class NextcloudHttpException(val statusCode: Int) : IOException("Server returned HTTP $statusCode")

/** Plain HTTP to a server outside the local network: refused before anything is sent. */
class PlainHttpNotAllowedException : IOException("Plain HTTP is allowed only for servers on your local network")

/** An album in Nextcloud Photos: the user's own, or one shared with them. */
data class CloudAlbum(
    /** Percent-encoded path ending in '/', which is also what identifies the album. */
    val href: String,
    val name: String,
    val itemCount: Int,
    val coverId: String?,
    val isShared: Boolean,
)

/** Blocking calls to one Nextcloud server; run them on an I/O dispatcher. */
class NextcloudClient {
    /** Called, on any thread, when the server refuses a signed-in request. */
    @Volatile var onRefused: () -> Unit = {}

    private val client = OkHttpClient.Builder()
        // Credentials go only to the configured server's origin, never to a redirect elsewhere.
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            if (!request.url.isHttps) {
                val address = chain.connection()?.route()?.socketAddress?.address
                if (address == null || !isLocalNetworkAddress(address)) throw PlainHttpNotAllowedException()
            }
            val auth = request.tag(ServerAuth::class.java)
            val authenticated = request.newBuilder().removeHeader("Authorization").apply {
                if (auth != null && request.url.hasSameOrigin(auth.origin)) header("Authorization", auth.credentials)
            }.build()
            chain.proceed(authenticated).also {
                if ((it.code == 401 || it.code == 403) && authenticated.header("Authorization") != null) onRefused()
            }
        }
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val previews = PreviewCalls(client)

    // --- Signing in ---

    fun serverStatus(baseUrl: String): ServerStatus {
        val request = Request.Builder().url(baseUrl.toHttpUrl().newBuilder().addPathSegment("status.php").build())
        return client.newCall(request.header("User-Agent", USER_AGENT).build()).execute().use { response ->
            if (!response.isSuccessful) throw response.toException()
            ServerApi.parseStatus(response.body.string())
        }
    }

    /** Starts Login Flow v2; the app password is named after the User-Agent. */
    fun startLogin(baseUrl: String): LoginFlow {
        val request = Request.Builder()
            .url(baseUrl.toHttpUrl().newBuilder().addPathSegments("index.php/login/v2").build())
            .post(FormBody.Builder().build())
            .header("User-Agent", LOGIN_USER_AGENT)
        return client.newCall(request.build()).execute().use { response ->
            if (!response.isSuccessful) throw response.toException()
            ServerApi.parseLoginFlow(response.body.string())
        }
    }

    /** The grant once the user has approved this app, or null while they haven't yet. */
    fun pollLogin(baseUrl: String, flow: LoginFlow): LoginGrant? {
        val url = ServerApi.pollUrl(baseUrl, flow.pollEndpoint) ?: throw IOException("Unusable poll address from the server")
        val request = Request.Builder().url(url).post(FormBody.Builder().add("token", flow.token).build())
        return client.newCall(request.header("User-Agent", LOGIN_USER_AGENT).build()).execute().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw response.toException()
                else -> ServerApi.parseLoginGrant(response.body.string())
            }
        }
    }

    /** The user ID WebDAV paths use; the login name may be an email address. */
    fun userId(account: NextcloudAccount): String = getJson(account, "ocs/v2.php/cloud/user", ServerApi::parseUserId)

    /** Whether deleted files go to a trash bin. Without that app a delete is permanent. */
    fun hasTrashBin(account: NextcloudAccount): Boolean = getJson(account, "ocs/v2.php/cloud/capabilities") { json ->
        JSONObject(json).getJSONObject("ocs").getJSONObject("data").getJSONObject("capabilities")
            .optJSONObject("files")?.optBoolean("undelete", false) ?: false
    }

    /** Deletes this app's app password on the server, on sign-out. */
    fun revokeAppPassword(account: NextcloudAccount) =
        send(account, Request.Builder().url(account.dav("ocs/v2.php/core/apppassword")).delete())

    /** Whether the user asked, in Nextcloud's security settings, to wipe this device. */
    fun mustWipe(account: NextcloudAccount): Boolean = wipeCall(account, "check").use { response ->
        response.isSuccessful && ServerApi.parseWipe(response.body.string())
    }

    /** Tells the server the wipe is done, which also ends the app password. */
    fun wiped(account: NextcloudAccount) = wipeCall(account, "success").close()

    /** Signed in by the token alone: a password to be wiped is refused everywhere else. */
    private fun wipeCall(account: NextcloudAccount, step: String): Response = client.newCall(
        Request.Builder().url(account.dav("index.php/core/wipe/$step"))
            .post(FormBody.Builder().add("token", account.appPassword).build())
            .header("User-Agent", USER_AGENT).build(),
    ).execute()

    // --- Reading ---

    /** Photos and videos under [folder], newest first. [onBatch] sees them as they arrive. */
    fun listMedia(account: NextcloudAccount, folder: String, pageSize: Int = 1000, onBatch: (List<RemoteFile>) -> Unit) {
        listByModifiedWindows(listOf(folder), pageSize, onBatch) { path, filter, limit ->
            search(account, SearchRequest.body(account.userId, path, MIME_PREFIXES, filter, limit))
        }
    }

    /**
     * An album's photos and videos by their own paths, newest first. The album itself lists them by
     * album path, and deleting one of those only takes it out of the album. Files that others put in
     * a shared album have no path of the user's own, so they are left out.
     */
    fun listFilesById(account: NextcloudAccount, fileIds: Collection<String>): List<RemoteFile> =
        fileIds.chunked(IDS_PER_SEARCH).flatMap { search(account, SearchRequest.byId(account.userId, it)) }
            .filter { file -> MIME_PREFIXES.any(file.mimeType::startsWith) }
            .distinctBy(RemoteFile::fileId)
            .sortedByDescending(RemoteFile::lastModifiedMillis)

    /** Every photo and video the user marked as a favourite, newest first. */
    fun listFavorites(account: NextcloudAccount): List<RemoteFile> =
        search(account, SearchRequest.favorites(account.userId, "/", MIME_PREFIXES)).distinctBy(RemoteFile::fileId)

    private fun search(account: NextcloudAccount, body: String): List<RemoteFile> =
        multistatus(account, Request.Builder().url(account.dav("remote.php/dav/")).method("SEARCH", body.toRequestBody(XML))) {
            MultistatusParser.parse(it.body.byteStream())
        }

    fun listChildFolders(account: NextcloudAccount, folder: String): List<DavEntry> {
        val url = account.folderUrl(folder)
        val own = folderKey(url.encodedPath)
        return propfind(account, url, PropfindRequest.FOLDERS) { MultistatusParser.parseEntries(it.body.byteStream()) }
            .filter { it.isFolder && !it.isEncrypted && folderKey(it.href) != own }
            .sortedBy { it.name.lowercase() }
    }

    /** The user's own albums and those shared with them, or null when the Photos app isn't there. */
    fun listAlbums(account: NextcloudAccount): List<CloudAlbum>? {
        val albums = ArrayList<CloudAlbum>()
        for ((collection, shared) in listOf("albums" to false, "sharedalbums" to true)) {
            try {
                propfind(account, account.albumsUrl(collection), PropfindRequest.ALBUMS) {
                    MultistatusParser.parseAlbums(it.body.byteStream(), shared)
                }.mapTo(albums) { entry ->
                    CloudAlbum(
                        href = entry.href.trimEnd('/') + "/",
                        name = entry.name,
                        itemCount = entry.itemCount,
                        coverId = entry.lastPhotoId,
                        isShared = shared,
                    )
                }
            } catch (e: NextcloudHttpException) {
                if (e.statusCode !in listOf(404, 405, 501)) throw e
                return if (shared) albums else null
            }
        }
        return albums
    }

    /** The files in an album. Their hrefs are album paths: deleting one only takes it out of the album. */
    fun listAlbumFiles(account: NextcloudAccount, albumHref: String): List<RemoteFile> =
        propfind(account, account.resolve(albumHref), PropfindRequest.FILES) { MultistatusParser.parse(it.body.byteStream()) }

    /** Fetches an original. [target] only appears once it is complete; [onBytes] may throw to stop. */
    fun download(account: NextcloudAccount, fileHref: String, target: File, onBytes: (Int) -> Unit) {
        val part = File(target.path + ".part")
        try {
            execute(account, Request.Builder().url(account.resolve(fileHref))).use { response ->
                if (!response.isSuccessful) throw response.toException()
                target.parentFile?.mkdirs()
                part.outputStream().use { output ->
                    val input = response.body.byteStream()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        onBytes(count)
                    }
                }
            }
            if (!part.renameTo(target)) throw IOException("Could not keep the file")
        } finally {
            part.delete()
        }
    }

    /** The first [count] bytes of a file, or all of a smaller one. */
    fun start(account: NextcloudAccount, fileHref: String, count: Int): ByteArray =
        execute(account, Request.Builder().url(account.resolve(fileHref)).header("Range", "bytes=0-${count - 1}")).use { response ->
            if (!response.isSuccessful) throw response.toException()
            // A server that doesn't know ranges sends everything; then the rest is left unread.
            response.body.source().start(count)
        }

    // --- Changing ---

    fun setFavorite(account: NextcloudAccount, fileHref: String, on: Boolean) =
        execute(account, Request.Builder().url(account.resolve(fileHref)).method("PROPPATCH", favoriteBody(on).toRequestBody(XML))).use { response ->
            if (response.code != 207) throw response.toException()
            // The answer says for each property whether it worked.
            val refused = STATUS.findAll(response.body.string()).map { it.groupValues[1].toInt() }.firstOrNull { it !in 200..299 }
            if (refused != null) throw NextcloudHttpException(refused)
        }

    fun createAlbum(account: NextcloudAccount, name: String) =
        send(account, Request.Builder().url(account.albumUrl(name)).method("MKCOL", null))

    fun renameAlbum(account: NextcloudAccount, albumHref: String, name: String) = send(
        account,
        Request.Builder().url(account.resolve(albumHref)).method("MOVE", null)
            .header("Destination", account.albumUrl(name).toString())
            .header("Overwrite", "F"),
    )

    /** Deletes the album, not the photos in it. */
    fun deleteAlbum(account: NextcloudAccount, albumHref: String) {
        require(isAlbumPath(albumHref)) { "Not an album" }
        send(account, Request.Builder().url(account.resolve(albumHref)).delete())
    }

    /** Adds a file to an album. This only links it: the file stays in its folder. */
    fun addToAlbum(account: NextcloudAccount, fileHref: String, albumHref: String) {
        val source = account.resolve(fileHref)
        val destination = account.resolve(albumHref).newBuilder()
            .addEncodedPathSegment(source.encodedPathSegments.last(String::isNotEmpty)).build()
        // 409: the photo is in the album already.
        send(
            account,
            Request.Builder().url(source).method("COPY", null)
                .header("Destination", destination.toString()).header("Overwrite", "F"),
            alsoAccept = 409,
        )
    }

    /** Takes a file out of an album; Photos names album files `<fileid>-<name>`. */
    fun removeFromAlbum(account: NextcloudAccount, albumHref: String, fileId: String, fileName: String) {
        require(isAlbumPath(albumHref)) { "Not an album" }
        val url = account.resolve(albumHref).newBuilder().addPathSegment("$fileId-$fileName").build()
        send(account, Request.Builder().url(url).delete(), alsoAccept = 404)
    }

    /** Deletes a file, provided it is still the version the user saw ([etag]). */
    fun deleteFile(account: NextcloudAccount, fileHref: String, etag: String) {
        require("/remote.php/dav/files/" in fileHref && !fileHref.endsWith('/')) { "Not a file" }
        val request = Request.Builder().url(account.resolve(fileHref)).delete()
        if (etag.isNotEmpty()) request.header("If-Match", "\"$etag\"")
        send(account, request, alsoAccept = 404)
    }

    // --- Showing ---

    /** Signs image and video requests in, but only those to the account's own server. */
    fun callFactory(account: () -> NextcloudAccount?): Call.Factory = Call.Factory { request ->
        val current = account()
        // Originals and videos are plain downloads, which the server does stop when cancelled.
        val calls = if (request.url.encodedPath.endsWith("/core/preview")) previews else client
        calls.newCall(if (current == null) request else authenticated(request.newBuilder(), current).build())
    }

    fun fileUrl(account: NextcloudAccount, href: String): String = account.resolve(href).toString()

    /** A preview made by the server, which fits a [sizePx] box and is already rotated. */
    fun previewUrl(account: NextcloudAccount, fileId: String, etag: String, sizePx: Int): String =
        account.dav("index.php/core/preview").newBuilder()
            .addQueryParameter("fileId", fileId)
            .addQueryParameter("x", sizePx.toString())
            .addQueryParameter("y", sizePx.toString())
            .addQueryParameter("a", "1")
            .addQueryParameter("forceIcon", "0")
            .addQueryParameter("c", etag)
            .build().toString()

    // --- Plumbing ---

    private fun <T> getJson(account: NextcloudAccount, path: String, parse: (String) -> T): T {
        val url = account.dav(path).newBuilder().addQueryParameter("format", "json").build()
        return execute(account, Request.Builder().url(url).header("Accept", "application/json")).use { response ->
            if (!response.isSuccessful) throw response.toException()
            parse(response.body.string())
        }
    }

    private fun <T> propfind(account: NextcloudAccount, url: HttpUrl, body: String, parse: (Response) -> T): T =
        multistatus(account, Request.Builder().url(url).method("PROPFIND", body.toRequestBody(XML)).header("Depth", "1"), parse)

    private fun <T> multistatus(account: NextcloudAccount, request: Request.Builder, parse: (Response) -> T): T =
        execute(account, request.header("Accept", "application/xml")).use { response ->
            if (response.code != 207) throw response.toException()
            parse(response)
        }

    private fun send(account: NextcloudAccount, request: Request.Builder, alsoAccept: Int = 0) =
        execute(account, request).use { response ->
            // 207 answers a change that failed for some of it.
            if ((!response.isSuccessful || response.code == 207) && response.code != alsoAccept) throw response.toException()
        }

    private fun execute(account: NextcloudAccount, request: Request.Builder): Response =
        client.newCall(authenticated(request, account).build()).execute()

    private fun authenticated(request: Request.Builder, account: NextcloudAccount): Request.Builder = request
        .tag(ServerAuth::class.java, ServerAuth(account.server(), Credentials.basic(account.loginName, account.appPassword, Charsets.UTF_8)))
        .header("User-Agent", USER_AGENT)
        .header("OCS-APIRequest", "true")

    private fun Response.toException() = NextcloudHttpException(code)

    private fun NextcloudAccount.server(): HttpUrl = baseUrl.trimEnd('/').toHttpUrl()

    private fun NextcloudAccount.resolve(href: String): HttpUrl =
        server().resolve(href)?.takeIf { it.hasSameOrigin(server()) } ?: throw IOException("Unusable path from the server")

    private fun NextcloudAccount.dav(path: String): HttpUrl = server().newBuilder().addPathSegments(path).build()

    private fun NextcloudAccount.folderUrl(folder: String): HttpUrl = dav("remote.php/dav/files").newBuilder()
        .addPathSegment(userId)
        .apply { folder.split('/').filter(String::isNotEmpty).forEach(::addPathSegment) }
        .addPathSegment("")
        .build()

    private fun NextcloudAccount.albumsUrl(collection: String): HttpUrl =
        dav("remote.php/dav/photos").newBuilder().addPathSegment(userId).addPathSegment(collection).addPathSegment("").build()

    private fun NextcloudAccount.albumUrl(name: String): HttpUrl {
        require(isValidAlbumName(name)) { "Unusable album name" }
        return dav("remote.php/dav/photos").newBuilder().addPathSegment(userId).addPathSegment("albums").addPathSegment(name).build()
    }

    private fun HttpUrl.hasSameOrigin(other: HttpUrl): Boolean = scheme == other.scheme && host == other.host && port == other.port

    private data class ServerAuth(val origin: HttpUrl, val credentials: String)

    companion object {
        private const val IDS_PER_SEARCH = 100
        private val STATUS = Regex("""HTTP/[\d.]+ (\d{3})""")
        private val MIME_PREFIXES = listOf("image/", "video/")
        private val USER_AGENT = "FotoSlide/${BuildConfig.VERSION_NAME} Android"
        private const val LOGIN_USER_AGENT = "FotoSlide (Android)"
        private val XML = "application/xml; charset=utf-8".toMediaType()

        /** A name is one path segment, so it can't hold a slash or be a relative path. */
        fun isValidAlbumName(name: String): Boolean =
            name.isNotBlank() && name == name.trim() && '/' !in name && '\\' !in name && name != "." && name != ".."

        private fun isAlbumPath(href: String) =
            Regex("/remote\\.php/dav/photos/[^/]+/(albums|sharedalbums)/[^/]+/?$").containsMatchIn(href)
    }
}

/** The first [count] bytes, or all there is. */
internal fun BufferedSource.start(count: Int): ByteArray {
    request(count.toLong())
    return buffer.readByteArray(minOf(buffer.size, count.toLong()))
}

/** Private IPv4 ranges, loopback, link-local, IPv6 unique-local, and 100.64.0.0/10 (Tailscale). */
internal fun isLocalNetworkAddress(address: InetAddress): Boolean {
    if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isSiteLocalAddress) return true
    val bytes = address.address
    return when (address) {
        is Inet4Address -> (bytes[0].toInt() and 0xFF) == 100 && (bytes[1].toInt() and 0xC0) == 64
        is Inet6Address -> (bytes[0].toInt() and 0xFE) == 0xFC
        else -> false
    }
}
