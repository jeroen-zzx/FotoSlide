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
import io.github.jeroenzzx.fotoslide.data.AlbumCache
import io.github.jeroenzzx.fotoslide.data.DuplicateGroup
import io.github.jeroenzzx.fotoslide.data.Filter
import io.github.jeroenzzx.fotoslide.data.Kind
import io.github.jeroenzzx.fotoslide.data.MediaEntry
import io.github.jeroenzzx.fotoslide.data.PhoneMedia
import io.github.jeroenzzx.fotoslide.data.PhotoInfo
import io.github.jeroenzzx.fotoslide.data.Place
import io.github.jeroenzzx.fotoslide.data.ShareFiles
import io.github.jeroenzzx.fotoslide.data.Show
import io.github.jeroenzzx.fotoslide.data.SortSession
import io.github.jeroenzzx.fotoslide.data.Source
import io.github.jeroenzzx.fotoslide.data.Staged
import io.github.jeroenzzx.fotoslide.data.Step
import io.github.jeroenzzx.fotoslide.net.CloudAlbum
import io.github.jeroenzzx.fotoslide.net.CredentialStore
import io.github.jeroenzzx.fotoslide.net.Detour
import io.github.jeroenzzx.fotoslide.net.LoginFlow
import io.github.jeroenzzx.fotoslide.net.NextcloudAccount
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.NextcloudHttpException
import io.github.jeroenzzx.fotoslide.net.PlainHttpNotAllowedException
import io.github.jeroenzzx.fotoslide.net.RemoteFile
import io.github.jeroenzzx.fotoslide.net.ServerApi
import io.github.jeroenzzx.fotoslide.net.VideoStill
import io.github.jeroenzzx.fotoslide.net.start
import io.github.jeroenzzx.fotoslide.ui.AlbumList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okio.buffer
import okio.source
import org.json.JSONException
import java.io.File
import java.io.IOException
import java.net.UnknownHostException
import java.security.cert.CertificateException
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLException

/** A message for the user, as a string resource. */
data class Message(val text: Int, val argument: Int? = null)

sealed interface SignIn {
    data object Idle : SignIn
    data object Busy : SignIn
    /** The user approves the app at [url], in their browser. */
    data class Waiting(val url: String) : SignIn
    /** The server sends the user somewhere else than the address they typed. */
    data class Doubt(val detour: Detour) : SignIn
}

data class Progress(val done: Int, val total: Int)

/** Fetching originals to share. */
data class Fetching(val done: Int, val total: Int, /** Null when the sizes aren't known. */ val percent: Int?)

