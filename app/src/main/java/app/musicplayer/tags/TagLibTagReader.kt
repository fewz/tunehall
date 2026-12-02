package app.musicplayer.tags

import android.content.Context
import android.os.ParcelFileDescriptor
import app.musicplayer.core.fs.FileEntry
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.fs.TagRegions
import app.musicplayer.core.library.TagReader
import app.musicplayer.core.model.SongTags
import app.musicplayer.core.tags.ReplayGain
import app.musicplayer.core.tags.ReplayGainInfo
import app.musicplayer.core.tags.TagMapping
import app.musicplayer.fs.SafFileSystem
import com.kyant.taglib.AudioPropertiesReadStyle
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.File

/**
 * Reads tags with TagLib through a file descriptor.
 * - Phone folders: a real descriptor from the content resolver.
 * - SMB: a local sparse copy holding only the tag and stream-info bytes (see [TagRegions]),
 *   so only those bytes cross the network, not the whole song.
 *
 * This used to hand TagLib a StorageManager "proxy" descriptor answered from inside this app. If the app was
 * killed mid-read, the read waited in the kernel forever and the process could never exit, so Android refused
 * to start the app again until the phone was rebooted. Real files can't get stuck like that.
 */
class TagLibTagReader(context: Context) : TagReader {
    private val tempDir = File(context.cacheDir, "tag-read").apply {
        // Leftovers from a run that was killed mid-read.
        listFiles()?.forEach { it.delete() }
        mkdirs()
    }

    override fun read(fs: MusicFileSystem, entry: FileEntry): SongTags = openForRead(fs, entry.path).use { pfd ->
        // TagLib takes ownership of the fd it is given and closes it, so hand it a duplicate each time.
        val metadata = TagLib.getMetadata(pfd.dup().detachFd(), false)
        val audio = TagLib.getAudioProperties(pfd.dup().detachFd(), AudioPropertiesReadStyle.Fast)
        TagMapping.fromPropertyMap(metadata?.propertyMap ?: emptyMap(), (audio?.length ?: 0).toLong())
    }

    /** Lyrics stored in the file's tags (ID3 USLT, Vorbis LYRICS, MP4 ©lyr), if any. */
    fun lyrics(fs: MusicFileSystem, path: String): String? = openForRead(fs, path).use { pfd ->
        TagLib.getMetadata(pfd.dup().detachFd(), false)?.propertyMap?.get("LYRICS")?.firstOrNull { it.isNotBlank() }
    }

    /** ReplayGain / R128 values from the file's tags. */
    fun replayGain(fs: MusicFileSystem, path: String): ReplayGainInfo = openForRead(fs, path).use { pfd ->
        ReplayGain.fromPropertyMap(TagLib.getMetadata(pfd.dup().detachFd(), false)?.propertyMap ?: emptyMap())
    }

    /** Embedded front cover, used for the player artwork. */
    fun frontCover(fs: MusicFileSystem, path: String): Picture? =
        openForRead(fs, path).use { pfd -> TagLib.getFrontCover(pfd.dup().detachFd()) }

    fun openForRead(fs: MusicFileSystem, path: String): ParcelFileDescriptor =
        if (fs is SafFileSystem) fs.openFileDescriptor(path, "r") else openSparseCopy(fs, path)

    private fun openSparseCopy(fs: MusicFileSystem, path: String): ParcelFileDescriptor {
        val tmp = File.createTempFile("tags", ".bin", tempDir.apply { mkdirs() })
        try {
            TagRegions.copySparse(fs, path, tmp)
            return ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
        } finally {
            // The open descriptor keeps the data readable; the name goes away now.
            tmp.delete()
        }
    }
}
