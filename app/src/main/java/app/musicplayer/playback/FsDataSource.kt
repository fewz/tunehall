package app.musicplayer.playback

import android.content.Context
import android.net.Uri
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
import app.musicplayer.core.fs.FriendlyErrors
import app.musicplayer.core.fs.RandomAccessReader
import app.musicplayer.core.model.Song
import app.musicplayer.fs.FileSystems
import java.io.IOException
import kotlin.math.min

/** Songs are addressed as `msrc://<sourceId>/<path>`; the media id is the song key `<sourceId>:<path>`. */
object MediaItems {
    const val SCHEME = "msrc"

    fun uri(sourceId: String, path: String): Uri =
        Uri.Builder().scheme(SCHEME).authority(sourceId).path("/$path").build()

    fun from(song: Song): MediaItem = MediaItem.Builder()
        .setMediaId(song.key)
        .setUri(uri(song.sourceId, song.path))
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
    fun resolve(item: MediaItem): MediaItem {
        if (item.localConfiguration != null) return item
        val key = item.mediaId
        val sourceId = key.substringBefore(':', "")
        val path = key.substringAfter(':', "")
        if (sourceId.isEmpty() || path.isEmpty()) return item
        return item.buildUpon().setUri(uri(sourceId, path)).build()
    }
}

/** Streams a song from any configured source (SMB or phone folder), with seeking. */
@UnstableApi
class FsDataSource(private val fileSystems: FileSystems) : BaseDataSource(/* isNetwork = */ true) {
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
        val r = try {
            fs.openReader(path)
        } catch (e: Exception) {
            // smbj reports server errors (wrong password, missing file) as runtime exceptions, so catch all.
            throw DataSourceException(FriendlyErrors.describe(e), e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
        }
        reader = r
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
        val n = try {
            reader!!.read(position, buffer, offset, min(length.toLong(), remaining).toInt())
        } catch (e: Exception) {
            throw DataSourceException(FriendlyErrors.describe(e), e, PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED)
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
}

/** Sends `msrc://` URIs to [FsDataSource] and everything else (e.g. http) to the default data source. */
@UnstableApi
class RoutingDataSourceFactory(context: Context, private val fileSystems: FileSystems) : DataSource.Factory {
    private val defaultFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource = Routing(FsDataSource(fileSystems), defaultFactory.createDataSource())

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
