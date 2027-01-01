package io.github.xyxy23.casapilot.data

import android.os.SystemClock
import io.github.xyxy23.casapilot.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

data class ProbeResult(
    val ok: Boolean,
    val latencyMs: Long?,
    val message: String
)

suspend fun probeServer(url: String): ProbeResult = withContext(Dispatchers.IO) {
    val start = SystemClock.elapsedRealtime()
    var connection: HttpURLConnection? = null
    try {
        val opened = URL(url).openConnection()
        connection = opened as? HttpURLConnection
            ?: return@withContext ProbeResult(false, null, "Unsupported protocol")
        connection.connectTimeout = 4000
        connection.readTimeout = 4000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "GET"
        connection.setRequestProperty("User-Agent", "CasaPilot/${BuildConfig.VERSION_NAME}")
        connection.setRequestProperty("Accept", "*/*")
        val code = connection.responseCode
        val latency = SystemClock.elapsedRealtime() - start
        ProbeResult(true, latency, "HTTP $code")
    } catch (e: Exception) {
        ProbeResult(false, null, e.localizedMessage ?: e.javaClass.simpleName)
    } finally {
        runCatching { connection?.disconnect() }
    }
}
