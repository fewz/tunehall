package app.musicplayer.ui.playlists

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.ui.graphics.vector.ImageVector
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.SongSort
import app.musicplayer.core.model.Song
import app.musicplayer.core.stats.StatsFile

/** Lists computed from the index and stats.json; nothing is stored for them. */
enum class SmartList(val id: String, val title: String, val icon: ImageVector) {
    Favorites("favorites", "Favorites", Icons.Rounded.Favorite),
    RecentlyAdded("recent", "Recently added", Icons.Rounded.NewReleases),
    MostPlayed("most-played", "Most played", Icons.Rounded.TrendingUp),
    RecentlyPlayed("recently-played", "Recently played", Icons.Rounded.History);

    fun songs(library: Library, stats: Map<String, StatsFile>): List<Song> {
        fun Song.stats() = stats[sourceId]?.get(path)
        return when (this) {
            Favorites -> library.songs.filter { it.stats()?.favorite == true }
            RecentlyAdded -> Library.sortSongs(library.songs, SongSort.RecentlyAdded).take(LIMIT)
            MostPlayed -> library.songs
                .filter { (it.stats()?.playCount ?: 0) > 0 }
                .sortedByDescending { it.stats()?.playCount ?: 0 }
                .take(LIMIT)
            RecentlyPlayed -> library.songs
                .filter { (it.stats()?.lastPlayed ?: 0) > 0 }
                .sortedByDescending { it.stats()?.lastPlayed ?: 0 }
                .take(LIMIT)
        }
    }

    companion object {
        const val LIMIT = 200
        fun fromId(id: String?): SmartList? = entries.firstOrNull { it.id == id }
    }
}
