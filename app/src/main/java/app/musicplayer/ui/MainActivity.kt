package app.musicplayer.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.musicplayer.AppContainer
import app.musicplayer.MusicApp
import app.musicplayer.core.library.LibraryQuery
import app.musicplayer.ui.library.FolderScreen
import app.musicplayer.ui.library.LibraryScreen
import app.musicplayer.ui.library.SongListScreen
import app.musicplayer.ui.lyrics.LyricsEditorScreen
import app.musicplayer.ui.lyrics.LyricsScreen
import app.musicplayer.ui.lyrics.LyricsSearchScreen
import app.musicplayer.ui.player.MiniPlayer
import app.musicplayer.ui.common.SongArt
import app.musicplayer.ui.common.LocalArtwork
import app.musicplayer.ui.player.NowPlayingScreen
import app.musicplayer.ui.player.QueueScreen
import app.musicplayer.ui.sound.SoundScreen
import app.musicplayer.ui.playlists.PlaylistScreen
import app.musicplayer.ui.playlists.PlaylistsScreen
import app.musicplayer.ui.search.SearchScreen
import app.musicplayer.ui.sources.SourcesScreen
import app.musicplayer.ui.theme.MusicTheme
import app.musicplayer.ui.tags.TagEditorScreen
import app.musicplayer.ui.tags.TagWriteStrip
import app.musicplayer.ui.theme.Palette
import kotlinx.coroutines.flow.merge

class MainActivity : ComponentActivity() {
    private val container: AppContainer get() = (application as MusicApp).container

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { MusicTheme { AppRoot(container) } }
    }

    override fun onStart() {
        super.onStart()
        container.player.connect()
    }

    override fun onStop() {
        container.player.disconnect()
        super.onStop()
    }
}

/** Filter for the generic song list screen, passed through navigation. [special] names a smart list instead. */
data class SongListArgs(
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val genre: String? = null,
    val tag: String? = null,
    val special: String? = null,
) {
    fun route(): String {
        val params = listOf(
            "title" to title, "artist" to artist, "album" to album,
            "albumArtist" to albumArtist, "genre" to genre, "tag" to tag, "special" to special,
        ).filter { it.second != null }.joinToString("&") { "${it.first}=${Uri.encode(it.second)}" }
        return "songs?$params"
    }

    fun query() = LibraryQuery(
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        genres = setOfNotNull(genre),
        tags = setOfNotNull(tag),
    )

    companion object {
        val ARG_NAMES = listOf("title", "artist", "album", "albumArtist", "genre", "tag", "special")
    }
}

private object Routes {
    const val LIBRARY = "library"
    const val PLAYLISTS = "playlists"
    const val SEARCH = "search"
    const val SOURCES = "sources"
    const val SONGS = "songs?title={title}&artist={artist}&album={album}&albumArtist={albumArtist}&genre={genre}&tag={tag}&special={special}"
    const val PLAYLIST = "playlist?key={key}"
    const val FOLDER = "folder?source={source}&dir={dir}"
    const val PLAYER = "player"
    const val LYRICS = "lyrics"
    const val LYRICS_SEARCH = "lyrics-search"
    const val LYRICS_EDITOR = "lyrics-editor"
    const val TAG_EDITOR = "tag-editor"
    const val QUEUE = "queue"
    const val SOUND = "sound"

    /** Full-screen routes without the bottom bar. */
    val immersive = setOf(PLAYER, LYRICS, LYRICS_SEARCH, LYRICS_EDITOR, TAG_EDITOR, QUEUE, SOUND)

    fun playlist(key: String) = "playlist?key=${Uri.encode(key)}"
    fun folder(sourceId: String, dir: String) = "folder?source=${Uri.encode(sourceId)}&dir=${Uri.encode(dir)}"
}

private data class TopLevel(val route: String, val label: String, val icon: ImageVector)

private val topLevels = listOf(
    TopLevel(Routes.LIBRARY, "Library", Icons.Rounded.LibraryMusic),
    TopLevel(Routes.PLAYLISTS, "Playlists", Icons.AutoMirrored.Rounded.QueueMusic),
    TopLevel(Routes.SEARCH, "Search", Icons.Rounded.Search),
    TopLevel(Routes.SOURCES, "Settings", Icons.Rounded.Settings),
)

