package app.musicplayer.core.fs

import com.hierynomus.mssmb2.SMBApiException
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Turns low-level errors (SMB status codes, socket errors) into messages a person can act on. */
object FriendlyErrors {
    const val UNREACHABLE =
        "Can't reach the server. At home: is it on and is the phone on Wi-Fi? Away: is Tailscale connected?"

    fun describe(error: Throwable): String {
        val chain = generateSequence(error) { it.cause }.take(10).toList()

        chain.firstNotNullOfOrNull { it as? SMBApiException }?.let { smb ->
            return when (smb.status?.name) {
                "STATUS_LOGON_FAILURE", "STATUS_WRONG_PASSWORD", "STATUS_NO_SUCH_USER" ->
                    "Wrong username or password for the server"
                "STATUS_ACCOUNT_DISABLED", "STATUS_ACCOUNT_LOCKED_OUT", "STATUS_PASSWORD_EXPIRED" ->
                    "The server account can't sign in (disabled, locked or expired password)"
                "STATUS_ACCESS_DENIED" ->
                    "The server refused access. On the server, the share user needs write permission on this file and its folder."
                "STATUS_BAD_NETWORK_NAME" -> "The server has no share with that name"
                "STATUS_OBJECT_NAME_NOT_FOUND", "STATUS_OBJECT_PATH_NOT_FOUND", "STATUS_NO_SUCH_FILE" ->
                    "File not found on the server (moved or deleted?)"
                "STATUS_SHARING_VIOLATION" -> "The file is in use by another program on the server"
                "STATUS_DISK_FULL" -> "The server's disk is full"
                else -> "Server error: ${smb.status?.name ?: smb.message}"
            }
        }
        if (chain.any { it is ConnectException || it is NoRouteToHostException || it is UnknownHostException || it is SocketTimeoutException } ||
            chain.any { it.message?.contains("not reachable") == true }
        ) return UNREACHABLE
        chain.firstNotNullOfOrNull { it as? FileNotFoundException }?.let { return "File not found: ${it.message}" }
        return error.message ?: error.javaClass.simpleName
    }
}
