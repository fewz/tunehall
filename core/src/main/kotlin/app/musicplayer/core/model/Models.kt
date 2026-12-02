package app.musicplayer.core.model

import kotlinx.serialization.Serializable

/** One song as stored in the library index. The music file itself is the source of truth. */
@Serializable
data class Song(
    val sourceId: String,
    /** Path relative to the source root, always with '/' separators. */
    val path: String,
    val modified: Long,
    val size: Long,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val albumArtist: String = "",
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val track: Int? = null,
    val disc: Int? = null,
    val durationMs: Long = 0,
    val hasLrc: Boolean = false,
    /**
     * Found by a scan that hasn't read its tags yet: title is the file name, other fields are empty.
     * Already playable. The next scan reads its tags even if the file is unchanged.
     */
    val tagsPending: Boolean = false,
) {
    val key: String get() = "$sourceId:$path"
    val fileName: String get() = path.substringAfterLast('/')
    val effectiveAlbumArtist: String get() = albumArtist.ifBlank { artist }
    val lrcPath: String get() = lrcPathFor(path)

    companion object {
        fun lrcPathFor(path: String): String {
            val name = path.substringAfterLast('/')
            val dot = name.lastIndexOf('.')
            return if (dot <= 0) "$path.lrc" else path.dropLast(name.length - dot) + ".lrc"
        }
    }
}

/** Tags read from (or to be written to) a music file. */
data class SongTags(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genres: List<String> = emptyList(),
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val track: Int? = null,
    val disc: Int? = null,
    val composer: String? = null,
    val durationMs: Long = 0,
)

data class Album(
    val name: String,
    val artist: String,
    val year: Int?,
    val songs: List<Song>,
    /** Newest file modified time in the album, used for "recently added". */
    val addedAt: Long = songs.maxOfOrNull { it.modified } ?: 0,
)

data class Artist(
    val name: String,
    val albumCount: Int,
    val songCount: Int,
)

/** A genre or custom tag with the number of songs that carry it. */
data class Facet(
    val name: String,
    val songCount: Int,
)
