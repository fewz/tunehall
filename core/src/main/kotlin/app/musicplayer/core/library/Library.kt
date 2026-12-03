package app.musicplayer.core.library

import app.musicplayer.core.model.Album
import app.musicplayer.core.model.Artist
import app.musicplayer.core.model.Facet
import app.musicplayer.core.model.Song

/** Filters for a song list. All matching is case-insensitive. */
data class LibraryQuery(
    val text: String = "",
    /** Song matches if it has ANY of these genres. */
    val genres: Set<String> = emptySet(),
    /** Song matches if it has any (or, with [matchAllTags], all) of these tags. */
    val tags: Set<String> = emptySet(),
    val matchAllTags: Boolean = false,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val sourceIds: Set<String>? = null,
)

enum class SongSort(val label: String) {
    Title("Title"), Artist("Artist"), Album("Album"), Year("Year"),

    /** Uses the file's modified time (there is no database to remember when a song was added). */
    RecentlyAdded("Recently added"),
}

enum class AlbumSort(val label: String) { Name("Name"), Artist("Artist"), Year("Year"), RecentlyAdded("Recently added") }

data class FolderInfo(val name: String, val path: String, val songCount: Int)

data class FolderListing(val folders: List<FolderInfo>, val songs: List<Song>)

/** In-memory view over the index. No database: sorting, grouping and filtering happen here. */
class Library(songs: List<Song>) {

    val songs: List<Song> = songs.sortedWith(compareBy({ it.title.lowercase() }, { it.artist.lowercase() }))

    val albums: List<Album> by lazy {
        this.songs.groupBy { it.effectiveAlbumArtist.lowercase() to it.album.lowercase() }
            .values
            .map { group ->
                val first = group.first()
                Album(
                    name = first.album.ifBlank { UNKNOWN_ALBUM },
                    artist = first.effectiveAlbumArtist.ifBlank { UNKNOWN_ARTIST },
                    year = group.mapNotNull { it.year }.maxOrNull(),
                    songs = group.sortedWith(albumOrder),
                )
            }
            .sortedWith(compareBy({ it.name.lowercase() }, { it.artist.lowercase() }))
    }

