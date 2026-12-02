package app.musicplayer.tags

import android.content.Context
import android.os.ParcelFileDescriptor
import app.musicplayer.core.fs.MusicFileSystem
import app.musicplayer.core.library.LibraryScanner
import app.musicplayer.core.model.Song
import app.musicplayer.core.tags.TagEdit
import app.musicplayer.core.tags.TagMapping
import com.kyant.taglib.AudioPropertiesReadStyle
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.File
import java.io.IOException
import java.util.UUID

/** What to do with the embedded cover. */
sealed interface CoverChange {
    data class Replace(val data: ByteArray, val mimeType: String) : CoverChange
    data object Remove : CoverChange
}

/**
 * Writes tags safely: the song is copied to app storage, TagLib edits the copy, the copy is read back to
 * check it, and only then does it replace the original (on SMB through a temp file + rename, so a dropped
 * connection can't leave a half-written song).
 */
class TagWriter(context: Context) {
    private val workDir = File(context.cacheDir, "tag-edit").apply { mkdirs() }

    init {
        // Leftovers from a crash or a killed app.
        workDir.listFiles()?.forEach { it.delete() }
    }

    /** Returns the song as it is after the write (new size, date and tags). Blocking. */
    fun write(
        fs: MusicFileSystem,
        song: Song,
        edit: TagEdit,
        cover: CoverChange? = null,
        lyrics: String? = null,
    ): Song {
        val ext = song.fileName.substringAfterLast('.', "bin")
        val tmp = File(workDir, "${UUID.randomUUID()}.$ext")
        try {
            val before = fs.stat(song.path) ?: throw IOException("${song.fileName} no longer exists")
            fs.downloadTo(song.path, tmp)
            if (tmp.length() != before.size) throw IOException("Download of ${song.fileName} was incomplete")

            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_WRITE).use { pfd ->
                val metadata = TagLib.getMetadata(pfd.dup().detachFd(), true)
                    ?: throw IOException("Can't read the tags of ${song.fileName} (unsupported or damaged file)")
                val map = TagMapping.applyEdit(metadata.propertyMap, edit)
                if (lyrics != null) {
                    if (lyrics.isBlank()) map.remove("LYRICS") else map["LYRICS"] = arrayOf(lyrics)
                }
                if (!TagLib.savePropertyMap(pfd.dup().detachFd(), map)) {
                    throw IOException("TagLib couldn't write the tags of ${song.fileName}")
                }
                if (cover != null) {
                    val others = metadata.pictures.filterNot { it.pictureType.equals(FRONT_COVER, ignoreCase = true) }
                    val pictures = when (cover) {
                        is CoverChange.Replace -> others + Picture(cover.data, "", FRONT_COVER, cover.mimeType)
                        CoverChange.Remove -> others
                    }
                    if (!TagLib.savePictures(pfd.dup().detachFd(), pictures.toTypedArray())) {
                        throw IOException("TagLib couldn't write the cover of ${song.fileName}")
                    }
                }
            }

            // Read the copy back before touching the original.
            val tags = ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                val audio = TagLib.getAudioProperties(pfd.dup().detachFd(), AudioPropertiesReadStyle.Fast)
                if (audio == null || audio.length <= 0) throw IOException("The edited copy of ${song.fileName} didn't check out; the original was not changed")
                val map = TagLib.getMetadata(pfd.dup().detachFd(), false)?.propertyMap
                    ?: throw IOException("The edited copy of ${song.fileName} can't be read back; the original was not changed")
                TagMapping.fromPropertyMap(map, audio.length.toLong())
            }
            edit.title?.takeIf { it.isNotBlank() }?.let {
                if (tags.title != it.trim()) throw IOException("The title didn't stick in ${song.fileName}; the original was not changed")
            }

            // Someone else changed the file meanwhile? Don't overwrite their version.
            val now = fs.stat(song.path) ?: throw IOException("${song.fileName} was deleted while editing")
            if (now.size != before.size || now.modified != before.modified) {
                throw IOException("${song.fileName} changed on the server while editing; try again")
            }
            fs.uploadFile(song.path, tmp)

            val after = fs.stat(song.path) ?: throw IOException("${song.fileName} is missing after saving")
            return LibraryScanner.songFrom(song.sourceId, after, tags, song.hasLrc)
        } finally {
            tmp.delete()
        }
    }

    private companion object {
        const val FRONT_COVER = "Front Cover"
    }
}
