package app.musicplayer.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import app.musicplayer.MusicApp
import app.musicplayer.core.tags.ReplayGain
import app.musicplayer.core.tags.ReplayGainInfo
import app.musicplayer.core.tags.ReplayGainMode
import app.musicplayer.ui.MainActivity
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Background playback: notification, lock screen, Bluetooth buttons, audio focus (all via Media3),
 * plus the equalizer, ReplayGain, speed, sleep timer, and the browse tree for Android Auto.
 */
@UnstableApi
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var queueStore: QueueStore
    private val container get() = (application as MusicApp).container
    private val effects = AudioEffectsController()
    private lateinit var browser: LibraryBrowser
    private lateinit var prefetcher: StreamPrefetcher

    override fun onCreate() {
        super.onCreate()
        queueStore = QueueStore(File(filesDir, "queue.json"))
        browser = LibraryBrowser(container)
        prefetcher = StreamPrefetcher(container.fileSystems, container.streamCache, scope)

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(RoutingDataSourceFactory(this, container.fileSystems, container.streamCache)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            // Large buffer to ride out Wi-Fi hiccups when streaming from the share, but start playing after 1 s
            // of audio, so a seek resumes quickly (the stream cache usually has the data on disk already).
            .setLoadControl(DefaultLoadControl.Builder().setBufferDurationsMs(30_000, 120_000, 1_000, 2_000).build())
            .build()

        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // Adding cover art replaces the item in place; that's still the same song.
                val sameSong = reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId == lastItemId
                lastItemId = mediaItem?.mediaId
                if (sameSong) return
                countedForCurrentItem = false
                applyReplayGain(player)
                attachArtwork(player)
                if (player.playWhenReady) prefetchAhead(player)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) prefetchAhead(player)
            }

            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                effects.attach(audioSessionId, container.audioSettings.config.value)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // "Stop after this song" has done its job.
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && container.sleepTimer.timer.value == SleepTimer.EndOfSong) {
                    container.sleepTimer.cancel()
                }
            }

            override fun onEvents(player: Player, events: Player.Events) {
                if (events.containsAny(
                        Player.EVENT_MEDIA_ITEM_TRANSITION,
                        Player.EVENT_TIMELINE_CHANGED,
                        Player.EVENT_IS_PLAYING_CHANGED,
                        Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                        Player.EVENT_REPEAT_MODE_CHANGED,
                    )
                ) saveQueue(player)
            }
        })

        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openApp)
            .build()

        effects.attach(player.audioSessionId, container.audioSettings.config.value)
        watchAudioSettings(player)
        watchSleepTimer(player)
        restoreQueue(player)
        startPlayCounter(player)
    }

    // ---- Sound settings ----

    private fun watchAudioSettings(player: ExoPlayer) = scope.launch {
        var lastRg: Pair<ReplayGainMode, Float>? = null
        container.audioSettings.config.collect { config ->
            effects.attach(player.audioSessionId, config)
            if (player.playbackParameters.speed != config.speed) {
                player.playbackParameters = PlaybackParameters(config.speed)
            }
            val rg = config.replayGain to config.preampDb
            if (rg != lastRg) {
                lastRg = rg
                applyReplayGain(player)
            }
        }
    }

    private val gainCache = object : LinkedHashMap<String, ReplayGainInfo>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ReplayGainInfo>?) = size > 200
    }
    private var gainJob: Job? = null
    /** Volume set by ReplayGain; the sleep-timer fade scales from this. */
    private var baseVolume = 1f

    /** Sets the volume for the current song's ReplayGain, and reads the next song's gain ahead of time. */
    private fun applyReplayGain(player: Player) {
        val config = container.audioSettings.config.value
        gainJob?.cancel()
        if (config.replayGain == ReplayGainMode.Off) {
            setBaseVolume(player, 1f)
            return
        }
        val current = player.currentMediaItem?.mediaId
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }?.let { player.getMediaItemAt(it).mediaId }
        gainJob = scope.launch {
            val info = current?.let { gainFor(it) } ?: ReplayGainInfo()
            setBaseVolume(player, ReplayGain.volume(info, config.replayGain, config.preampDb))
            next?.let { gainFor(it) }
        }
    }

    private suspend fun gainFor(key: String): ReplayGainInfo {
        synchronized(gainCache) { gainCache[key] }?.let { return it }
        val song = container.library.library.value.find(key) ?: return ReplayGainInfo()
        val info = withContext(Dispatchers.IO) {
            runCatching {
                val fs = container.fileSystems.get(song.sourceId) ?: return@runCatching ReplayGainInfo()
                container.tagReader.replayGain(fs, song.path)
            }.getOrDefault(ReplayGainInfo())
        }
        synchronized(gainCache) { gainCache[key] = info }
        return info
    }

    private fun setBaseVolume(player: Player, volume: Float) {
        baseVolume = volume
        if (!fading) player.volume = volume
    }

    // ---- Stream cache ----

    /** Downloads the rest of the playing song, then the next one, so seeking doesn't wait for the network. */
    private fun prefetchAhead(player: Player) {
        val lib = container.library.library.value
        val current = player.currentMediaItem?.mediaId?.let(lib::find) ?: return
        val next = player.nextMediaItemIndex.takeIf { it != C.INDEX_UNSET }
            ?.let { lib.find(player.getMediaItemAt(it).mediaId) }
        val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: current.durationMs
        val startBytes = if (duration > 0) current.size * player.currentPosition.coerceAtLeast(0) / duration else 0L
        prefetcher.prefetch(listOfNotNull(current, next), startBytes)
    }

    // ---- Cover art for the notification, lock screen, Bluetooth and Android Auto ----

    private var artJob: Job? = null

    /** Puts the playing song's embedded cover into its metadata, which Media3 passes on to the notification. */
    private fun attachArtwork(player: Player) {
        artJob?.cancel()
        val index = player.currentMediaItemIndex
        val item = player.currentMediaItem ?: return
        if (item.mediaMetadata.artworkData != null) return
        val song = container.library.library.value.find(item.mediaId) ?: return
        artJob = scope.launch {
            val jpeg = container.artwork.jpeg(song) ?: return@launch
            // The queue may have moved on while the cover was loading.
            if (index >= player.mediaItemCount || player.getMediaItemAt(index).mediaId != item.mediaId) return@launch
            val current = player.getMediaItemAt(index)
            if (current.mediaMetadata.artworkData != null) return@launch
            val metadata = current.mediaMetadata.buildUpon()
                .setArtworkData(jpeg, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .build()
            // Same URI, so playback carries on without a hiccup.
            player.replaceMediaItem(index, current.buildUpon().setMediaMetadata(metadata).build())
        }
    }

    // ---- Sleep timer ----

    private var fading = false

    private fun watchSleepTimer(player: ExoPlayer) = scope.launch {
        var job: Job? = null
        container.sleepTimer.timer.collect { timer ->
            job?.cancel()
            fading = false
            player.volume = baseVolume
            player.pauseAtEndOfMediaItems = timer == SleepTimer.EndOfSong
            if (timer is SleepTimer.At) {
                job = launch {
                    val fadeMs = 15_000L
                    delay((timer.endsAt - SystemClock.elapsedRealtime() - fadeMs).coerceAtLeast(0))
                    // Fade out over the last 15 seconds, then pause and put the volume back.
                    fading = true
                    val steps = 30
                    for (i in steps downTo 1) {
                        player.volume = baseVolume * i / steps
                        delay(fadeMs / steps)
                    }
                    player.pause()
                    fading = false
                    player.volume = baseVolume
                    container.sleepTimer.cancel()
                }
            }
        }
    }

    // ---- Play counts ----

    private var countedForCurrentItem = false
    private var lastItemId: String? = null

    /** Counts a play once a song has played 30 s, or half its length if shorter. Writes go to stats.json. */
    private fun startPlayCounter(player: Player) {
        val stats = container.stats
        scope.launch {
            while (true) {
                delay(2_000)
                if (countedForCurrentItem || !player.isPlaying) continue
                val key = player.currentMediaItem?.mediaId ?: continue
                val duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }
                val threshold = if (duration != null) minOf(30_000L, duration / 2) else 30_000L
                if (player.currentPosition >= threshold) {
                    countedForCurrentItem = true
                    stats.recordPlay(key)
                }
            }
        }
    }

    // ---- Session ----

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.let {
            saveQueue(it.player)
            it.player.release()
            it.release()
        }
        session = null
        prefetcher.cancel()
        effects.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun saveQueue(player: Player) {
        val keys = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val state = QueueState(keys, player.currentMediaItemIndex, player.currentPosition, player.shuffleModeEnabled, player.repeatMode)
        scope.launch(Dispatchers.IO) { runCatching { queueStore.save(state) } }
    }

    /** Puts the last queue back (paused) once the library index is loaded. Playback starts when the user presses play. */
    private fun restoreQueue(player: ExoPlayer) {
        val library = container.library
        scope.launch {
            val state = withContext(Dispatchers.IO) { queueStore.load() } ?: return@launch
            library.awaitLoaded()
            if (player.mediaItemCount > 0) return@launch
            val lib = library.library.value
            val items = state.keys.mapNotNull { key -> lib.find(key)?.let(MediaItems::from) }
            if (items.isEmpty()) return@launch
            val index = state.index.coerceIn(0, items.lastIndex)
            player.setMediaItems(items, index, state.positionMs.coerceAtLeast(0))
            player.shuffleModeEnabled = state.shuffle
            player.repeatMode = state.repeatMode
            attachArtwork(player)
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(this@PlaybackService.browser.root(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val all = this@PlaybackService.browser.children(parentId)
            val from = (page.toLong() * pageSize).coerceAtMost(all.size.toLong()).toInt()
            val to = (from.toLong() + pageSize).coerceAtMost(all.size.toLong()).toInt()
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(all.subList(from, to)), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val item = this@PlaybackService.browser.item(mediaId)
            return Futures.immediateFuture(
                if (item != null) LibraryResult.ofItem(item, null) else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.map { item -> MediaItems.resolve(item, container.library.library.value::find) }.toMutableList())

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val (items, start) = browser.expand(mediaItems, startIndex)
            val position = if (start == startIndex) startPositionMs else C.TIME_UNSET
            return Futures.immediateFuture(MediaSession.MediaItemsWithStartPosition(items, start, position))
        }
    }
}

@Serializable
data class QueueState(
    val keys: List<String>,
    val index: Int,
    val positionMs: Long,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
)

/** Queue and position in a small JSON file (no database). */
class QueueStore(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true }

    fun load(): QueueState? = runCatching {
        if (file.exists()) json.decodeFromString(QueueState.serializer(), file.readText()) else null
    }.getOrNull()

    fun save(state: QueueState) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(QueueState.serializer(), state))
        tmp.renameTo(file)
    }
}
