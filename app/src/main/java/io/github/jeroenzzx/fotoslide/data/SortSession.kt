package io.github.jeroenzzx.fotoslide.data

/** A step the user can take back. */
sealed interface Step {
    val entry: MediaEntry

    data class Trashed(override val entry: MediaEntry) : Step
    data class Added(override val entry: MediaEntry, val albumId: String) : Step
    data class Removed(override val entry: MediaEntry, val albumId: String) : Step
    /** Made a favourite, or no longer one when not [on]. */
    data class Favored(override val entry: MediaEntry, val on: Boolean) : Step
    /** On the phone a file is in one folder, so sorting it again replaces the earlier choice. */
    data class MoveChanged(override val entry: MediaEntry, val before: String?, val after: String?) : Step
    /** What was done to a selection at once, and is taken back at once. */
    data class Several(val steps: List<Step>) : Step {
        override val entry: MediaEntry get() = steps.first().entry
    }

    /** The changes to single files that make up this step. */
    val parts: List<Step> get() = if (this is Several) steps else listOf(this)
}

/**
 * The photos being sorted and what has been decided about them. Immutable and free of Android, so
 * the rules can be unit-tested. A sorted photo stays in [entries], so swiping back finds it;
 * a trashed one leaves [visible] until it is restored.
 */
