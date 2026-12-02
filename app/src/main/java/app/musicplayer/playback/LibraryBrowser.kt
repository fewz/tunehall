package app.musicplayer.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import app.musicplayer.AppContainer
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.LibraryQuery
import app.musicplayer.core.model.Song
import app.musicplayer.ui.playlists.SmartList

/**
 * The browse tree shown by Android Auto (and other media browsers):
 * root → Favorites, Recently added, Most played, Playlists, Albums, Artists → songs.
 *
 * Songs inside a list get the id `<listId>|<songKey>`, so tapping one plays the whole list from that song.
 */
class LibraryBrowser(private val container: AppContainer) {

    fun root(): MediaItem = folder(ROOT, "Music", MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)

    fun children(parentId: String): List<MediaItem> {
        val library = container.library.library.value
        return when {
            parentId == ROOT -> listOf(
                folder(SMART + SmartList.Favorites.id, SmartList.Favorites.title, MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(SMART + SmartList.RecentlyAdded.id, SmartList.RecentlyAdded.title, MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(SMART + SmartList.MostPlayed.id, SmartList.MostPlayed.title, MediaMetadata.MEDIA_TYPE_PLAYLIST),
                folder(PLAYLISTS, "Playlists", MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                folder(ALBUMS, "Albums", MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                folder(ARTISTS, "Artists", MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
            )
            parentId == PLAYLISTS -> container.playlists.playlists.value.map {
                folder(PLAYLIST + it.key, it.name, MediaMetadata.MEDIA_TYPE_PLAYLIST, "${it.songPaths.size} songs")
            }
            parentId == ALBUMS -> library.albums.map {
                folder(ALBUM + it.artist + SEP + it.name, it.name, MediaMetadata.MEDIA_TYPE_ALBUM, it.artist)
            }
            parentId == ARTISTS -> library.artists.map {
                folder(ARTIST + it.name, it.name, MediaMetadata.MEDIA_TYPE_ARTIST, "${it.songCount} songs")
            }
            else -> songsOf(parentId, library).map { songItem(parentId, it) }
        }
    }

    /** Songs of a browsable list, or empty if [listId] isn't one. */
    fun songsOf(listId: String, library: Library = container.library.library.value): List<Song> = when {
        listId.startsWith(SMART) -> SmartList.fromId(listId.removePrefix(SMART))?.songs(library, container.stats.stats.value).orEmpty()
        listId.startsWith(PLAYLIST) -> container.playlists.find(listId.removePrefix(PLAYLIST))
            ?.let { p -> p.songPaths.mapNotNull { library.find(p.sourceId, it) } }.orEmpty()
        listId.startsWith(ALBUM) -> {
            val (artist, album) = listId.removePrefix(ALBUM).split(SEP, limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            library.query(LibraryQuery(album = album, albumArtist = artist))
        }
        listId.startsWith(ARTIST) -> library.query(LibraryQuery(artist = listId.removePrefix(ARTIST)))
        else -> emptyList()
    }

    fun item(id: String): MediaItem? {
        if (id == ROOT) return root()
        val songKey = id.substringAfter(LIST_SEP, id)
        return container.library.library.value.find(songKey)?.let(MediaItems::from)
    }

    /**
     * Turns what a browser asked to play into a queue. A single `<listId>|<songKey>` item expands to the whole
     * list starting at that song; anything else is played as given.
     */
    fun expand(items: List<MediaItem>, startIndex: Int): Pair<List<MediaItem>, Int> {
        val library = container.library.library.value
        val single = items.singleOrNull()
        if (single != null && LIST_SEP in single.mediaId) {
            val listId = single.mediaId.substringBefore(LIST_SEP)
            val key = single.mediaId.substringAfter(LIST_SEP)
            val songs = songsOf(listId, library)
            if (songs.isNotEmpty()) {
                return songs.map(MediaItems::from) to songs.indexOfFirst { it.key == key }.coerceAtLeast(0)
            }
        }
        val resolved = items.map { item ->
            val key = item.mediaId.substringAfter(LIST_SEP, item.mediaId)
            library.find(key)?.let(MediaItems::from) ?: MediaItems.resolve(item)
        }
        return resolved to startIndex
    }

    private fun songItem(listId: String, song: Song): MediaItem =
        MediaItems.from(song).buildUpon().setMediaId(listId + LIST_SEP + song.key).build()

    private fun folder(id: String, title: String, type: Int, subtitle: String? = null) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIsBrowsable(true)
                .setIsPlayable(false)
                .setMediaType(type)
                .build()
        )
        .build()

    companion object {
        const val ROOT = "root"
        private const val SMART = "smart:"
        private const val PLAYLISTS = "playlists"
        private const val PLAYLIST = "pl:"
        private const val ALBUMS = "albums"
        private const val ALBUM = "al:"
        private const val ARTISTS = "artists"
        private const val ARTIST = "ar:"
        private const val SEP = "\u001F"
        const val LIST_SEP = "|"
    }
}
