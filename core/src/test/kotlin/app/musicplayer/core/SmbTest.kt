package app.musicplayer.core

import app.musicplayer.core.fs.SmbCredentials
import app.musicplayer.core.fs.SmbFileSystem
import app.musicplayer.core.fs.SmbLocation
import app.musicplayer.core.library.AudioFiles
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test

class SmbLocationTest {
    @Test
    fun `parses addresses`() {
        assertEquals(SmbLocation("192.168.1.20", 445, "Music", ""), SmbLocation.parse("smb://192.168.1.20/Music"))
        assertEquals(SmbLocation("nas", 1445, "data", "media/music"), SmbLocation.parse("SMB://nas:1445/data/media/music/"))
        assertEquals(SmbLocation("100.84.12.7", 445, "Music", "Sub"), SmbLocation.parse("smb://100.84.12.7\\Music\\Sub"))
        assertEquals("smb://nas:1445/data/media/music", SmbLocation.parse("smb://nas:1445/data/media/music").toString())
    }

    @Test(expected = IllegalArgumentException::class)
    fun `share name is required`() {
        SmbLocation.parse("smb://192.168.1.20")
    }
}

/**
 * Talks to a real Samba share. Skipped unless these environment variables are set:
 * SMB_TEST_URL (e.g. smb://192.168.1.20/Music), SMB_TEST_USER, SMB_TEST_PASSWORD.
 * It writes and then deletes `.musicplayer/integration-test.txt`.
 */
class SmbFileSystemIntegrationTest {
    @Test
    fun `list, random read, atomic write and delete`() {
        val url = System.getenv("SMB_TEST_URL").orEmpty()
        assumeTrue("SMB_TEST_URL not set", url.isNotEmpty())
        SmbFileSystem(
            listOf(SmbLocation.parse(url)),
            SmbCredentials(System.getenv("SMB_TEST_USER").orEmpty(), System.getenv("SMB_TEST_PASSWORD").orEmpty()),
        ).use { fs ->
            val root = fs.list("")
            println("Root has ${root.size} entries: ${root.take(10).map { it.name }}")

            // Find one audio file (breadth-first, a few folders deep) and read its first and last bytes.
            val dirs = ArrayDeque(root.filter { it.isDirectory && !AudioFiles.isSkippedDir(it.name) }.map { it.path })
            var audio = root.firstOrNull { !it.isDirectory && AudioFiles.isAudio(it.name) }
            var visited = 0
            while (audio == null && dirs.isNotEmpty() && visited < 50) {
                val entries = fs.list(dirs.removeFirst()); visited++
                audio = entries.firstOrNull { !it.isDirectory && AudioFiles.isAudio(it.name) }
                dirs.addAll(entries.filter { it.isDirectory && !AudioFiles.isSkippedDir(it.name) }.map { it.path })
            }
            if (audio != null) {
                fs.openReader(audio.path).use { r ->
                    assertEquals(audio.size, r.size)
                    val head = ByteArray(16)
                    assert(r.read(0, head, 0, head.size) > 0)
                    val tail = ByteArray(16)
                    assert(r.read(r.size - 16, tail, 0, 16) > 0)
                    println("Read head and tail of ${audio.path} (${r.size} bytes)")
                }
            }

            val path = ".musicplayer/integration-test.txt"
            val data = "hello from the music player test".toByteArray()
            fs.writeBytes(path, data)
            assertArrayEquals(data, fs.readBytes(path))
            assertFalse(fs.exists("$path.tmp"))
            fs.delete(path)
            assertFalse(fs.exists(path))
            println("Connected via ${fs.activeLocation}")
        }
    }
}
