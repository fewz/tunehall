package app.musicplayer.core.fs

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileStandardInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.security.bc.BCSecurityProvider
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.auth.NtlmAuthenticator
import com.hierynomus.smbj.connection.Connection
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.EnumSet
import java.util.concurrent.TimeUnit
import com.hierynomus.smbj.share.File as SmbFile

/** Where a share lives: `smb://host[:port]/share[/sub/folder]`. */
data class SmbLocation(
    val host: String,
    val port: Int,
    val share: String,
    val basePath: String,
) {
    override fun toString(): String =
        "smb://$host${if (port == DEFAULT_PORT) "" else ":$port"}/$share${if (basePath.isEmpty()) "" else "/$basePath"}"

    companion object {
        const val DEFAULT_PORT = 445

        fun parse(url: String): SmbLocation {
            val trimmed = url.trim()
            require(trimmed.startsWith("smb://", ignoreCase = true)) { "Address must start with smb://" }
            val rest = trimmed.substring("smb://".length).replace('\\', '/').trim('/')
            val hostPort = rest.substringBefore('/')
            require(hostPort.isNotEmpty()) { "Address is missing the server name or IP" }
            val parts = rest.substringAfter('/', "").split('/').filter { it.isNotEmpty() }
            require(parts.isNotEmpty()) { "Address is missing the share name, e.g. smb://192.168.1.20/Music" }
            val host = hostPort.substringBefore(':')
            val port = hostPort.substringAfter(':', "").takeIf { it.isNotEmpty() }?.toIntOrNull() ?: DEFAULT_PORT
            return SmbLocation(host, port, parts.first(), parts.drop(1).joinToString("/"))
        }
    }
}

data class SmbCredentials(val username: String, val password: String, val domain: String = "")

/**
 * Network folder over SMB2/3. Tries each address in order (home address first, then Tailscale),
 * keeps one connection open and reconnects once if the connection drops.
 */