    val artists: List<Artist> by lazy {
        this.songs.groupBy { it.artist.ifBlank { UNKNOWN_ARTIST }.lowercase() }
            .values
            .map { group ->
                Artist(
                    name = group.first().artist.ifBlank { UNKNOWN_ARTIST },
                    albumCount = group.map { it.album.lowercase() }.distinct().size,
                    songCount = group.size,
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    /** Album artists (the album artist tag, else the artist), as used to group [albums]. Blank ones are left out. */
    val albumArtists: List<Artist> by lazy {
        this.songs.filter { it.effectiveAlbumArtist.isNotBlank() }
            .groupBy { it.effectiveAlbumArtist.lowercase() }
            .values
            .map { group ->
                Artist(
                    name = group.first().effectiveAlbumArtist,
                    albumCount = group.map { it.album.lowercase() }.distinct().size,
                    songCount = group.size,
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    val genres: List<Facet> by lazy { facets { it.genres } }
    val tags: List<Facet> by lazy { facets { it.tags } }

    private fun facets(values: (Song) -> List<String>): List<Facet> {
        val counts = LinkedHashMap<String, Pair<String, Int>>()
        for (song in songs) {
            for (v in values(song)) {
                val k = v.lowercase()
                val (name, n) = counts[k] ?: (v to 0)
                counts[k] = name to n + 1
            }
        }
        return counts.values.map { Facet(it.first, it.second) }.sortedBy { it.name.lowercase() }
    }

    fun query(q: LibraryQuery): List<Song> {
        val text = q.text.trim().lowercase()
        val genres = q.genres.mapTo(HashSet()) { it.lowercase() }
        val tags = q.tags.mapTo(HashSet()) { it.lowercase() }
        val result = songs.filter { s ->
            (q.sourceIds == null || s.sourceId in q.sourceIds) &&
                (q.artist == null || s.artist.ifBlank { UNKNOWN_ARTIST }.equals(q.artist, true)) &&
                (q.album == null || s.album.ifBlank { UNKNOWN_ALBUM }.equals(q.album, true)) &&
                (q.albumArtist == null || s.effectiveAlbumArtist.ifBlank { UNKNOWN_ARTIST }.equals(q.albumArtist, true)) &&
                (genres.isEmpty() || s.genres.any { it.lowercase() in genres }) &&
                (tags.isEmpty() || s.tags.map { it.lowercase() }.let { st ->
                    if (q.matchAllTags) st.containsAll(tags) else st.any { it in tags }
                }) &&
                (text.isEmpty() || s.title.lowercase().contains(text) || s.artist.lowercase().contains(text) ||
                    s.album.lowercase().contains(text) || s.albumArtist.lowercase().contains(text) ||
                    s.genres.any { it.lowercase().contains(text) } || s.tags.any { it.lowercase().contains(text) })
        }
        return if (q.album != null) result.sortedWith(albumOrder) else result
    }

    fun find(key: String): Song? = byKey[key]

    fun find(sourceId: String, path: String): Song? = byKey["$sourceId:$path"]

    private val byKey: Map<String, Song> by lazy { this.songs.associateBy { it.key } }

    /** Folder view built from the index (no network): sub-folders with song counts, plus songs directly in [dir]. */
    fun folder(sourceId: String, dir: String): FolderListing {
        val prefix = if (dir.isEmpty()) "" else "$dir/"
        val counts = LinkedHashMap<String, Int>()
        val direct = ArrayList<Song>()
        for (s in songs) {
            if (s.sourceId != sourceId || !s.path.startsWith(prefix)) continue
            val rest = s.path.substring(prefix.length)
            val slash = rest.indexOf('/')
            if (slash < 0) direct.add(s) else rest.substring(0, slash).let { counts[it] = (counts[it] ?: 0) + 1 }
        }
        return FolderListing(
            folders = counts.map { (name, n) -> FolderInfo(name, prefix + name, n) }.sortedBy { it.name.lowercase() },
            songs = direct.sortedBy { it.fileName.lowercase() },
        )
    }

    companion object {
        fun sortSongs(songs: List<Song>, sort: SongSort): List<Song> = when (sort) {
            SongSort.Title -> songs.sortedBy { it.title.lowercase() }
            SongSort.Artist -> songs.sortedWith(compareBy({ it.artist.lowercase() }, { it.album.lowercase() }, { it.disc ?: 1 }, { it.track ?: Int.MAX_VALUE }))
            SongSort.Album -> songs.sortedWith(compareBy<Song>({ it.album.lowercase() }).then(albumOrder))
            SongSort.Year -> songs.sortedWith(compareByDescending<Song> { it.year ?: 0 }.thenBy { it.album.lowercase() }.then(albumOrder))
            SongSort.RecentlyAdded -> songs.sortedByDescending { it.modified }
        }

        fun sortAlbums(albums: List<Album>, sort: AlbumSort): List<Album> = when (sort) {
            AlbumSort.Name -> albums.sortedBy { it.name.lowercase() }
            AlbumSort.Artist -> albums.sortedWith(compareBy({ it.artist.lowercase() }, { it.year ?: 0 }, { it.name.lowercase() }))
            AlbumSort.Year -> albums.sortedWith(compareByDescending<Album> { it.year ?: 0 }.thenBy { it.name.lowercase() })
            AlbumSort.RecentlyAdded -> albums.sortedByDescending { it.addedAt }
        }

        const val UNKNOWN_ALBUM = "Unknown album"
        const val UNKNOWN_ARTIST = "Unknown artist"

        val albumOrder: Comparator<Song> =
            compareBy({ it.disc ?: 1 }, { it.track ?: Int.MAX_VALUE }, { it.title.lowercase() })
    }
}