@Composable
private fun AppRoot(container: AppContainer) {
    val nav = rememberNavController()
    val backStack by nav.currentBackStackEntryAsState()
    val stack by nav.currentBackStack.collectAsStateWithLifecycle()
    val playerState by container.player.state.collectAsStateWithLifecycle()
    val route = backStack?.destination?.route
    val snackbar = remember { SnackbarHostState() }

    // The tab a nested screen (album, playlist, folder) belongs to: the last top-level route on the back stack.
    val currentTab = stack.lastOrNull { e -> topLevels.any { it.route == e.destination.route } }?.destination?.route

    LaunchedEffect(Unit) {
        merge(container.playlists.errors, container.tagEdits.messages).collect { snackbar.showSnackbar(it) }
    }
    val tagWrite by container.tagEdits.state.collectAsStateWithLifecycle()
    val navActions = remember(nav) {
        NavActions(openTagEditor = { songs ->
            container.tagEdits.selection = songs.map { it.key }
            nav.navigate(Routes.TAG_EDITOR) { launchSingleTop = true }
        })
    }

    val openSongs: (SongListArgs) -> Unit = { nav.navigate(it.route()) }
    val openFolder: (String, String) -> Unit = { source, dir -> nav.navigate(Routes.folder(source, dir)) }

    CompositionLocalProvider(LocalNavActions provides navActions, LocalArtwork provides container.artwork) {
    Scaffold(
        // Insets are handled by the bars and each screen; the content only needs room for the bottom bar.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (route !in Routes.immersive) {
                Column {
                    if (tagWrite.running) {
                        TagWriteStrip(tagWrite)
                    }
                    if (playerState.hasMedia) {
                        MiniPlayer(
                            state = playerState,
                            onOpen = { nav.navigate(Routes.PLAYER) { launchSingleTop = true } },
                            onTogglePlay = container.player::togglePlay,
                            onNext = container.player::next,
                            art = {
                                val lib by container.library.library.collectAsStateWithLifecycle()
                                val current = playerState.currentKey?.let(lib::find)
                                SongArt(current, playerState.album.ifBlank { playerState.title }, 44.dp)
                            },
                        )
                    }
                    NavigationBar(containerColor = Palette.Surface1) {
                        topLevels.forEach { t ->
                            NavigationBarItem(
                                selected = currentTab == t.route,
                                onClick = {
                                    if (currentTab == t.route && route != t.route) {
                                        // Tapping the current tab again goes back to its top.
                                        nav.popBackStack(t.route, inclusive = false)
                                    } else {
                                        nav.navigate(t.route) {
                                            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    }
                                },
                                icon = { Icon(t.icon, contentDescription = null) },
                                label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = Palette.OnAccent,
                                    indicatorColor = Palette.Accent,
                                    selectedTextColor = Palette.Text,
                                    unselectedIconColor = Palette.TextMuted,
                                    unselectedTextColor = Palette.TextMuted,
                                ),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        val bottom = PaddingValues(bottom = padding.calculateBottomPadding())
        Box(Modifier.fillMaxSize().padding(bottom).consumeWindowInsets(bottom)) {
            NavHost(nav, startDestination = Routes.LIBRARY) {
                composable(Routes.LIBRARY) {
                    LibraryScreen(
                        container = container,
                        onOpenSongs = openSongs,
                        onOpenSources = { nav.navigate(Routes.SOURCES) { launchSingleTop = true } },
                        onOpenFolder = openFolder,
                    )
                }
                composable(Routes.PLAYLISTS) {
                    PlaylistsScreen(container, onOpenSongs = openSongs, onOpenPlaylist = { nav.navigate(Routes.playlist(it.key)) })
                }
                composable(Routes.SEARCH) {
                    SearchScreen(container, onOpenSongs = openSongs)
                }
                composable(Routes.SOURCES) {
                    SourcesScreen(container, onBack = { nav.popBackStack() }, onOpenSound = { nav.navigate(Routes.SOUND) { launchSingleTop = true } })
                }
                composable(
                    Routes.SONGS,
                    arguments = SongListArgs.ARG_NAMES.map { name ->
                        navArgument(name) { type = NavType.StringType; nullable = true; defaultValue = null }
                    },
                ) { entry ->
                    val a = entry.arguments
                    val args = SongListArgs(
                        title = a?.getString("title").orEmpty(),
                        artist = a?.getString("artist"),
                        album = a?.getString("album"),
                        albumArtist = a?.getString("albumArtist"),
                        genre = a?.getString("genre"),
                        tag = a?.getString("tag"),
                        special = a?.getString("special"),
                    )
                    SongListScreen(container, args, onBack = { nav.popBackStack() }, onOpenSongs = openSongs)
                }
                composable(
                    Routes.PLAYLIST,
                    arguments = listOf(navArgument("key") { type = NavType.StringType; defaultValue = "" }),
                ) { entry ->
                    PlaylistScreen(
                        container,
                        playlistKey = entry.arguments?.getString("key").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpenSongs = openSongs,
                    )
                }
                composable(
                    Routes.FOLDER,
                    arguments = listOf(
                        navArgument("source") { type = NavType.StringType; defaultValue = "" },
                        navArgument("dir") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    FolderScreen(
                        container,
                        sourceId = entry.arguments?.getString("source").orEmpty(),
                        dir = entry.arguments?.getString("dir").orEmpty(),
                        onBack = { nav.popBackStack() },
                        onOpenFolder = openFolder,
                        onOpenSongs = openSongs,
                    )
                }
                composable(Routes.PLAYER) {
                    NowPlayingScreen(
                        container,
                        onClose = { nav.popBackStack() },
                        onOpenLyrics = { nav.navigate(Routes.LYRICS) { launchSingleTop = true } },
                        onOpenQueue = { nav.navigate(Routes.QUEUE) { launchSingleTop = true } },
                        onOpenSound = { nav.navigate(Routes.SOUND) { launchSingleTop = true } },
                    )
                }
                composable(Routes.QUEUE) {
                    QueueScreen(container, onBack = { nav.popBackStack() })
                }
                composable(Routes.SOUND) {
                    SoundScreen(container, onBack = { nav.popBackStack() })
                }
                composable(Routes.LYRICS) {
                    LyricsScreen(
                        container,
                        onClose = { nav.popBackStack() },
                        onSearch = { nav.navigate(Routes.LYRICS_SEARCH) { launchSingleTop = true } },
                        onEdit = { nav.navigate(Routes.LYRICS_EDITOR) { launchSingleTop = true } },
                    )
                }
                composable(Routes.TAG_EDITOR) {
                    TagEditorScreen(container, onClose = { nav.popBackStack() })
                }
                composable(Routes.LYRICS_EDITOR) {
                    LyricsEditorScreen(container, onClose = { nav.popBackStack() })
                }
                composable(Routes.LYRICS_SEARCH) {
                    LyricsSearchScreen(container, onBack = { nav.popBackStack() })
                }
            }
        }
    }
    }
}
