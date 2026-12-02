package app.musicplayer.artwork

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import app.musicplayer.core.model.Song
import app.musicplayer.fs.FileSystems
import app.musicplayer.tags.TagLibTagReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max

/**
 * Cover art embedded in the music files (ID3 APIC, FLAC PICTURE, MP4 covr).
 * Read once with TagLib, scaled to [MAX_PX] and kept as a small JPEG in the cache folder, so later
 * plays don't touch the network. Songs without a cover are remembered too.
 */
class ArtworkRepository(
    context: Context,
    private val fileSystems: FileSystems,
    private val tagReader: TagLibTagReader,
) {
    private val dir = File(context.cacheDir, "artwork").apply { mkdirs() }
    private val bitmaps = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val missing = ConcurrentHashMap.newKeySet<String>()
    /** One file read per song at a time, even if several screens ask at once. */
    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Network reads at a time, so scrolling a long list doesn't flood the share. */
    private val reads = Semaphore(3)

    /** Cached bitmap, if already loaded (for drawing the first frame without a flash). */
    fun peek(song: Song, sizePx: Int): Bitmap? = bitmaps.get(cacheKey(song) + tier(sizePx))

    /** The cover decoded for about [sizePx] pixels: small thumbnails for lists, full size for the player. */
    suspend fun bitmap(song: Song, sizePx: Int = MAX_PX): Bitmap? {
        val memKey = cacheKey(song) + tier(sizePx)
        bitmaps.get(memKey)?.let { return it }
        val bytes = jpeg(song) ?: return null
        return withContext(Dispatchers.Default) {
            val target = tier(sizePx)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
                ?.also { bitmaps.put(memKey, it) }
        }
    }

    private fun tier(sizePx: Int) = if (sizePx <= THUMB_PX) THUMB_PX else MAX_PX

    /** The scaled cover as JPEG bytes (used for the notification and lock screen), or null if the file has none. */
    suspend fun jpeg(song: Song): ByteArray? {
        val key = cacheKey(song)
        if (key in missing) return null
        val file = File(dir, "$key.jpg")
        val none = File(dir, "$key.none")
        return locks.getOrPut(key) { Mutex() }.withLock {
            withContext(Dispatchers.IO) {
                if (file.exists()) return@withContext file.readBytes()
                if (key in missing) return@withContext null
                if (none.exists()) {
                    missing += key
                    return@withContext null
                }
                var failed = false
                val scaled = reads.withPermit {
                    runCatching { readAndScale(song) }
                        .onFailure { failed = true; Log.w(TAG, "Couldn't read cover of ${song.path}", it) }
                        .getOrNull()
                }
                if (scaled == null) {
                    missing += key
                    // A file with no cover is remembered across restarts; a failed read (share offline) is retried next launch.
                    if (!failed) runCatching { none.createNewFile() }
                    null
                } else {
                    val tmp = File(dir, "$key.tmp")
                    tmp.writeBytes(scaled)
                    tmp.renameTo(file)
                    scaled
                }
            }
        }
    }

    private fun readAndScale(song: Song): ByteArray? {
        val fs = fileSystems.get(song.sourceId) ?: return null
        val data = tagReader.frontCover(fs, song.path)?.data?.takeIf { it.isNotEmpty() } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_PX) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return null
        val scale = MAX_PX.toFloat() / max(decoded.width, decoded.height)
        val bitmap = if (scale < 1f) {
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).toInt().coerceAtLeast(1), (decoded.height * scale).toInt().coerceAtLeast(1), true)
        } else decoded
        return ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
            out.toByteArray()
        }
    }

    /** Changes when the file changes (e.g. after editing its cover), so stale art isn't shown. */
    private fun cacheKey(song: Song): String {
        val raw = "${song.key}|${song.size}|${song.modified}"
        return MessageDigest.getInstance("SHA-1").digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "Artwork"
        const val MAX_PX = 600
        const val THUMB_PX = 200
    }
}
