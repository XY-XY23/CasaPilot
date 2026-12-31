package io.github.yourname.casapilot.data

import android.net.Uri

data class ServerConfig(
    val id: String,
    val name: String,
    val url: String,
    val note: String = "",
    val username: String = "",
    val password: String = "",
    val isDefault: Boolean = false,
    val lastUsedAt: Long = 0L
) {
    val hasCredentials: Boolean
        get() = username.isNotBlank() && password.isNotEmpty()
}

fun normalizeServerUrl(raw: String): String? {
    var value = raw.trim()
    if (value.isEmpty()) return null
    if (value.any { it.isWhitespace() }) return null

    val hasHttp = value.startsWith("http://", ignoreCase = true)
    val hasHttps = value.startsWith("https://", ignoreCase = true)
    if (!hasHttp && !hasHttps) {
        if (value.contains("://")) return null
        value = "http://$value"
    }

    value = value.trimEnd('/')
    val uri = Uri.parse(value)
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") return null
    if (uri.host.isNullOrBlank()) return null
    return value
}

fun defaultServerName(url: String): String {
    val uri = Uri.parse(url)
    val host = uri.host ?: return "CasaOS"
    val port = uri.port
    return if (port > 0) "$host:$port" else host
}