class SmbFileSystem(
    private val locations: List<SmbLocation>,
    private val credentials: SmbCredentials,
    private val probeTimeoutMs: Int = 2500,
) : MusicFileSystem {

    init {
        require(locations.isNotEmpty()) { "At least one address is required" }
    }

    private class Conn(
        val connection: Connection,
        val session: Session,
        val share: DiskShare,
        val location: SmbLocation,
    )

    private val client = SMBClient(
        SmbConfig.builder()
            // Android has no Kerberos classes and its JCE lacks MD4: use NTLM (what Samba users log in with)
            // and BouncyCastle for the crypto.
            .withAuthenticators(NtlmAuthenticator.Factory())
            .withSecurityProvider(BCSecurityProvider())
            .withTimeout(20, TimeUnit.SECONDS)
            .withSoTimeout(30, TimeUnit.SECONDS)
            .build()
    )

    @Volatile
    private var conn: Conn? = null

    /** The address currently in use, or null when not connected. */
    val activeLocation: SmbLocation? get() = conn?.location

    @Synchronized
    private fun connection(): Conn {
        conn?.takeIf { it.connection.isConnected }?.let { return it }
        resetQuietly()
        var lastError: Exception? = null
        for (loc in locations) {
            if (!isReachable(loc)) {
                lastError = IOException("${loc.host}:${loc.port} is not reachable")
                continue
            }
            try {
                val c = client.connect(loc.host, loc.port)
                val auth = AuthenticationContext(
                    credentials.username,
                    credentials.password.toCharArray(),
                    credentials.domain.ifEmpty { null },
                )
                val session = c.authenticate(auth)
                val share = session.connectShare(loc.share) as? DiskShare
                    ?: throw IOException("'${loc.share}' is not a folder share")
                return Conn(c, session, share, loc).also { conn = it }
            } catch (e: Exception) {
                lastError = e
            }
        }
        throw IOException("Could not connect to ${locations.joinToString { it.host }}: ${lastError?.message}", lastError)
    }

    private fun isReachable(loc: SmbLocation): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(loc.host, loc.port), probeTimeoutMs) }
        true
    } catch (_: IOException) {
        false
    }

    @Synchronized
    private fun resetQuietly() {
        val c = conn ?: return
        conn = null
        runCatching { c.share.close() }
        runCatching { c.session.close() }
        runCatching { c.connection.close() }
    }

    /**
     * Runs [block]; if the connection really dropped, reconnects and retries once.
     * Server answers ("file not found", "access denied") and interrupted threads (ExoPlayer cancelling a load
     * when you skip or seek) are passed on as they are: resetting then would close every other open file,
     * including the song that is playing.
     */
    private fun <T> withShare(block: (DiskShare, SmbLocation) -> T): T {
        val c = connection()
        return try {
            block(c.share, c.location)
        } catch (e: SMBApiException) {
            throw e
        } catch (e: Exception) {
            if (isInterrupt(e)) throw e
            if (c.connection.isConnected && !isTransportFailure(e)) throw e
            resetIfCurrent(c)
            val again = connection()
            block(again.share, again.location)
        }
    }

    private fun isInterrupt(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(10).any { it is InterruptedException || it is java.io.InterruptedIOException && it !is java.net.SocketTimeoutException }

    private fun isTransportFailure(e: Throwable): Boolean =
        generateSequence(e) { it.cause }.take(10).any {
            it is com.hierynomus.protocol.transport.TransportException || it is java.net.SocketException || it is java.io.EOFException ||
                it.message?.contains("already been closed") == true
        }

    /** Drops the connection only if it is still the one that failed (another thread may have replaced it already). */
    @Synchronized
    private fun resetIfCurrent(c: Conn) {
        if (conn === c) resetQuietly()
    }

    private fun smbPath(loc: SmbLocation, path: String): String =
        listOf(loc.basePath, path.trim('/')).filter { it.isNotEmpty() }.joinToString("/").replace('/', '\\')

    override fun list(dir: String): List<FileEntry> = withShare { share, loc ->
        share.list(smbPath(loc, dir))
            .filter { it.fileName != "." && it.fileName != ".." }
            .map { info ->
                val isDir = (info.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value) != 0L
                FileEntry(
                    path = FsPaths.join(dir, info.fileName),
                    name = info.fileName,
                    isDirectory = isDir,
                    size = if (isDir) 0 else info.endOfFile,
                    modified = info.lastWriteTime.toEpochMillis(),
                )
            }
    }

    override fun openReader(path: String): RandomAccessReader {
        val (file, size) = openForRead(path)
        return SmbReader(path, file, size)
    }

    private fun openForRead(path: String): Pair<SmbFile, Long> = withShare { share, loc ->
        val file = share.openFile(
            smbPath(loc, path),
            EnumSet.of(AccessMask.GENERIC_READ),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OPEN,
            null,
        )
        file to file.getFileInformation(FileStandardInformation::class.java).endOfFile
    }

    override fun exists(path: String): Boolean = withShare { share, loc ->
        val p = smbPath(loc, path)
        share.fileExists(p) || share.folderExists(p)
    }

    override fun writeBytes(path: String, data: ByteArray) {
        writeAtomically(path) { file ->
            if (data.isNotEmpty()) file.write(data, 0L, 0, data.size)
        }
    }

    override fun uploadFile(path: String, local: File) {
        writeAtomically(path) { file ->
            local.inputStream().use { input ->
                val buf = ByteArray(1 shl 20)
                var offset = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    file.write(buf, offset, 0, n)
                    offset += n
                }
            }
        }
    }

    /** Writes to `<path>.tmp`, then renames it over the original, so a dropped connection never leaves a half-written file. */
    private fun writeAtomically(path: String, write: (SmbFile) -> Unit) = withShare { share, loc ->
        val target = smbPath(loc, path)
        val tmp = "$target.tmp"
        ensureDirs(share, target.substringBeforeLast('\\', ""))
        share.openFile(
            tmp,
            EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE, AccessMask.DELETE),
            null,
            SMB2ShareAccess.ALL,
            SMB2CreateDisposition.FILE_OVERWRITE_IF,
            null,
        ).use { file ->
            write(file)
            file.flush()
            try {
                file.rename(target, true)
                return@use
            } catch (e: SMBApiException) {
                // Samba (like Windows) refuses to rename over a file someone has open, e.g. the song that is
                // playing right now, with ACCESS_DENIED or SHARING_VIOLATION. Fall back to copying in place below.
                if (e.status != NtStatus.STATUS_ACCESS_DENIED && e.status != NtStatus.STATUS_SHARING_VIOLATION) throw e
                if (!share.fileExists(target)) throw e
            }
            share.openFile(
                target,
                EnumSet.of(AccessMask.GENERIC_READ, AccessMask.GENERIC_WRITE),
                null,
                SMB2ShareAccess.ALL,
                SMB2CreateDisposition.FILE_OVERWRITE,
                null,
            ).use { dest ->
                // Server-side copy: the bytes stay on the server, nothing is uploaded twice.
                runCatching { file.remoteCopyTo(dest) }.getOrElse { copyByHand(file, dest) }
                dest.flush()
            }
        }
        // After a fallback copy the original holds the new contents and the temp copy is no longer needed.
        if (share.fileExists(tmp)) runCatching { share.rm(tmp) }
        Unit
    }

    private fun copyByHand(from: SmbFile, to: SmbFile) {
        val size = from.getFileInformation(FileStandardInformation::class.java).endOfFile
        val buf = ByteArray(1 shl 20)
        var pos = 0L
        while (pos < size) {
            val n = from.read(buf, pos, 0, buf.size)
            if (n <= 0) throw IOException("Short read while copying: $pos of $size")
            to.write(buf, pos, 0, n)
            pos += n
        }
    }

    private fun ensureDirs(share: DiskShare, dir: String) {
        if (dir.isEmpty()) return
        var current = ""
        for (part in dir.split('\\')) {
            current = if (current.isEmpty()) part else "$current\\$part"
            if (!share.folderExists(current)) share.mkdir(current)
        }
    }

    override fun delete(path: String) = withShare { share, loc -> share.rm(smbPath(loc, path)) }

    override fun close() {
        resetQuietly()
        runCatching { client.close() }
    }

    /**
     * Reads one file. If its handle dies because the connection was replaced (network blip, server restart),
     * it reopens the file on the new connection and retries once, so playback carries on.
     */
    private inner class SmbReader(private val path: String, private var file: SmbFile, override val size: Long) : RandomAccessReader {
        override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= size) return -1
            if (length == 0) return 0
            return try {
                file.read(buffer, position, offset, length)
            } catch (e: SMBApiException) {
                throw e
            } catch (e: Exception) {
                if (isInterrupt(e)) throw e
                runCatching { file.close() }
                file = openForRead(path).first
                file.read(buffer, position, offset, length)
            }
        }

        override fun close() {
            runCatching { file.close() }
        }
    }
}
