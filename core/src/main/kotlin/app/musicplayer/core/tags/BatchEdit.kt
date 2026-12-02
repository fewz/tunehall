package app.musicplayer.core.tags

import app.musicplayer.core.model.Song

/** Values to add to and remove from a multi-valued field (genres or custom tags), case-insensitive. */
data class ListChange(val add: List<String> = emptyList(), val remove: Set<String> = emptySet()) {
    val isEmpty: Boolean get() = add.isEmpty() && remove.isEmpty()

    fun apply(current: List<String>): List<String> {
        val removeLower = remove.mapTo(HashSet()) { it.lowercase() }
        val kept = current.filterNot { it.lowercase() in removeLower }
        val have = kept.mapTo(HashSet()) { it.lowercase() }
        val added = add.map { it.trim() }.filter { it.isNotEmpty() && have.add(it.lowercase()) }
        return kept + added
    }
}

/**
 * An edit for one or many songs. Text fields: `null` = keep each song's value, "" = clear, else set for all.
 * Genres and tags are changed by adding/removing values, so songs keep the values they don't share.
 */
data class BatchEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val year: String? = null,
    val track: String? = null,
    val disc: String? = null,
    val composer: String? = null,
    val genres: ListChange = ListChange(),
    val tags: ListChange = ListChange(),
) {
    val isEmpty: Boolean
        get() = listOf(title, artist, album, albumArtist, year, track, disc, composer).all { it == null } &&
            genres.isEmpty && tags.isEmpty

    /** The [TagEdit] to write to [song]'s file. */
    fun forSong(song: Song): TagEdit = TagEdit(
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        year = year,
        track = track,
        disc = disc,
        composer = composer,
        genres = if (genres.isEmpty) null else genres.apply(song.genres),
        tags = if (tags.isEmpty) null else tags.apply(song.tags),
    )

    /** Problems that would make the edit invalid, e.g. a year that isn't a number. */
    fun validate(): List<String> = buildList {
        if (!year.isNullOrBlank() && year.trim().toIntOrNull()?.takeIf { it in 1..9999 } == null) add("Year must be a number like 1997")
        if (!track.isNullOrBlank() && !numberOrPair(track)) add("Track must be a number, like 4 or 4/12")
        if (!disc.isNullOrBlank() && !numberOrPair(disc)) add("Disc must be a number, like 1 or 1/2")
    }

    private fun numberOrPair(v: String) = Regex("""\d{1,4}(/\d{1,4})?""").matches(v.trim())
}
