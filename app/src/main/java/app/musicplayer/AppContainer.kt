package app.musicplayer

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import app.musicplayer.core.fs.BlockCache
import app.musicplayer.core.library.IndexStore
import app.musicplayer.core.library.LibraryScanner
import app.musicplayer.core.lyrics.LrcLibClient
import app.musicplayer.core.lyrics.LyricsLoader
import app.musicplayer.core.lyrics.NotFoundMemory
import app.musicplayer.data.AppSettings
import app.musicplayer.data.FolderSourceConfig
import app.musicplayer.lyrics.LyricsRepository
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit
import app.musicplayer.data.PasswordCrypto
import app.musicplayer.data.SourceConfig
import app.musicplayer.data.SourcesStore
import app.musicplayer.fs.FileSystems
import app.musicplayer.library.LibraryRepository
import app.musicplayer.playback.AudioSettings
import app.musicplayer.playback.EqCapabilities
import app.musicplayer.playback.PlayerConnection
import app.musicplayer.playback.SleepTimerState
import app.musicplayer.playlists.PlaylistRepository
import app.musicplayer.stats.StatsRepository
import app.musicplayer.tags.TagEditRepository
import app.musicplayer.tags.TagLibTagReader
import app.musicplayer.tags.TagWriter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MusicApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Manual dependency wiring (small app, no DI framework needed yet). */
class AppContainer(private val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val crypto = PasswordCrypto()
    val sourcesStore = SourcesStore(context)
    val fileSystems = FileSystems(context, crypto)
    val tagReader = TagLibTagReader(context)
    val library = LibraryRepository(
        IndexStore(File(context.filesDir, "library-index.json")),
        fileSystems,
        LibraryScanner(tagReader),
        scope,
    )
    val player = PlayerConnection(context, scope)
    val stats = StatsRepository(context, fileSystems, scope)
    val playlists = PlaylistRepository(fileSystems, scope) { sourceId, path ->
        library.library.value.find(sourceId, path)?.let { s -> listOf(s.artist, s.title).filter { it.isNotBlank() }.joinToString(" - ") }
    }

    val settings = AppSettings(context)
    val audioSettings = AudioSettings(context)
    val sleepTimer = SleepTimerState()
    /** What the phone's equalizer supports; read once, when first needed. */
    val eqCapabilities: EqCapabilities? by lazy { EqCapabilities.probe(context) }
    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()
    private val lrcLib = LrcLibClient(http, "MusicPlayer/${BuildConfig.VERSION_NAME} (Android; personal player)")
    val lyrics = LyricsRepository(
        LyricsLoader(tagReader::lyrics, lrcLib, NotFoundMemory(File(context.filesDir, "lyrics-not-found.json"))),
        lrcLib,
        fileSystems,
        library,
        settings,
        scope,
    )

    val artwork = app.musicplayer.artwork.ArtworkRepository(context, fileSystems, tagReader)

    /** Songs streamed from a network share, kept on disk so seeking and replays don't wait for the network. */
    val streamCache = BlockCache(File(context.cacheDir, "stream"), STREAM_CACHE_BYTES)
    val tagEdits = TagEditRepository(TagWriter(context), tagReader, fileSystems, library, scope, streamCache::invalidate)

    val sources: StateFlow<List<SourceConfig>> =
        sourcesStore.sources.stateIn(scope, SharingStarted.Eagerly, emptyList())

    private var startupScanDone = false
    private val openedSources = HashSet<String>()

    init {
        scope.launch {
            sourcesStore.sources.collect { configs ->
                withContext(Dispatchers.IO) { fileSystems.sync(configs) }
                configs.filter { openedSources.add(it.id) }.forEach(::onSourceOpened)
                if (!startupScanDone) {
                    startupScanDone = true
                    // Songs already in the saved index are shown as they are; the share is only scanned again when
                    // the user presses Refresh. Exceptions: a source never scanned, or whose first scan was cut short.
                    library.awaitLoaded()
                    configs.filter { library.needsStartupScan(it.id) }.forEach { library.rescan(it.id, it.name) }
                }
            }
        }
    }

    private fun onSourceOpened(config: SourceConfig) {
        stats.load(config.id)
        playlists.refresh(config.id)
    }

    fun addSource(config: SourceConfig) = scope.launch {
        withContext(Dispatchers.IO) { fileSystems.sync(sources.value.filterNot { it.id == config.id } + config) }
        sourcesStore.add(config)
        if (openedSources.add(config.id)) onSourceOpened(config)
        library.rescan(config.id, config.name)
    }

    fun removeSource(config: SourceConfig) = scope.launch {
        sourcesStore.remove(config.id)
        openedSources.remove(config.id)
        library.removeSource(config.id)
        stats.remove(config.id)
        playlists.remove(config.id)
        if (config is FolderSourceConfig) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(config.treeUri),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
    }

    fun rescanAll() = sources.value.forEach {
        library.rescan(it.id, it.name)
        playlists.refresh(it.id)
        stats.load(it.id)
    }

    private companion object {
        const val STREAM_CACHE_BYTES = 512L * 1024 * 1024
    }
}