data class UiState(
    val account: CredentialStore.SavedAccount? = null,
    val signIn: SignIn = SignIn.Idle,
    val source: Source = Source.CLOUD,
    val folder: String = "/",
    val show: Show = Show.Unsorted,
    val filter: Filter = Filter(),
    /** Goes up with every new list of photos, so the screen starts at its first one. */
    val listing: Int = 0,
    /** Albums left out of the bar to sort with. */
    val hidden: Set<String> = emptySet(),
    val advance: Boolean = true,
    val session: SortSession = SortSession(),
    val albums: List<Album> = emptyList(),
    val hasAlbums: Boolean = true,
    /** Whether it is known what is in the albums. */
    val albumsReady: Boolean = false,
    val loading: Boolean = false,
    /** Where the user is, or was last time, in this choice of photos. */
    val place: Place? = null,
    val message: Message? = null,
    val progress: Progress? = null,
    /** Whether many photos are shown at once, or one to swipe. */
    val grid: Boolean = false,
    /** Album changes the server hasn't had yet. */
    val saving: Int = 0,
    val fetching: Fetching? = null,
    /** The share sheet to open, once everything is there. */
    val share: Intent? = null,
    /** Whether the user wants the app locked, and whether it is now. */
    val lock: Boolean = false,
    val locked: Boolean = false,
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
    private var shareJob: Job? = null
    private var answer: CompletableDeferred<Boolean>? = null
    private val checkingWipe = AtomicBoolean()
    private var wipeCheckedAt = 0L
    private var hiddenAt = 0L
    private val shareFiles = ShareFiles(application)
    private val finder = DuplicateFinder(application) { preview(it, THUMBNAIL) }
    val found: StateFlow<Found> = finder.state
    private var findJob: Job? = null
    val blur = BlurFinder(application, ::preview)
    private var blurJob: Job? = null
    private val albumCache = AlbumCache(File(app.filesDir, "albums.json"))
    private var albumsLoadedAt = 0L

    /** Changes go to the server one by one, in the order the user made them. */
    private val changes = Channel<Change>(Channel.UNLIMITED)

    /** Puts a photo in an album or takes it out; without an album it is about being a favourite. */
    private data class Change(val entry: MediaEntry, val albumId: String?, val add: Boolean)

    init {
        viewModelScope.launch {
            for (change in changes) {
                apply(change)
                mutable.update { it.copy(saving = it.saving - 1) }
            }
        }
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
        client.onRefused = ::checkWipe
        finder.reset(keptWhole(state.value.source))
        load()
        // With the phone's own photos nothing else would ask the server.
        if (state.value.source == Source.PHONE) viewModelScope.launch(Dispatchers.IO) {
            credentials.load()?.let { runCatching { client.userId(it) } }
        }
    }

    override fun onCleared() {
        client.onRefused = {}
    }

    private fun initialState(): UiState {
        val source = Source.valueOf(preferences.getString(KEY_SOURCE, null) ?: Source.CLOUD.name)
        val staged = runCatching { Staged.fromJson(stagedFile.readText()) }.getOrDefault(Staged())
        return UiState(
            account = credentials.account(),
            source = source,
            folder = folderFor(source),
            show = showFor(source),
            filter = Filter.from(preferences.getString(KEY_FILTER, null)),
            hidden = preferences.getStringSet(KEY_HIDDEN, null).orEmpty().toSet(),
            advance = preferences.getBoolean(KEY_ADVANCE, true),
            session = SortSession(staged = staged),
            grid = preferences.getBoolean(KEY_GRID, false),
            lock = preferences.getBoolean(KEY_LOCK, false),
            locked = preferences.getBoolean(KEY_LOCK, false),
        )
    }

    private fun showFor(source: Source): Show = Show.from(preferences.getString(showKey(source), null))

    private fun showKey(source: Source) = "show_${source.name}"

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
                val page = ServerApi.loginPage(url, flow.loginUrl) ?: return@attempt show(Message(R.string.error_login_page))
                val trusted = HashSet<Detour>()
                // The poll address gets to see the app password as well.
                for (address in listOfNotNull(page, ServerApi.pollUrl(url, flow.pollEndpoint))) {
                    if (!trusts(url, address, trusted)) return@attempt
                }
                mutable.update { it.copy(signIn = SignIn.Waiting(page.toString())) }
                poll(url, flow, trusted)
            }
            mutable.update { it.copy(signIn = SignIn.Idle) }
        }
    }

    /** Asks the user about an address other than the one they typed, once for each. */
    private suspend fun trusts(typed: String, address: HttpUrl, trusted: MutableSet<Detour>): Boolean {
        val detour = ServerApi.detour(typed, address) ?: return true
        if (detour in trusted) return true
        val asked = CompletableDeferred<Boolean>().also { answer = it }
        mutable.update { it.copy(signIn = SignIn.Doubt(detour)) }
        return asked.await().also { if (it) trusted += detour }
    }

    fun answerDoubt(goOn: Boolean) {
        answer?.complete(goOn)
    }

    private suspend fun poll(url: String, flow: LoginFlow, trusted: MutableSet<Detour>) {
        val deadline = SystemClock.elapsedRealtime() + LOGIN_TIMEOUT_MS
        while (SystemClock.elapsedRealtime() < deadline) {
            delay(POLL_INTERVAL_MS)
            // A failed poll, say while the app is in the background, is simply tried again.
            val grant = withContext(Dispatchers.IO) { runCatching { client.pollLogin(url, flow) }.getOrNull() } ?: continue
            mutable.update { it.copy(signIn = SignIn.Busy) }
            val server = ServerApi.chooseBaseUrl(url, grant.server)
            val account = NextcloudAccount(server, grant.loginName, grant.loginName, grant.appPassword)
            if (ServerApi.detour(url, server.toHttpUrl()) !in trusted + null) comeForward()
            if (!trusts(url, server.toHttpUrl(), trusted)) {
                withContext(Dispatchers.IO) { runCatching { client.revokeAppPassword(account.copy(baseUrl = url)) } }
                return
            }
            mutable.update { it.copy(signIn = SignIn.Busy) }
            withContext(Dispatchers.IO) {
                credentials.save(account.copy(userId = client.userId(account)))
            }
            mutable.update { it.copy(account = credentials.account()) }
            chooseSource(Source.CLOUD)
            comeForward()
            return
        }
        show(Message(R.string.error_expired))
    }

    /** The browser tab lies on top of the app; this closes it. */
    private fun comeForward() = app.startActivity(
        Intent(app, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
    )

    fun cancelSignIn() {
        signInJob?.cancel()
        mutable.update { it.copy(signIn = SignIn.Idle) }
    }

    fun signOut() {
        loadJob?.cancel()
        cancelShare()
        val account = credentials.load()
        credentials.clear()
        forgetPlaces(Source.CLOUD)
        albumCache.clear()
        saveHidden(state.value.hidden.filterNot { it.startsWith("/") }.toSet())
        preferences.edit { remove(KEY_CLOUD_FOLDER).remove(showKey(Source.CLOUD)).remove(keptKey(Source.CLOUD)) }
        stopFinding()
        finder.clear()
        blurJob?.cancel()
        blur.clear()
        mutable.update { it.copy(account = null, albums = emptyList(), folder = folderFor(it.source), show = showFor(it.source), session = SortSession(staged = it.session.staged)) }
        viewModelScope.launch(Dispatchers.IO) {
            account?.let { runCatching { client.revokeAppPassword(it) } }
            shareFiles.clear()
            SingletonImageLoader.get(app).run { memoryCache?.clear(); diskCache?.clear() }
        }
    }

    // --- Wiping from a distance ---

    /** A refused password may mean that the user had this device wiped, in Nextcloud's settings. */
    private fun checkWipe() {
        if (!checkingWipe.compareAndSet(false, true)) return
        viewModelScope.launch {
            try {
                val account = credentials.load() ?: return@launch
                // The server allows only a few of these questions.
                val now = SystemClock.elapsedRealtime()
                if (wipeCheckedAt != 0L && now - wipeCheckedAt < WIPE_CHECK_MILLIS) return@launch
                wipeCheckedAt = now
                val must = withContext(Dispatchers.IO) { runCatching { client.mustWipe(account) }.getOrDefault(false) }
                if (must) wipe(account)
            } finally {
                checkingWipe.set(false)
            }
        }
    }

    /** Leaves the app as new. The phone's own photos aren't the app's, so they stay. */
    private suspend fun wipe(account: NextcloudAccount) {
        loadJob?.cancel()
        shareJob?.cancel()
        findJob?.cancel()
        blurJob?.cancel()
        credentials.clear()
        preferences.edit(commit = true) { clear() }
        mutable.value = initialState().copy(session = SortSession(), message = Message(R.string.wiped))
        withContext(Dispatchers.IO) {
            stagedFile.delete()
            findJob?.join() // They write down what they saw when they stop.
            finder.clear()
            blurJob?.join()
            blur.clear()
            albumCache.clear()
            shareFiles.clear()
            SingletonImageLoader.get(app).run { memoryCache?.clear(); diskCache?.clear() }
            runCatching { client.wiped(account) }
        }
    }

    // --- Locking ---

    fun setLock(value: Boolean) {
        preferences.edit { putBoolean(KEY_LOCK, value) }
        mutable.update { it.copy(lock = value) }
    }

    fun unlocked() = mutable.update { it.copy(locked = false) }

    fun appHidden() {
        hiddenAt = SystemClock.elapsedRealtime()
    }

    /** Coming back right away, say from sharing a photo, doesn't lock the app. */
    fun appShown() {
        if (hiddenAt != 0L && SystemClock.elapsedRealtime() - hiddenAt > LOCK_AFTER_MILLIS) mutable.update { it.copy(locked = it.lock) }
    }

    // --- Settings ---

    fun chooseSource(source: Source) {
        preferences.edit { putString(KEY_SOURCE, source.name) }
        mutable.update { it.copy(source = source, folder = folderFor(source), show = showFor(source)) }
        stopFinding()
        load()
    }

    fun chooseFolder(folder: String) {
        val source = state.value.source
        preferences.edit { putString(if (source == Source.CLOUD) KEY_CLOUD_FOLDER else KEY_PHONE_FOLDER, folder) }
        mutable.update { it.copy(folder = folder) }
        stopFinding()
        load(keepAlbums = true)
    }

    fun choose(show: Show) {
        setShow(show)
        load(keepAlbums = true)
    }

    private fun setShow(show: Show) {
        preferences.edit { putString(showKey(state.value.source), show.save()) }
        mutable.update { it.copy(show = show) }
    }

    /** The photos are there already, so this asks the server nothing. */
    fun choose(filter: Filter) {
        if (filter == state.value.filter) return
        preferences.edit { putString(KEY_FILTER, filter.save()) }
        mutable.update { it.copy(filter = filter).run { copy(listing = listing + 1, place = savedPlace(this)) } }
        if (!state.value.loading) findBlurry()
    }

    /** Looks at the photos in the list, when only the blurred ones are to be shown. */
    private fun findBlurry() {
        val before = blurJob
        before?.cancel()
        blur.reset()
        if (state.value.filter.kind != Kind.BLURRY) return
        blurJob = viewModelScope.launch {
            before?.join()
            blur.search(state.value.session.visible)
        }
    }

    /** Puts albums in the bar or leaves them out; it changes nothing about the albums themselves. */
    fun setInBar(albumIds: Collection<String>, shown: Boolean) =
        saveHidden(if (shown) state.value.hidden - albumIds.toSet() else state.value.hidden + albumIds)

    private fun saveHidden(hidden: Set<String>) {
        preferences.edit { putStringSet(KEY_HIDDEN, hidden) }
        mutable.update { it.copy(hidden = hidden) }
    }

    fun setAdvance(value: Boolean) {
        preferences.edit { putBoolean(KEY_ADVANCE, value) }
        mutable.update { it.copy(advance = value) }
    }

    fun setGrid(value: Boolean) {
        preferences.edit { putBoolean(KEY_GRID, value) }
        mutable.update { it.copy(grid = value) }
    }

    fun messageShown() = mutable.update { it.copy(message = null) }

    /** Remembers the photo the user got to. At the newest one there is nothing to go back to: newer ones come first. */
    fun reached(entry: MediaEntry, isNewest: Boolean) {
        val place = if (isNewest) null else Place(entry)
        if (place == state.value.place) return
        if (state.value.filter.keepsPlace) preferences.edit { putString(placeKey(state.value), place?.save()) }
        mutable.update { it.copy(place = place) }
    }

    /** Each choice of photos has its own place to continue. */
    private fun placeKey(state: UiState) =
        "$PLACE${state.source.name}_${state.folder}_${state.show.save()}" + if (state.filter.kind == Kind.ALL) "" else "_${state.filter.kind.name}"

    private fun savedPlace(state: UiState): Place? = if (state.filter.keepsPlace) Place.from(preferences.getString(placeKey(state), null)) else null

    private fun forgetPlaces(source: Source) = preferences.edit {
        preferences.all.keys.filter { it.startsWith("$PLACE${source.name}") || it.startsWith("$ALBUM_PLACE${source.name}") }.forEach(::remove)
    }

    /** Where the user left a list of albums: the first one in view, or null at the start. */
    fun albumPlace(list: AlbumList): String? = preferences.getString(albumPlaceKey(list), null)

    fun keepAlbumPlace(list: AlbumList, albumId: String?) {
        if (albumId != albumPlace(list)) preferences.edit { putString(albumPlaceKey(list), albumId) }
    }

    private fun albumPlaceKey(list: AlbumList) = "$ALBUM_PLACE${state.value.source.name}_${list.name}"

    // --- Loading ---

    /** Lists the photos to sort. [keepAlbums] saves asking the server about every album again. */
    fun load(keepAlbums: Boolean = false, everything: Boolean = false) {
        val now = state.value
        // An interrupted load may not have got round to the albums.
        // Photos may have been sorted elsewhere since, so after a while the albums are asked for again.
        val keep = keepAlbums && now.albumsReady && SystemClock.elapsedRealtime() - albumsLoadedAt < ALBUMS_FRESH_MILLIS
        loadJob?.cancel()
        blurJob?.cancel()
        blur.reset()
        mutable.update {
            it.copy(
                albumsReady = keep,
                // What is a favourite is kept for the duplicates, which aren't listed again.
                session = it.session.copy(entries = emptyList(), steps = emptyList(), members = if (keep) it.session.members else emptyMap()),
                albums = if (keep) it.albums else emptyList(),
                hasAlbums = if (keep) it.hasAlbums else true,
                loading = true,
                listing = it.listing + 1,
                place = savedPlace(now),
            )
        }
        loadJob = viewModelScope.launch {
            attempt {
                if (now.source == Source.PHONE) loadPhone(now) else credentials.load()?.let { loadCloud(it, now, keep, everything) }
            }
            mutable.update { it.copy(loading = false) }
            findBlurry()
        }
    }

    private suspend fun loadPhone(now: UiState) {
        val all = withContext(Dispatchers.IO) { phone.list() }
        val albums = PhoneMedia.albums(all, preferences.getStringSet(KEY_CREATED, null).orEmpty())
        val show = existing(now.show, albums)
        mutable.update { it.copy(albums = albums, albumsReady = true, session = it.session.append(PhoneMedia.select(all, show, now.folder, albums))) }
    }

    /** The choice made earlier, or the unsorted photos when its album is gone. */
    private fun existing(show: Show, albums: List<Album>): Show {
        if (show !is Show.InAlbum || albums.any { it.id == show.albumId }) return show
        setShow(Show.Unsorted)
        return Show.Unsorted
    }

    private suspend fun loadCloud(account: NextcloudAccount, now: UiState, keepAlbums: Boolean, everything: Boolean) {
        if (!keepAlbums) refreshAlbums(account, everything)
        val members = state.value.session.members
        val show = existing(now.show, state.value.albums)
        if (show is Show.InAlbum) {
            val files = withContext(Dispatchers.IO) { client.listFilesById(account, members[show.albumId].orEmpty()) }
            mutable.update { it.copy(session = it.session.append(files.filterNot(RemoteFile::isHidden).map(::entry))) }
            return
        }
        if (show == Show.Favorites) {
            val files = withContext(Dispatchers.IO) { client.listFavorites(account) }
            mutable.update { it.copy(session = it.session.append(files.filterNot(RemoteFile::isHidden).map(::entry))) }
            return
        }
        val sorted = if (show == Show.Unsorted) members.values.flatten().toHashSet() else emptySet()
        withContext(Dispatchers.IO) {
            client.listMedia(account, now.folder) { batch ->
                // The listing itself can't be interrupted; this drops it when the user moved on.
                ensureActive()
                val entries = batch.filter { !it.isHidden && it.fileId !in sorted }.map(::entry)
                mutable.update { it.copy(session = it.session.append(entries)) }
            }
        }
    }

    private suspend fun refreshAlbums(account: NextcloudAccount, everything: Boolean = false) {
        val known = if (everything) emptyMap() else withContext(Dispatchers.IO) { albumCache.load() }
        val found: List<CloudAlbum>? = withContext(Dispatchers.IO) { client.listAlbums(account) }
        val limit = Semaphore(PARALLEL_LISTINGS)
        val contents = coroutineScope {
            found.orEmpty().map { album ->
                async(Dispatchers.IO) {
                    val before = known[album.href]?.takeIf { it.count == album.itemCount && it.last == album.coverId }
                    album.href to when {
                        before != null -> before
                        album.itemCount == 0 -> AlbumCache.Contents(0, album.coverId, emptySet())
                        else -> limit.withPermit {
                            ensureActive()
                            val ids = client.listAlbumFiles(account, album.href).mapTo(HashSet(), RemoteFile::fileId)
                            AlbumCache.Contents(album.itemCount, album.coverId, ids)
                        }
                    }
                }
            }.awaitAll().toMap()
        }
        if (found != null) withContext(Dispatchers.IO) { albumCache.save(contents) }
        val members = contents.mapValues { it.value.ids }
        albumsLoadedAt = SystemClock.elapsedRealtime()
        mutable.update { current ->
            current.copy(
                albums = found.orEmpty().map { Album(it.href, it.name, it.itemCount, it.coverId, it.isShared) }.sortedBy { it.name.lowercase() },
                hasAlbums = found != null,
                albumsReady = true,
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
        width = file.width,
        height = file.height,
        isFavorite = file.isFavorite,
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

    fun trashAll(entries: List<MediaEntry>) = mutable.update { it.copy(session = it.session.trashAll(entries)) }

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
        if (entry.source == Source.CLOUD) save(Change(entry, albumId, inside))
        return inside
    }

    /** Puts a selection in an album, or takes it out when all of it is in there already. */
    fun toggleAll(entries: List<MediaEntry>, albumId: String) {
        val before = state.value.session
        mutable.update { it.copy(session = it.session.toggleAll(entries, albumId)) }
        val session = state.value.session
        entries.filter { it.source == Source.CLOUD && (albumId in session.albumsOf(it)) != (albumId in before.albumsOf(it)) }
            .forEach { save(Change(it, albumId, albumId in session.albumsOf(it))) }
    }

    /** Makes photos in Nextcloud favourites, or no longer. */
    fun favorite(entries: List<MediaEntry>, on: Boolean) {
        val changed = entries.filter { state.value.session.isFavorite(it) != on }
        mutable.update { it.copy(session = it.session.favoriteAll(changed, on)) }
        changed.forEach { save(Change(it, null, on)) }
    }

    /** On the phone Android asks the user first, so taking it back would mean asking again. */
    fun phoneFavoriteRequest(entries: List<MediaEntry>, on: Boolean): IntentSender =
        MediaStore.createFavoriteRequest(app.contentResolver, entries.map { it.location.toUri() }, on).intentSender

    fun phoneFavorited(entries: List<MediaEntry>, on: Boolean) =
        mutable.update { it.copy(session = entries.fold(it.session) { session, entry -> session.favorite(entry, on) }) }

    private fun save(change: Change) {
        mutable.update { it.copy(saving = it.saving + 1) }
        changes.trySend(change)
    }

    /** Takes back the last step and returns the photo it was about. */
    fun undo(): MediaEntry? {
        val step = state.value.session.steps.lastOrNull() ?: return null
        mutable.update { it.copy(session = it.session.undo()) }
        for (part in step.parts) when (part) {
            is Step.Added -> save(Change(part.entry, part.albumId, add = false))
            is Step.Removed -> save(Change(part.entry, part.albumId, add = true))
            is Step.Favored -> save(Change(part.entry, null, add = !part.on))
            is Step.Trashed, is Step.MoveChanged, is Step.Several -> Unit
        }
        return step.entry
    }

    private suspend fun apply(change: Change) {
        val account = credentials.load() ?: return
        attempt(onFailure = {
            mutable.update {
                it.copy(session = if (change.albumId == null) it.session.favorite(change.entry, !change.add) else it.session.member(change.entry, change.albumId, !change.add))
            }
        }) {
            withContext(Dispatchers.IO) {
                if (change.albumId == null) client.setFavorite(account, change.entry.location, change.add)
                else if (change.add) client.addToAlbum(account, change.entry.location, change.albumId)
                else client.removeFromAlbum(account, change.albumId, change.entry.id, change.entry.name)
            }
        }
    }

    // --- Albums ---

    /** Makes an album, and puts [entries] in it. */
    fun createAlbum(name: String, entries: List<MediaEntry>) {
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
                if (id != null && entries.isNotEmpty()) toggleAll(entries, id)
            }
        }
    }

    fun renameAlbum(album: Album, name: String) = changeAlbum(album, name.trim()) { client.renameAlbum(it, album.id, name.trim()) }

    fun deleteAlbum(album: Album) = changeAlbum(album, null) { client.deleteAlbum(it, album.id) }

    private fun changeAlbum(album: Album, newName: String?, change: (NextcloudAccount) -> Unit) {
        val account = credentials.load() ?: return
        viewModelScope.launch {
            attempt {
                withContext(Dispatchers.IO) { change(account) }
                refreshAlbums(account)
                // An album's name is part of its ID, so what was set for the old one moves along.
                val newId = state.value.albums.firstOrNull { !it.isShared && it.name == newName }?.id
                if (album.id in state.value.hidden) saveHidden(state.value.hidden - album.id + setOfNotNull(newId))
                if (state.value.show == Show.InAlbum(album.id)) setShow(newId?.let(Show::InAlbum) ?: Show.Unsorted)
                // Steps may name an album that is gone now, so the list starts afresh.
                load(keepAlbums = true)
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

    // --- Duplicates ---

    /** Looks for duplicates in the folder to sort, or on the whole phone: there the copies are in different folders. */
    fun findDuplicates() {
        val now = state.value
        val before = findJob
        before?.cancel()
        // To hand over its albums, what is in them has to be known.
        if (!now.albumsReady && !now.loading) load()
        findJob = viewModelScope.launch {
            before?.join()
            attempt {
                finder.search {
                    if (now.source == Source.PHONE) phone.list()
                    else {
                        val files = ArrayList<RemoteFile>()
                        val account = credentials.load() ?: throw NextcloudHttpException(401)
                        val job = currentCoroutineContext()
                        // Not those of others: whoever shares a photo decides about it.
                        client.listMedia(account, now.folder) { batch ->
                            job.ensureActive()
                            files += batch.filter { it.isOwn && !it.isHidden }
                        }
                        files.map(::entry).also { entries -> mutable.update { it.copy(session = it.session.listed(entries)) } }
                    }
                }
            }
        }
    }

    private fun stopFinding() {
        findJob?.cancel()
        finder.reset(keptWhole(state.value.source))
    }

    /** Keeps [kept] of a group, and puts the others with what is to be deleted. */
    fun keepOf(group: DuplicateGroup, kept: List<MediaEntry>) {
        if (kept.isEmpty()) return
        val dropped = group.entries - kept.toSet()
        if (dropped.isNotEmpty()) {
            mutable.update { it.copy(session = it.session.keep(kept, dropped)) }
            state.value.session.steps.last().parts.forEach {
                if (it is Step.Added) save(Change(it.entry, it.albumId, add = true))
                if (it is Step.Favored) save(Change(it.entry, null, it.on))
            }
        }
        val together = kept.takeIf { it.size > 1 }?.mapTo(HashSet(), MediaEntry::id)
        val step = if (dropped.isEmpty()) null else state.value.session.steps.last()
        finder.update { it.copy(kept = it.kept + setOfNotNull(together), choices = it.choices + Found.Choice(step, together)) }
        saveKept()
    }

    /** Takes back the last choice about a group. */
    fun undoChoice() {
        val choice = found.value.choices.lastOrNull() ?: return
        if (!found.value.canUndo(state.value.session)) return
        if (choice.step != null) undo()
        finder.update { it.copy(kept = it.kept - setOfNotNull(choice.kept), choices = it.choices.dropLast(1)) }
        saveKept()
    }

    private fun saveKept() = preferences.edit { putStringSet(keptKey(state.value.source), found.value.kept.mapTo(HashSet()) { it.joinToString(",") }) }

    private fun keptWhole(source: Source): Set<Set<String>> =
        preferences.getStringSet(keptKey(source), null).orEmpty().mapTo(HashSet()) { it.split(',').toSet() }

    private fun keptKey(source: Source) = "$KEPT${source.name}"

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
                    finished(listOf(entry))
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

    fun phoneTrashed(entries: List<MediaEntry>) = finished(entries)

    /** They are deleted now, so nothing should bring them up again. */
    private fun finished(entries: List<MediaEntry>) {
        val gone = entries.mapTo(HashSet(), MediaEntry::id)
        mutable.update { it.copy(session = it.session.finished(entries)) }
        if (entries.first().source == state.value.source) {
            finder.update { found -> found.copy(groups = found.groups.map { group -> group.copy(entries = group.entries.filter { it.id !in gone }) }.filter { it.entries.size > 1 }) }
        }
    }

    fun movePhoneFiles(moves: Map<MediaEntry, String>) {
        viewModelScope.launch {
            val moved = withContext(Dispatchers.IO) { moves.filter { (entry, folder) -> phone.move(entry, folder) }.keys }
            val failed = moves.size - moved.size
            mutable.update {
                it.copy(session = it.session.finished(moved), message = if (failed > 0) Message(R.string.some_failed, failed) else null)
            }
        }
    }

    // --- Sharing ---

    /** Hands photos and videos to another app: the originals, which come from the server first. */
    fun share(entries: List<MediaEntry>) {
        if (entries.isEmpty() || shareJob?.isActive == true) return
        if (entries.size > MAX_SHARED) return show(Message(R.string.share_too_many, MAX_SHARED))
        shareJob = viewModelScope.launch {
            try {
                attempt {
                    fetch(entries.filter { it.source == Source.CLOUD })
                    val intent = shareFiles.intent(entries)
                    mutable.update { it.copy(share = intent) }
                }
            } finally {
                mutable.update { it.copy(fetching = null) }
            }
        }
    }

    private suspend fun fetch(entries: List<MediaEntry>) = withContext(Dispatchers.IO) {
        shareFiles.tidy()
        val missing = entries.filterNot { shareFiles.target(it).exists() }
        if (missing.isEmpty()) return@withContext
        val account = credentials.load() ?: throw NextcloudHttpException(401)
        val total = missing.sumOf { it.sizeBytes.coerceAtLeast(0) }
        if (total + SPARE_BYTES > shareFiles.freeBytes) throw NoSpaceException()
        val known = missing.all { it.sizeBytes > 0 }
        var bytes = 0L
        missing.forEachIndexed { index, entry ->
            fun report() {
                val percent = if (known) (bytes * 100 / total).toInt().coerceAtMost(100) else null
                mutable.update { it.copy(fetching = Fetching(index, missing.size, percent)) }
            }
            report()
            client.download(account, entry.location, shareFiles.target(entry)) { count ->
                ensureActive()
                val before = bytes * 100 / total.coerceAtLeast(1)
                bytes += count
                if (known && bytes * 100 / total != before) report()
            }
        }
    }

    fun cancelShare() {
        shareJob?.cancel()
    }

    fun shareOpened() = mutable.update { it.copy(share = null) }

    private class NoSpaceException : IOException()

    // --- Links for showing files ---

    fun preview(entry: MediaEntry, sizePx: Int): Any? = when (entry.source) {
        Source.PHONE -> entry.location.toUri()
        Source.CLOUD -> if (entry.isVideo) still(entry) else preview(entry.id, entry.etag, sizePx)
    }

    private fun still(entry: MediaEntry): Any? = credentials.load()?.let {
        VideoStill(entry.id, entry.etag, client.previewUrl(it, entry.id, entry.etag, STILL), client.fileUrl(it, entry.location))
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

    /** What the camera wrote in the photo. Of one on the server only the start is fetched. */
    suspend fun info(entry: MediaEntry): PhotoInfo? = if (entry.isVideo) null else withContext(Dispatchers.IO) {
        try {
            val start = if (entry.source == Source.PHONE) {
                app.contentResolver.openInputStream(entry.location.toUri())?.source()?.buffer()?.use { it.start(PhotoInfo.START_BYTES) }
            } else credentials.load()?.let { client.start(it, entry.location, PhotoInfo.START_BYTES) }
            start?.let(PhotoInfo::from)
        } catch (_: IOException) {
            null // The rest is still worth showing.
        }
    }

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
        is NoSpaceException -> Message(R.string.error_space)
        is IOException -> Message(R.string.error_unreachable)
        else -> Message(R.string.error_other)
    }

    companion object {
        const val THUMBNAIL = 256
        private const val STILL = 1024
        private const val PARALLEL_LISTINGS = 3
        private const val MAX_SHARED = 100
        private const val SPARE_BYTES = 100L * 1024 * 1024
        private const val LOGIN_TIMEOUT_MS = 20L * 60 * 1000
        private const val POLL_INTERVAL_MS = 2000L
        private const val KEY_SOURCE = "source"
        private const val KEY_CLOUD_FOLDER = "cloud_folder"
        private const val KEY_PHONE_FOLDER = "phone_folder"
        private const val ALBUMS_FRESH_MILLIS = 5 * 60_000L
        private const val KEY_GRID = "grid"
        private const val KEY_FILTER = "filter"
        private const val KEY_LOCK = "lock"
        private const val LOCK_AFTER_MILLIS = 60_000L
        private const val WIPE_CHECK_MILLIS = 60_000L
        private const val KEY_HIDDEN = "hidden_albums"
        private const val PLACE = "place_"
        private const val KEPT = "not_duplicates_"
        private const val ALBUM_PLACE = "album_place_"
        private const val KEY_ADVANCE = "advance"
        private const val KEY_CREATED = "created_folders"
    }
}
