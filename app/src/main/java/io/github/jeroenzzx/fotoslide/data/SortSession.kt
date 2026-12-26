package io.github.jeroenzzx.fotoslide.data

/** A step the user can take back. */
sealed interface Step {
    val entry: MediaEntry

    data class Trashed(override val entry: MediaEntry) : Step
    data class Added(override val entry: MediaEntry, val albumId: String) : Step
    data class Removed(override val entry: MediaEntry, val albumId: String) : Step
    /** On the phone a file is in one folder, so sorting it again replaces the earlier choice. */
    data class MoveChanged(override val entry: MediaEntry, val before: String?, val after: String?) : Step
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
) {
    private val trashedIds = staged.trash.mapTo(HashSet()) { it.source to it.id }
    val visible: List<MediaEntry> = entries.filter { (it.source to it.id) !in trashedIds }

    /** Adds a batch from a listing; files listed before are skipped. */
    fun append(batch: List<MediaEntry>): SortSession {
        val known = entries.mapTo(HashSet(), MediaEntry::id)
        // A phone file staged in an earlier session may have changed since; its move follows the file.
        val fresh = batch.filter { it.source == Source.PHONE }.associateBy(MediaEntry::id)
        val moves = staged.moves.mapKeys { (entry, _) -> fresh[entry.id].takeIf { entry.source == Source.PHONE } ?: entry }
        return copy(entries = entries + batch.filter { known.add(it.id) }, staged = staged.copy(moves = moves))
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
    fun toggle(entry: MediaEntry, albumId: String): SortSession = when (entry.source) {
        Source.CLOUD ->
            if (entry.id in members[albumId].orEmpty()) member(entry, albumId, false).step(Step.Removed(entry, albumId))
            else member(entry, albumId, true).step(Step.Added(entry, albumId))
        Source.PHONE -> {
            val before = staged.moves[entry]
            // Choosing the folder it is in already, or the same one again, means: leave it there.
            val after = albumId.takeIf { it != before && it != entry.folder }
            move(entry, after).step(Step.MoveChanged(entry, before, after))
        }
    }

    fun member(entry: MediaEntry, albumId: String, inside: Boolean): SortSession {
        val ids = members[albumId].orEmpty()
        return copy(members = members + (albumId to if (inside) ids + entry.id else ids - entry.id))
    }

    /** The session with the last step taken back; the caller also undoes it on the server. */
    fun undo(): SortSession {
        val last = steps.lastOrNull() ?: return this
        return when (last) {
            is Step.Trashed -> restore(last.entry)
            is Step.Added -> member(last.entry, last.albumId, false)
            is Step.Removed -> member(last.entry, last.albumId, true)
            is Step.MoveChanged -> move(last.entry, last.before)
        }.copy(steps = steps.dropLast(1))
    }

    /** Forgets files that are now deleted or moved, so nothing about them can be undone. */
    fun finished(done: Collection<MediaEntry>): SortSession {
        val gone = done.mapTo(HashSet()) { it.source to it.id }
        fun MediaEntry.isGone() = (source to id) in gone
        return copy(
            entries = entries.filterNot { it.isGone() },
            staged = Staged(staged.trash.filterNot { it.isGone() }, staged.moves.filterKeys { !it.isGone() }),
            steps = steps.filterNot { it.entry.isGone() },
        )
    }

    private fun move(entry: MediaEntry, folder: String?): SortSession =
        copy(staged = staged.copy(moves = if (folder == null) staged.moves - entry else staged.moves + (entry to folder)))

    private fun step(step: Step) = copy(steps = (steps + step).takeLast(MAX_STEPS))

    private companion object {
        const val MAX_STEPS = 200
    }
}
