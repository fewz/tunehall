package app.musicplayer.core

import app.musicplayer.core.library.AlbumSort
import app.musicplayer.core.library.FolderInfo
import app.musicplayer.core.library.Library
import app.musicplayer.core.library.LibraryQuery
import app.musicplayer.core.library.SongSort
import app.musicplayer.core.model.Facet
import app.musicplayer.core.model.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryTest {

    private fun song(title: String, artist: String, album: String, genres: List<String>, tags: List<String>, track: Int? = null) =
        Song("s", "$artist/$album/$title.flac", 1, 1, title, artist, album, genres = genres, tags = tags, track = track)

    private val library = Library(
        listOf(
            song("Porchlight", "Harbor Lane", "Low Tide Radio", listOf("Indie"), listOf("singalong"), track = 2),
            song("Northern Lights", "Harbor Lane", "Low Tide Radio", listOf("Indie", "Folk"), listOf("chill", "rainy day"), track = 1),
            song("Steam Rising", "The Quiet Hours", "Kettle & Steam", listOf("Jazz"), listOf("Chill", "rainy day")),
            song("Orbit Song", "Mira Okafor", "Paper Satellites", listOf("electronic"), listOf("late night", "chill")),
        )
    )

    @Test
    fun `groups albums and orders tracks`() {
        val album = library.albums.first { it.name == "Low Tide Radio" }
        assertEquals("Harbor Lane", album.artist)
        assertEquals(listOf("Northern Lights", "Porchlight"), album.songs.map { it.title })
        assertEquals(3, library.albums.size)
    }

    @Test
    fun `genre and tag facets merge different casing`() {
        assertEquals(Facet("chill", 3), library.tags.first { it.name.equals("chill", true) })
        assertEquals(listOf("electronic", "Folk", "Indie", "Jazz"), library.genres.map { it.name })
    }

    @Test
    fun `genres match any, tags match any or all`() {
        fun titles(q: LibraryQuery) = library.query(q).map { it.title }.sorted()

        assertEquals(listOf("Northern Lights", "Steam Rising"), titles(LibraryQuery(genres = setOf("folk", "JAZZ"))))
        assertEquals(
            listOf("Northern Lights", "Orbit Song", "Steam Rising"),
            titles(LibraryQuery(tags = setOf("chill", "rainy day"))),
        )
        assertEquals(
            listOf("Northern Lights", "Steam Rising"),
            titles(LibraryQuery(tags = setOf("chill", "rainy day"), matchAllTags = true)),
        )
        assertEquals(listOf("Northern Lights"), titles(LibraryQuery(genres = setOf("Indie"), tags = setOf("chill"))))
    }

    @Test
    fun `text search covers title, artist, album, genres and tags`() {
        assertEquals(2, library.query(LibraryQuery(text = "harbor")).size)
        assertEquals(1, library.query(LibraryQuery(text = "kettle")).size)
        assertEquals(1, library.query(LibraryQuery(text = "orbit")).size)
        assertEquals(1, library.query(LibraryQuery(text = "jazz")).size)
        assertEquals(1, library.query(LibraryQuery(text = "late ni")).size)
    }

    @Test
    fun `sorting`() {
        val songs = listOf(
            Song("s", "b.flac", modified = 300, size = 1, title = "B", artist = "Zed", album = "Two", year = 1999),
            Song("s", "a.flac", modified = 100, size = 1, title = "a", artist = "Amy", album = "One", year = 2020),
            Song("s", "c.flac", modified = 200, size = 1, title = "C", artist = "Amy", album = "Three"),
        )
        fun titles(sort: SongSort) = Library.sortSongs(songs, sort).map { it.title }
        assertEquals(listOf("a", "B", "C"), titles(SongSort.Title))
        assertEquals(listOf("a", "C", "B"), titles(SongSort.Artist))
        assertEquals(listOf("a", "B", "C"), titles(SongSort.Year))
        assertEquals(listOf("B", "C", "a"), titles(SongSort.RecentlyAdded))

        val albums = Library(songs).albums
        assertEquals(listOf("Two", "Three", "One"), Library.sortAlbums(albums, AlbumSort.RecentlyAdded).map { it.name })
        assertEquals(listOf("One", "Two", "Three"), Library.sortAlbums(albums, AlbumSort.Year).map { it.name })
    }

    @Test
    fun `folder view from the index`() {
        val lib = Library(
            listOf(
                Song("home", "Harbor Lane/Low Tide Radio/01 a.flac", 1, 1, "a"),
                Song("home", "Harbor Lane/Low Tide Radio/02 b.flac", 1, 1, "b"),
                Song("home", "Harbor Lane/single.mp3", 1, 1, "single"),
                Song("home", "Juno Vale/x.flac", 1, 1, "x"),
                Song("phone", "Other/y.flac", 1, 1, "y"),
            )
        )
        val root = lib.folder("home", "")
        assertEquals(listOf(FolderInfo("Harbor Lane", "Harbor Lane", 3), FolderInfo("Juno Vale", "Juno Vale", 1)), root.folders)
        assertEquals(emptyList<Song>(), root.songs)

        val harbor = lib.folder("home", "Harbor Lane")
        assertEquals(listOf(FolderInfo("Low Tide Radio", "Harbor Lane/Low Tide Radio", 2)), harbor.folders)
        assertEquals(listOf("single"), harbor.songs.map { it.title })
    }
}
