package io.github.jeroenzzx.fotoslide

import android.app.Application
import android.content.Intent
import android.content.IntentSender
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import io.github.jeroenzzx.fotoslide.data.Album
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhoneMedia
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Staged
import io.github.jeroenzzx.fotoslide.data.Step
import io.github.jeroenzzx.fotoslide.net.CloudAlbum
import io.github.jeroenzzx.fotoslide.net.CredentialStore
import io.github.jeroenzzx.fotoslide.net.LoginFlow
import io.github.jeroenzzx.fotoslide.net.NextcloudAccount
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.NextcloudHttpException
import io.github.jeroenzzx.fotoslide.net.PlainHttpNotAllowedException
import io.github.jeroenzzx.fotoslide.net.RemoteFile
import io.github.jeroenzzx.fotoslide.net.ServerApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import javax.net.ssl.SSLException

/** A message for the user, as a string resource. */
data class Message(val text: Int, val argument: Int? = null)

sealed interface SignIn {
    data object Idle : SignIn
    data object Busy : SignIn
    /** The user approves the app at [url], in their browser. */
    data class Waiting(val url: String) : SignIn
}

data class Progress(val done: Int, val total: Int)

data class UiState(
    val account: CredentialStore.SavedAccount? = null,
    val signIn: SignIn = SignIn.Idle,
    val source: Source = Source.CLOUD,
    val folder: String = "/",
    val onlyUnsorted: Boolean = true,
    val advance: Boolean = true,
    val session: SortSession = SortSession(),
    val albums: List<Album> = emptyList(),
    val hasAlbums: Boolean = true,
    val loading: Boolean = false,
    /** Where the user was last time in this folder. */
    val resumeId: String? = null,
    val message: Message? = null,
    val progress: Progress? = null,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as FotoSlideApp
    private val client: NextcloudClient = app.client
    private val credentials = app.credentials
    private val phone = PhoneMedia(application)
    private val preferences = application.getSharedPreferences("settings", 0)
    private val stagedFile = File(application.filesDir, "staged.json")

    private val mutable = MutableStateFlow(initialState())
    val state: StateFlow<UiState> = mutable.asStateFlow()

    private var loadJob: Job? = null
    private var signInJob: Job? = null

    /** Album changes go to the server one by one, in the order the user made them. */
    private val changes = Channel<AlbumChange>(Channel.UNLIMITED)

    private data class AlbumChange(val entry: MediaEntry, val albumId: String, val add: Boolean)

    init {
        viewModelScope.launch { for (change in changes) apply(change) }
        // What is staged survives the app being closed; nothing is deleted or moved until confirmed.
        viewModelScope.launch {
            state.map { it.session.staged }.distinctUntilChanged().drop(1).collect { staged ->
                withContext(Dispatchers.IO) {
                    val temporary = File(stagedFile.path + ".new")
                    temporary.writeText(staged.toJson())
                    temporary.renameTo(stagedFile)
                }
            }
        }
        load()
    }

    private fun initialState(): UiState {
        val source = Source.valueOf(preferences.getString(KEY_SOURCE, null) ?: Source.CLOUD.name)
        val staged = runCatching { Staged.fromJson(stagedFile.readText()) }.getOrDefault(Staged())
        return UiState(
            account = credentials.account(),
            source = source,
            folder = folderFor(source),
            onlyUnsorted = preferences.getBoolean(KEY_UNSORTED, true),
            advance = preferences.getBoolean(KEY_ADVANCE, true),
            session = SortSession(staged = staged),
        )
    }

    private fun folderFor(source: Source): String = when (source) {
        Source.CLOUD -> preferences.getString(KEY_CLOUD_FOLDER, null) ?: "/"
        Source.PHONE -> preferences.getString(KEY_PHONE_FOLDER, null) ?: PhoneMedia.CAMERA
    }

    // --- Signing in ---

    fun startSignIn(typed: String) {
        signInJob?.cancel()
        val url = ServerApi.normalizeServerUrl(typed) ?: return show(Message(R.string.error_address))
        signInJob = viewModelScope.launch {
            mutable.update { it.copy(signIn = SignIn.Busy) }
            attempt {
                val status = withContext(Dispatchers.IO) { client.serverStatus(url) }
                if (!status.installed || status.maintenance) {
                    show(Message(if (status.maintenance) R.string.error_maintenance else R.string.error_not_nextcloud))
                    return@attempt
                }
                val flow = withContext(Dispatchers.IO) { client.startLogin(url) }
                mutable.update { it.copy(signIn = SignIn.Waiting(flow.loginUrl)) }
                poll(url, flow)
            }
            mutable.update { it.copy(signIn = SignIn.Idle) }
        }
    }

    private suspend fun poll(url: String, flow: LoginFlow) {
        val deadline = SystemClock.elapsedRealtime() + LOGIN_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            delay(POLL_INTERVAL_MS)
            // A failed poll, say while the app is in the background, is simply tried again.
            val grant = withContext(Dispatchers.IO) { runCatching { client.pollLogin(url, flow) }.getOrNull() } ?: continue
            mutable.update { it.copy(signIn = SignIn.Busy) }
            withContext(Dispatchers.IO) {
                val account = NextcloudAccount(ServerApi.chooseBaseUrl(url, grant.server), grant.loginName, grant.loginName, grant.appPassword)
                credentials.save(account.copy(userId = client.userId(account)))
            }
            mutable.update { it.copy(account = credentials.account()) }
            chooseSource(Source.CLOUD)
            // The browser tab lies on top of the app; this closes it.
            app.startActivity(
                Intent(app, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            )
            return
        }
        show(Message(R.string.error_expired))
    }

    fun cancelSignIn() {
        signInJob?.cancel()
        mutable.update { it.copy(signIn = SignIn.Idle) }
    }

    fun signOut() {
        loadJob?.cancel()
        val account = credentials.load()
        credentials.clear()
        preferences.edit { remove(KEY_CLOUD_FOLDER).remove(resumeKey(Source.CLOUD)) }
        mutable.update { it.copy(account = null, albums = emptyList(), folder = folderFor(it.source), session = SortSession(staged = it.session.staged)) }
        viewModelScope.launch(Dispatchers.IO) {
            account?.let { runCatching { client.revokeAppPassword(it) } }
            SingletonImageLoader.get(app).run { memoryCache?.clear(); diskCache?.clear() }
        }
    }

    // --- Settings ---

    fun chooseSource(source: Source) {
        preferences.edit { putString(KEY_SOURCE, source.name) }
        mutable.update { it.copy(source = source, folder = folderFor(source)) }
        load()
    }

    fun chooseFolder(folder: String) {
        val source = state.value.source
        preferences.edit {
            putString(if (source == Source.CLOUD) KEY_CLOUD_FOLDER else KEY_PHONE_FOLDER, folder)
            remove(resumeKey(source))
        }
        mutable.update { it.copy(folder = folder) }
        load()
    }

    fun setOnlyUnsorted(value: Boolean) {
        preferences.edit { putBoolean(KEY_UNSORTED, value) }
        mutable.update { it.copy(onlyUnsorted = value) }
        load()
    }

    fun setAdvance(value: Boolean) {
        preferences.edit { putBoolean(KEY_ADVANCE, value) }
        mutable.update { it.copy(advance = value) }
    }

    fun messageShown() = mutable.update { it.copy(message = null) }

    /** Remembers the photo the user swiped to. */
    fun reached(entry: MediaEntry) {
        preferences.edit { putString(resumeKey(entry.source), entry.id) }
        mutable.update { it.copy(resumeId = null) }
    }

    private fun resumeKey(source: Source) = "resume_${source.name}"

    // --- Loading ---

    fun load() {
        loadJob?.cancel()
        val now = state.value
        mutable.update {
            it.copy(
                session = SortSession(staged = it.session.staged),
                albums = emptyList(),
                hasAlbums = true,
                loading = true,
                resumeId = preferences.getString(resumeKey(now.source), null),
            )
        }
        loadJob = viewModelScope.launch {
            attempt {
                if (now.source == Source.PHONE) loadPhone(now.folder) else credentials.load()?.let { loadCloud(it, now) }
            }
            mutable.update { it.copy(loading = false) }
        }
    }

    private suspend fun loadPhone(folder: String) {
        val all = withContext(Dispatchers.IO) { phone.list() }
        val albums = PhoneMedia.albums(all, preferences.getStringSet(KEY_CREATED, null).orEmpty())
        mutable.update { it.copy(albums = albums, session = it.session.append(all.filter { file -> folder == "/" || file.folder == folder })) }
    }

    private suspend fun loadCloud(account: NextcloudAccount, now: UiState) {
        refreshAlbums(account)
        val sorted = if (now.onlyUnsorted) state.value.session.members.values.flatten().toHashSet() else emptySet()
        withContext(Dispatchers.IO) {
            client.listMedia(account, now.folder) { batch ->
                // The listing itself can't be interrupted; this drops it when the user moved on.
                ensureActive()
                val entries = batch.filter { !it.isHidden && it.fileId !in sorted }.map(::entry)
                mutable.update { it.copy(session = it.session.append(entries)) }
            }
        }
    }

    private suspend fun refreshAlbums(account: NextcloudAccount) {
        val found: List<CloudAlbum>? = withContext(Dispatchers.IO) { client.listAlbums(account) }
        val limit = Semaphore(PARALLEL_LISTINGS)
        val members = coroutineScope {
            found.orEmpty().map { album ->
                async(Dispatchers.IO) {
                    val files = if (album.itemCount == 0) emptyList() else limit.withPermit { client.listAlbumFiles(account, album.href) }
                    album.href to files.mapTo(HashSet(), RemoteFile::fileId)
                }
            }.awaitAll().toMap()
        }
        mutable.update { current ->
            current.copy(
                albums = found.orEmpty().map { Album(it.href, it.name, it.itemCount, it.coverId, it.isShared) }.sortedBy { it.name.lowercase() },
                hasAlbums = found != null,
                session = current.session.copy(members = members),
            )
        }
    }

    private fun entry(file: RemoteFile) = MediaEntry(
        source = Source.CLOUD,
        id = file.fileId,
        location = file.href,
        name = file.fileName,
        mimeType = file.mimeType,
        dateMillis = file.originalDateTimeMillis ?: file.lastModifiedMillis,
        sizeBytes = file.sizeBytes,
        etag = file.etag,
    )

    suspend fun cloudFolders(folder: String): List<String> {
        val account = credentials.load() ?: return emptyList()
        return attempt { withContext(Dispatchers.IO) { client.listChildFolders(account, folder).map { it.name } } }.orEmpty()
    }

    suspend fun phoneFolders(): List<String> = attempt {
        withContext(Dispatchers.IO) { phone.list().mapTo(sortedSetOf(), MediaEntry::folder).toList() }
    }.orEmpty()

    suspend fun albumFiles(album: Album): List<MediaEntry> {
        val account = credentials.load() ?: return emptyList()
        return attempt {
            withContext(Dispatchers.IO) {
                client.listAlbumFiles(account, album.id).filterNot(RemoteFile::isHidden).map(::entry)
                    .map { it.copy(name = it.name.removePrefix("${it.id}-")) }
            }
        }.orEmpty()
    }

    // --- Sorting ---

    fun trash(entry: MediaEntry) = mutable.update { it.copy(session = it.session.trash(entry)) }

    fun restore(entry: MediaEntry) = mutable.update { it.copy(session = it.session.restore(entry)) }

    /** Drops a planned move: the file stays where it is. */
    fun keepInPlace(entry: MediaEntry) = mutable.update {
        val staged = it.session.staged
        it.copy(session = it.session.copy(staged = staged.copy(moves = staged.moves - entry)))
    }

    /** Puts the photo in the album or takes it out; true when it went in. */
    fun toggle(entry: MediaEntry, albumId: String): Boolean {
        mutable.update { it.copy(session = it.session.toggle(entry, albumId)) }
        val inside = albumId in state.value.session.albumsOf(entry)
        if (entry.source == Source.CLOUD) changes.trySend(AlbumChange(entry, albumId, inside))
        return inside
    }

    /** Takes back the last step and returns the photo it was about. */
    fun undo(): MediaEntry? {
        val step = state.value.session.steps.lastOrNull() ?: return null
        mutable.update { it.copy(session = it.session.undo()) }
        when (step) {
            is Step.Added -> changes.trySend(AlbumChange(step.entry, step.albumId, add = false))
            is Step.Removed -> changes.trySend(AlbumChange(step.entry, step.albumId, add = true))
            is Step.Trashed, is Step.MoveChanged -> Unit
        }
        return step.entry
    }

    private suspend fun apply(change: AlbumChange) {
        val account = credentials.load() ?: return
        attempt(onFailure = {
            mutable.update { it.copy(session = it.session.member(change.entry, change.albumId, !change.add)) }
        }) {
            withContext(Dispatchers.IO) {
                if (change.add) client.addToAlbum(account, change.entry.location, change.albumId)
                else client.removeFromAlbum(account, change.albumId, change.entry.id, change.entry.name)
            }
        }
    }

    // --- Albums ---

    /** Makes an album, and puts [entry] in it when there is one. */
    fun createAlbum(name: String, entry: MediaEntry?) {
        val clean = name.trim()
        if (!NextcloudClient.isValidAlbumName(clean)) return show(Message(R.string.error_other))
        if (state.value.albums.any { !it.isShared && it.name.equals(clean, ignoreCase = true) }) return show(Message(R.string.error_album_exists))
        viewModelScope.launch {
            attempt {
                val id = if (state.value.source == Source.PHONE) {
                    val folder = "Pictures/$clean/"
                    preferences.edit { putStringSet(KEY_CREATED, preferences.getStringSet(KEY_CREATED, null).orEmpty() + folder) }
                    mutable.update { it.copy(albums = (it.albums + Album(folder, clean, 0, null)).sortedBy { album -> album.name.lowercase() }) }
                    folder
                } else {
                    val account = credentials.load() ?: return@attempt
                    withContext(Dispatchers.IO) { client.createAlbum(account, clean) }
                    refreshAlbums(account)
                    state.value.albums.firstOrNull { !it.isShared && it.name == clean }?.id
                }
                if (id != null && entry != null) toggle(entry, id)
            }
        }
    }

    fun renameAlbum(album: Album, name: String) = changeAlbum { client.renameAlbum(it, album.id, name.trim()) }

    fun deleteAlbum(album: Album) = changeAlbum { client.deleteAlbum(it, album.id) }

    private fun changeAlbum(change: (NextcloudAccount) -> Unit) {
        val account = credentials.load() ?: return
        viewModelScope.launch {
            attempt {
                withContext(Dispatchers.IO) { change(account) }
                // Steps may name an album that is gone now, so the list starts afresh.
                load()
            }
        }
    }

    /** Takes photos out of an album; they stay in Nextcloud. */
    suspend fun removeFromAlbum(album: Album, entries: List<MediaEntry>): Boolean {
        val account = credentials.load() ?: return false
        val done = attempt {
            withContext(Dispatchers.IO) { entries.forEach { client.removeFromAlbum(account, album.id, it.id, it.name) } }
            true
        }
        attempt { refreshAlbums(account) }
        return done == true
    }

    // --- Deleting and moving, after the user confirmed ---

    /** Whether the server keeps deleted files in a trash bin; false as well when it doesn't say. */
    suspend fun hasTrashBin(): Boolean {
        val account = credentials.load() ?: return false
        return withContext(Dispatchers.IO) { runCatching { client.hasTrashBin(account) }.getOrDefault(false) }
    }

    fun deleteFromCloud(entries: List<MediaEntry>) {
        val account = credentials.load() ?: return
        if (state.value.progress != null) return
        viewModelScope.launch {
            var failed = 0
            entries.forEachIndexed { index, entry ->
                mutable.update { it.copy(progress = Progress(index, entries.size)) }
                try {
                    withContext(Dispatchers.IO) { client.deleteFile(account, entry.location, entry.etag) }
                    mutable.update { it.copy(session = it.session.finished(listOf(entry))) }
                } catch (_: IOException) {
                    failed++
                }
            }
            mutable.update { it.copy(progress = null, message = if (failed > 0) Message(R.string.some_failed, failed) else null) }
        }
    }

    /** Android's own question before phone files go to its trash. */
    fun phoneTrashRequest(entries: List<MediaEntry>): IntentSender =
        MediaStore.createTrashRequest(app.contentResolver, entries.map { it.location.toUri() }, true).intentSender

    fun phoneMoveRequest(entries: List<MediaEntry>): IntentSender =
        MediaStore.createWriteRequest(app.contentResolver, entries.map { it.location.toUri() }).intentSender

    fun phoneTrashed(entries: List<MediaEntry>) = mutable.update { it.copy(session = it.session.finished(entries)) }

    fun movePhoneFiles(moves: Map<MediaEntry, String>) {
        viewModelScope.launch {
            val moved = withContext(Dispatchers.IO) { moves.filter { (entry, folder) -> phone.move(entry, folder) }.keys }
            val failed = moves.size - moved.size
            mutable.update {
                it.copy(session = it.session.finished(moved), message = if (failed > 0) Message(R.string.some_failed, failed) else null)
            }
        }
    }

    // --- Links for showing files ---

    fun preview(entry: MediaEntry, sizePx: Int): Any? = when (entry.source) {
        Source.PHONE -> entry.location.toUri()
        Source.CLOUD -> preview(entry.id, entry.etag, sizePx)
    }

    private fun preview(fileId: String, etag: String, sizePx: Int): Any? =
        credentials.load()?.let { client.previewUrl(it, fileId, etag, sizePx) }

    fun cover(album: Album): Any? = when {
        album.cover == null -> null
        album.id.startsWith("/") -> preview(album.cover, "", THUMBNAIL)
        else -> album.cover.toUri()
    }

    fun original(entry: MediaEntry): String? = when (entry.source) {
        Source.PHONE -> entry.location
        Source.CLOUD -> credentials.load()?.let { client.fileUrl(it, entry.location) }
    }

    fun videoCalls() = client.callFactory(credentials::load)

    // --- Failures ---

    fun show(message: Message) = mutable.update { it.copy(message = message) }

    private suspend fun <T> attempt(onFailure: () -> Unit = {}, block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onFailure()
        show(describe(e))
        null
    }

    private fun describe(error: Exception): Message = when (error) {
        is UnknownHostException -> Message(R.string.error_host)
        is SSLException, is CertificateException -> Message(R.string.error_certificate)
        is PlainHttpNotAllowedException -> Message(R.string.error_http)
        is JSONException -> Message(R.string.error_not_nextcloud)
        is NextcloudHttpException -> when (error.statusCode) {
            401 -> Message(R.string.error_signed_out)
            403 -> Message(R.string.error_forbidden)
            else -> Message(R.string.error_server, error.statusCode)
        }
        is IOException -> Message(R.string.error_unreachable)
        else -> Message(R.string.error_other)
    }

    companion object {
        const val THUMBNAIL = 256
        private const val PARALLEL_LISTINGS = 3
        private const val LOGIN_TIMEOUT_MS = 20L * 60 * 1000
        private const val POLL_INTERVAL_MS = 2000L
        private const val KEY_SOURCE = "source"
        private const val KEY_CLOUD_FOLDER = "cloud_folder"
        private const val KEY_PHONE_FOLDER = "phone_folder"
        private const val KEY_UNSORTED = "only_unsorted"
        private const val KEY_ADVANCE = "advance"
        private const val KEY_CREATED = "created_folders"
    }
}