data class SortSession(
    val entries: List<MediaEntry> = emptyList(),
    val staged: Staged = Staged(),
    /** Which files each Nextcloud album holds, by album and file ID. */
    val members: Map<String, Set<String>> = emptyMap(),
    val steps: List<Step> = emptyList(),
    private val favorites: Set<Pair<Source, String>> = emptySet(),
) {
    private val trashedIds = staged.trash.mapTo(HashSet()) { it.source to it.id }
    val visible: List<MediaEntry> = entries.filter { (it.source to it.id) !in trashedIds }

    /**
     * Adds a batch from a listing; files listed before are skipped. The server lists by when a file
     * was last changed, which a migration resets, so here they are put in order of when they were taken.
     */
    fun append(batch: List<MediaEntry>): SortSession {
        val known = entries.mapTo(HashSet(), MediaEntry::id)
        // A phone file staged in an earlier session may have changed since; its move follows the file.
        val fresh = batch.filter { it.source == Source.PHONE }.associateBy(MediaEntry::id)
        val moves = staged.moves.mapKeys { (entry, _) -> fresh[entry.id].takeIf { entry.source == Source.PHONE } ?: entry }
        return copy(entries = (entries + batch.filter { known.add(it.id) }).sortedWith(NEWEST_FIRST), staged = staged.copy(moves = moves)).listed(batch)
    }

    /** Takes over from a listing which photos are favourites. */
    fun listed(batch: List<MediaEntry>): SortSession {
        val (yes, no) = batch.partition(MediaEntry::isFavorite)
        fun ids(entries: List<MediaEntry>) = entries.mapTo(HashSet()) { it.source to it.id }
        return copy(favorites = favorites - ids(no) + ids(yes))
    }

    fun isFavorite(entry: MediaEntry): Boolean = (entry.source to entry.id) in favorites

    fun favorite(entry: MediaEntry, on: Boolean): SortSession =
        (entry.source to entry.id).let { copy(favorites = if (on) favorites + it else favorites - it) }

    /** Makes a selection favourites, or no longer, as one step. */
    fun favoriteAll(selection: List<MediaEntry>, on: Boolean): SortSession {
        val changed = selection.filter { isFavorite(it) != on }
        val step = together(changed.map { Step.Favored(it, on) }) ?: return this
        return changed.fold(this) { session, entry -> session.favorite(entry, on) }.step(step)
    }

    /** The albums [entry] is in, or for a phone file the folder it will go to. */
    fun albumsOf(entry: MediaEntry): Set<String> = when (entry.source) {
        Source.CLOUD -> members.filterValues { entry.id in it }.keys
        Source.PHONE -> setOfNotNull(staged.moves[entry])
    }

    fun trash(entry: MediaEntry): SortSession =
        if ((entry.source to entry.id) in trashedIds) this
        else copy(staged = staged.copy(trash = staged.trash + entry)).step(Step.Trashed(entry))

    fun restore(entry: MediaEntry): SortSession = copy(staged = staged.copy(trash = staged.trash - entry))

    /** Taps an album: puts the photo in it, or takes it out again. */
    fun toggle(entry: MediaEntry, albumId: String): SortSession = toggle(entry, albumId, keepAll = false)

    private fun toggle(entry: MediaEntry, albumId: String, keepAll: Boolean): SortSession = when (entry.source) {
        Source.CLOUD ->
            if (entry.id in members[albumId].orEmpty()) member(entry, albumId, false).step(Step.Removed(entry, albumId), keepAll)
            else member(entry, albumId, true).step(Step.Added(entry, albumId), keepAll)
        Source.PHONE -> {
            val before = staged.moves[entry]
            // Choosing the folder it is in already, or the same one again, means: leave it there.
            val after = albumId.takeIf { it != before && it != entry.folder }
            move(entry, after).step(Step.MoveChanged(entry, before, after), keepAll)
        }
    }

    fun member(entry: MediaEntry, albumId: String, inside: Boolean): SortSession {
        val ids = members[albumId].orEmpty()
        return copy(members = members + (albumId to if (inside) ids + entry.id else ids - entry.id))
    }

    /** The session with the last step taken back; the caller also undoes it on the server. */
    fun undo(): SortSession {
        val last = steps.lastOrNull() ?: return this
        return last.parts.asReversed().fold(this) { session, step ->
            when (step) {
                is Step.Trashed -> session.restore(step.entry)
                is Step.Added -> session.member(step.entry, step.albumId, false)
                is Step.Removed -> session.member(step.entry, step.albumId, true)
                is Step.Favored -> session.favorite(step.entry, !step.on)
                is Step.MoveChanged -> session.move(step.entry, step.before)
                is Step.Several -> session
            }
        }.copy(steps = steps.dropLast(1))
    }

    /** Trashes a selection, as one step. */
    fun trashAll(selection: List<MediaEntry>): SortSession {
        val fresh = selection.filter { (it.source to it.id) !in trashedIds }
        val step = together(fresh.map(Step::Trashed)) ?: return this
        return copy(staged = staged.copy(trash = staged.trash + fresh)).step(step)
    }

    /**
     * Keeps some of a group of duplicates and trashes the others, as one step. What stays takes over the albums of what
     * goes, so nothing disappears from an album, and is a favourite if one of those was.
     */
    fun keep(kept: List<MediaEntry>, dropped: List<MediaEntry>): SortSession {
        val fresh = dropped.filter { (it.source to it.id) !in trashedIds }
        val heir = kept.first()
        val albums = if (heir.source != Source.CLOUD) emptyList() else members.filterValues { ids -> fresh.any { it.id in ids } && kept.none { it.id in ids } }.keys.toList()
        // On the phone that needs Android's permission, so there it is left to the user.
        val favored = heir.source == Source.CLOUD && fresh.any(::isFavorite) && kept.none(::isFavorite)
        val heart = if (favored) listOf(Step.Favored(heir, true)) else emptyList()
        val step = together(albums.map { Step.Added(heir, it) } + heart + fresh.map(Step::Trashed)) ?: return this
        return albums.fold(if (favored) favorite(heir, true) else this) { session, album -> session.member(heir, album, true) }
            .copy(staged = staged.copy(trash = staged.trash + fresh)).step(step)
    }

    /** Puts a selection in an album, or takes it out when all of it is in there already; one step. */
    fun toggleAll(selection: List<MediaEntry>, albumId: String): SortSession {
        val outside = selection.filter { albumId !in albumsOf(it) }
        val changed = outside.ifEmpty { selection }.fold(copy(steps = emptyList())) { session, entry -> session.toggle(entry, albumId, keepAll = true) }
        return copy(staged = changed.staged, members = changed.members).run { together(changed.steps)?.let(::step) ?: this }
    }

    /**
     * What there is still to do: photos that no longer fit [show], such as those just put in an
     * album, are left out. The ones in [keep] stay, so a photo doesn't vanish from under a finger.
     */
    fun remaining(show: Show, keep: Set<String> = emptySet()): List<MediaEntry> {
        if (show == Show.All) return visible
        val sorted = if (show == Show.Unsorted) members.values.flatMapTo(HashSet()) { it } else emptySet()
        val moving = staged.moves.keys.mapTo(HashSet(), MediaEntry::id)
        return visible.filter { entry ->
            when {
                entry.id in keep -> true
                entry.source == Source.PHONE -> entry.id !in moving && (show != Show.Favorites || isFavorite(entry))
                show == Show.Favorites -> isFavorite(entry)
                show is Show.InAlbum -> entry.id in members[show.albumId].orEmpty()
                else -> entry.id !in sorted
            }
        }
    }

    /** Forgets files that are now deleted or moved, so nothing about them can be undone. */
    fun finished(done: Collection<MediaEntry>): SortSession {
        val gone = done.mapTo(HashSet()) { it.source to it.id }
        fun MediaEntry.isGone() = (source to id) in gone
        val goneFromCloud = done.filter { it.source == Source.CLOUD }.mapTo(HashSet(), MediaEntry::id)
        return copy(
            members = members.mapValues { (_, ids) -> ids - goneFromCloud },
            entries = entries.filterNot { it.isGone() },
            staged = Staged(staged.trash.filterNot { it.isGone() }, staged.moves.filterKeys { !it.isGone() }),
            steps = steps.mapNotNull { step ->
                val left = step.parts.filterNot { it.entry.isGone() }
                // The photo that took over the albums of a deleted duplicate stays in them.
                val tookOver = step.parts.any { it is Step.Trashed && it.entry.isGone() }
                together(if (tookOver) left.filterNot { it is Step.Added || it is Step.Favored } else left)
            },
        )
    }

    private fun move(entry: MediaEntry, folder: String?): SortSession =
        copy(staged = staged.copy(moves = if (folder == null) staged.moves - entry else staged.moves + (entry to folder)))

    private fun together(parts: List<Step>): Step? = if (parts.size > 1) Step.Several(parts) else parts.firstOrNull()

    private fun step(step: Step, keepAll: Boolean = false) = copy(steps = (steps + step).let { if (keepAll) it else it.takeLast(MAX_STEPS) })

    private companion object {
        const val MAX_STEPS = 200
    }
}
