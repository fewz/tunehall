package app.musicplayer.core.tags

import app.musicplayer.core.model.SongTags

/**
 * Converts between TagLib's "property map" (format-independent keys such as TITLE, GENRE) and [SongTags].
 *
 * Custom tags use the key [DEFAULT_CUSTOM_TAGS_KEY]. TagLib stores an unknown key as a repeated Vorbis comment
 * (FLAC/OGG/Opus), a TXXX frame (MP3) or a freeform `----:com.apple.iTunes:` atom (M4A), all multi-valued.
 */
object TagMapping {
    const val DEFAULT_CUSTOM_TAGS_KEY = "TAGS"

    private val multiSeparators = Regex("[;\u0000]")

    fun fromPropertyMap(
        map: Map<String, Array<String>>,
        durationMs: Long,
        customTagsKey: String = DEFAULT_CUSTOM_TAGS_KEY,
    ): SongTags {
        fun raw(key: String): List<String> =
            map.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value?.toList().orEmpty()

        fun first(key: String): String? = raw(key).map { it.trim() }.firstOrNull { it.isNotEmpty() }

        fun multi(key: String): List<String> {
            val seen = LinkedHashMap<String, String>()
            raw(key).flatMap { it.split(multiSeparators) }
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .forEach { seen.putIfAbsent(it.lowercase(), it) }
            return seen.values.toList()
        }

        fun number(key: String): Int? = first(key)?.substringBefore('/')?.trim()?.toIntOrNull()

        return SongTags(
            title = first("TITLE"),
            artist = first("ARTIST"),
            album = first("ALBUM"),
            albumArtist = first("ALBUMARTIST"),
            genres = multi("GENRE"),
            tags = multi(customTagsKey),
            year = first("DATE")?.take(4)?.toIntOrNull() ?: first("YEAR")?.take(4)?.toIntOrNull(),
            track = number("TRACKNUMBER"),
            disc = number("DISCNUMBER"),
            composer = first("COMPOSER"),
            durationMs = durationMs,
        )
    }

    /**
     * Applies [edit] on top of the file's existing property map. Keys the app doesn't know are kept unchanged.
     * Returns a new map, ready for TagLib's savePropertyMap.
     */
    fun applyEdit(
        existing: Map<String, Array<String>>,
        edit: TagEdit,
        customTagsKey: String = DEFAULT_CUSTOM_TAGS_KEY,
    ): HashMap<String, Array<String>> {
        val out = HashMap<String, Array<String>>()
        existing.forEach { (k, v) -> out[k.uppercase()] = v }

        fun setText(key: String, value: String?) {
            if (value == null) return
            val v = value.trim()
            if (v.isEmpty()) out.remove(key) else out[key] = arrayOf(v)
        }

        fun setList(key: String, values: List<String>?) {
            if (values == null) return
            val clean = values.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
            if (clean.isEmpty()) out.remove(key) else out[key] = clean.toTypedArray()
        }

        setText("TITLE", edit.title)
        setText("ARTIST", edit.artist)
        setText("ALBUM", edit.album)
        setText("ALBUMARTIST", edit.albumArtist)
        setText("DATE", edit.year)
        setText("TRACKNUMBER", edit.track)
        setText("DISCNUMBER", edit.disc)
        setText("COMPOSER", edit.composer)
        setList("GENRE", edit.genres)
        setList(customTagsKey.uppercase(), edit.tags)
        return out
    }
}

/** A tag edit. `null` = leave unchanged; empty string / empty list = remove the field. */
data class TagEdit(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genres: List<String>? = null,
    val tags: List<String>? = null,
    val year: String? = null,
    val track: String? = null,
    val disc: String? = null,
    val composer: String? = null,
)
