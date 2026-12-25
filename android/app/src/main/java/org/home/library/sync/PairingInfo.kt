package org.home.library.sync

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

/** The contents of a pairing code: `libsync://host:port/?token=...&server=...` (sync-protocol 3). */
data class PairingInfo(val host: String, val port: Int, val token: String, val serverId: String) {
    val baseUrl: String get() = "http://${if (':' in host) "[$host]" else host}:$port"

    companion object {
        /** Parses a scanned or typed pairing code; null when it is not one. */
        fun parse(text: String): PairingInfo? {
            val uri = try {
                URI(text.trim())
            } catch (e: URISyntaxException) {
                return null
            }
            if (uri.scheme != "libsync" || uri.host.isNullOrEmpty() || uri.port !in 1..65535) return null
            val params = (uri.rawQuery ?: "").split('&').mapNotNull { part ->
                val i = part.indexOf('=')
                if (i <= 0) null else part.substring(0, i) to URLDecoder.decode(part.substring(i + 1), "UTF-8")
            }.toMap()
            val token = params["token"]?.takeIf { it.isNotEmpty() } ?: return null
            val server = params["server"]?.takeIf { it.isNotEmpty() } ?: return null
            return PairingInfo(uri.host.removeSurrounding("[", "]"), uri.port, token, server)
        }
    }
}
