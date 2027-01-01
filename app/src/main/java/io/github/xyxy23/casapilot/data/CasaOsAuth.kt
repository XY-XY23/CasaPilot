package io.github.xyxy23.casapilot.data

import io.github.xyxy23.casapilot.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

data class CasaOsSession(
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: String,
    val userJson: String,
    val version: String,
    val cookies: List<String>
)

sealed class LoginOutcome {
    data class Success(val session: CasaOsSession) : LoginOutcome()
    data class TwoFactorRequired(val message: String) : LoginOutcome()
    data class Failure(val message: String, val detail: String) : LoginOutcome()
}

object CasaOsAuth {

    private val USER_AGENT = "CasaPilot/${BuildConfig.VERSION_NAME}"

    /**
     * Fetches GET /v1/users/status through the native HTTP stack so WebView's router guard
     * never hangs waiting for this request. Returns the raw JSON body, or null on failure.
     */
    fun fetchUserStatusRaw(statusUrl: String): String? {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL(statusUrl).openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 3500
            connection.readTimeout = 3500
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val code = connection.responseCode
            if (code !in 200..299) return null
            val body = readText(connection.inputStream)
            body.ifBlank { null }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    suspend fun login(baseUrl: String, username: String, password: String): LoginOutcome =
        withContext(Dispatchers.IO) {
            val base = baseUrl.trimEnd('/')
            var connection: HttpURLConnection? = null
            try {
                connection = URL("$base/v1/users/login").openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.connectTimeout = 6000
                connection.readTimeout = 8000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.doInput = true
                connection.doOutput = true
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.setRequestProperty("User-Agent", USER_AGENT)

                val payload = JSONObject()
                    .put("username", username)
                    .put("password", password)
                    .toString()
                connection.outputStream.use { out ->
                    out.write(payload.toByteArray(Charsets.UTF_8))
                    out.flush()
                }

                val code = connection.responseCode
                val body = readText(
                    if (code in 200..299) connection.inputStream else connection.errorStream
                )
                val cookies = collectCookies(connection)
                val json = runCatching { JSONObject(body) }.getOrNull()
                val successCode = json?.optInt("success", -1) ?: -1
                val message = json?.optString("message").orEmpty().trim()

                if (code in 200..299 && successCode == 200) {
                    val data = json?.optJSONObject("data")
                    val token = data?.optJSONObject("token")
                    val accessToken = token?.optString("access_token").orEmpty()
                    val refreshToken = token?.optString("refresh_token").orEmpty()
                    if (accessToken.isBlank() || refreshToken.isBlank()) {
                        return@withContext LoginOutcome.Failure(
                            "登录响应缺少 token",
                            "HTTP $code · success=$successCode"
                        )
                    }
                    val expiresAt = token?.opt("expires_at")?.let { value ->
                        if (value == JSONObject.NULL) "" else value.toString()
                    }.orEmpty()
                    val userJson = data?.optJSONObject("user")?.toString() ?: "{}"
                    val version = fetchVersion(base, accessToken)
                    LoginOutcome.Success(
                        CasaOsSession(
                            accessToken = accessToken,
                            refreshToken = refreshToken,
                            expiresAt = expiresAt,
                            userJson = userJson,
                            version = version,
                            cookies = cookies
                        )
                    )
                } else if (successCode == 10014) {
                    LoginOutcome.TwoFactorRequired(
                        message.ifBlank { "该账号开启了两步验证" }
                    )
                } else {
                    val readable = message.ifBlank { "用户名或密码错误" }
                    val detail = buildString {
                        append(base)
                        append("/v1/users/login · HTTP ")
                        append(code)
                        if (successCode >= 0) {
                            append(" · success=")
                            append(successCode)
                        }
                        val location = connection.getHeaderField("Location")
                        if (!location.isNullOrBlank()) {
                            append(" · ")
                            append(location)
                        }
                    }
                    LoginOutcome.Failure(readable, detail)
                }
            } catch (e: IOException) {
                LoginOutcome.Failure(
                    "无法连接到 CasaOS 服务器",
                    "$base/v1/users/login · ${e.localizedMessage ?: e.javaClass.simpleName}"
                )
            } catch (e: Exception) {
                LoginOutcome.Failure(
                    "自动登录请求失败",
                    "$base/v1/users/login · ${e.localizedMessage ?: e.javaClass.simpleName}"
                )
            } finally {
                runCatching { connection?.disconnect() }
            }
        }

    private fun fetchVersion(baseUrl: String, accessToken: String): String {
        var connection: HttpURLConnection? = null
        return try {
            connection = URL("$baseUrl/v1/sys/version").openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 3500
            connection.readTimeout = 3500
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", accessToken)
            connection.setRequestProperty("User-Agent", USER_AGENT)
            val code = connection.responseCode
            if (code !in 200..299) return "0.0.0"
            val body = readText(connection.inputStream)
            val json = runCatching { JSONObject(body) }.getOrNull()
            json?.optJSONObject("data")?.optString("current_version").orEmpty().ifBlank { "0.0.0" }
        } catch (_: Exception) {
            "0.0.0"
        } finally {
            runCatching { connection?.disconnect() }
        }
    }

    private fun readText(stream: InputStream?): String {
        if (stream == null) return ""
        return try {
            stream.bufferedReader(Charsets.UTF_8).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(4096)
                var total = 0
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    val remain = MAX_RESPONSE_CHARS - total
                    if (remain <= 0) break
                    val take = minOf(read, remain)
                    builder.append(buffer, 0, take)
                    total += take
                }
                builder.toString()
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun collectCookies(connection: HttpURLConnection): List<String> {
        val fields = connection.headerFields ?: return emptyList()
        return fields.entries
            .filter { it.key.equals("Set-Cookie", ignoreCase = true) }
            .flatMap { it.value.orEmpty() }
            .filter { it.isNotBlank() }
    }

    private const val MAX_RESPONSE_CHARS = 128 * 1024
}
