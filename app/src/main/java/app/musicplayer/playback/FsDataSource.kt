package app.musicplayer.playback

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.TransferListener
import app.musicplayer.BuildConfig
import app.musicplayer.core.fs.BlockCache
import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.fs.RandomAccessReader
import app.musicplayer.core.model.Song
import app.musicplayer.data.SmbSourceConfig
import app.musicplayer.fs.FileSystems
import java.io.IOException
import kotlin.math.min

/**
 * Songs are addressed as `msrc://<sourceId>/<path>?v=<modified>-<size>`; the media id is the song key `<sourceId>:<path>`.
 * The version names the song's cache entry, so a file changed on the server is not played from an old cached copy.
 */
object MediaItems {
    const val SCHEME = "msrc"
    private const val VERSION = "v"

    fun uri(sourceId: String, path: String, version: String? = null): Uri =
        Uri.Builder().scheme(SCHEME).authority(sourceId).path("/$path")
            .apply { if (version != null) appendQueryParameter(VERSION, version) }
            .build()

    fun version(song: Song): String = "${song.modified}-${song.size}"

    fun version(uri: Uri): String = uri.getQueryParameter(VERSION).orEmpty()

    fun from(song: Song): MediaItem = MediaItem.Builder()
        .setMediaId(song.key)
        .setUri(uri(song.sourceId, song.path, version(song)))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(song.title)
                .setArtist(song.artist.ifBlank { null })
                .setAlbumTitle(song.album.ifBlank { null })
                .setAlbumArtist(song.albumArtist.ifBlank { null })
                .setGenre(song.genres.firstOrNull())
                .setTrackNumber(song.track)
                .setDiscNumber(song.disc)
                .setReleaseYear(song.year)
                .setDurationMs(song.durationMs.takeIf { it > 0 })
                .setIsPlayable(true)
                .setIsBrowsable(false)
                .build()
        )
        .build()

    /** Rebuilds the playable URI from the media id (items coming from controllers may not carry it). */
    fun resolve(item: MediaItem, find: (String) -> Song? = { null }): MediaItem {
        if (item.localConfiguration != null) return item
        val key = item.mediaId
        val sourceId = key.substringBefore(':', "")
        val path = key.substringAfter(':', "")
        if (sourceId.isEmpty() || path.isEmpty()) return item
        return item.buildUpon().setUri(uri(sourceId, path, find(key)?.let(::version))).build()
    }
}

/**
 * Streams a song from any configured source, with seeking. Songs on a network share go through [cache]
 * (large block reads, kept on disk, file handle reused across seeks); phone folders are read directly.
 */
@UnstableApi
class FsDataSource(private val fileSystems: FileSystems, private val cache: BlockCache?) : BaseDataSource(/* isNetwork = */ true) {
    private var reader: RandomAccessReader? = null
    private var uri: Uri? = null
    private var position = 0L
    private var remaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        transferInitializing(dataSpec)
        val sourceId = dataSpec.uri.authority.orEmpty()
        val path = dataSpec.uri.path.orEmpty().removePrefix("/")
        val fs = fileSystems.get(sourceId)
            ?: throw DataSourceException("This song's source was removed", IOException("Source not available"), PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND)
        val started = SystemClock.elapsedRealtime()
        val useCache = cache != null && fileSystems.config(sourceId) is SmbSourceConfig
        val r = try {
            if (useCache) cache!!.open("$sourceId:$path", MediaItems.version(dataSpec.uri)) { fs.openReader(path) }
            else fs.openReader(path)
        } catch (e: Exception) {
            // smbj reports server errors (wrong password, missing file) as runtime exceptions, so catch all.
            throw DataSourceException(FriendlyErrors.describe(e), e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        reader = r
        if (DEBUG) Log.d(TAG, "open ${path.substringAfterLast('/')} @${dataSpec.position} cached=$useCache in ${SystemClock.elapsedRealtime() - started} ms")
        position = dataSpec.position
        if (position > r.size) throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) dataSpec.length else r.size - position
        opened = true
        transferStarted(dataSpec)
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val started = if (DEBUG) SystemClock.elapsedRealtime() else 0L
        val n = try {
            reader!!.read(position, buffer, offset, min(length.toLong(), remaining).toInt())
        } catch (e: Exception) {
            throw DataSourceException(FriendlyErrors.describe(e), e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        if (DEBUG) {
            val ms = SystemClock.elapsedRealtime() - started
            if (ms >= SLOW_READ_MS) Log.d(TAG, "slow read $length B @$position: $ms ms")
        }
        if (n <= 0) return C.RESULT_END_OF_INPUT
        position += n
        remaining -= n
        bytesTransferred(n)
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        uri = null
        try {
            reader?.close()
        } finally {
            reader = null
            if (opened) {
                opened = false
                transferEnded()
            }
        }
    }

    private companion object {
        const val TAG = "FsDataSource"
        val DEBUG = BuildConfig.DEBUG
        const val SLOW_READ_MS = 30L
    }
}

/** Sends `msrc://` URIs to [FsDataSource] and everything else (e.g. http) to the default data source. */
@UnstableApi
class RoutingDataSourceFactory(
    context: Context,
    private val fileSystems: FileSystems,
    private val cache: BlockCache?,
) : DataSource.Factory {
    private val defaultFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource = Routing(FsDataSource(fileSystems, cache), defaultFactory.createDataSource())

    private class Routing(private val fs: DataSource, private val other: DataSource) : DataSource {
        private var active: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            fs.addTransferListener(transferListener)
            other.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val target = if (dataSpec.uri.scheme == MediaItems.SCHEME) fs else other
            active = target
            return target.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active!!.read(buffer, offset, length)

        override fun getUri(): Uri? = active?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = active?.responseHeaders ?: emptyMap()

        override fun close() {
            try {
                active?.close()
            } finally {
                active = null
            }
        }
    }
}
