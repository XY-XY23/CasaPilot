package io.github.yourname.casapilot.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ServerStore(context: Context) {

    private val prefs = context.getSharedPreferences("casapilot_store", Context.MODE_PRIVATE)

    fun loadServers(): List<ServerConfig> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val id = item.optString("id")
                    val url = item.optString("url")
                    if (id.isBlank() || url.isBlank()) continue
                    add(
                        ServerConfig(
                            id = id,
                            name = item.optString("name").ifBlank { defaultServerName(url) },
                            url = url,
                            note = item.optString("note"),
                            username = item.optString("username"),
                            password = item.optString("password"),
                            isDefault = item.optBoolean("isDefault", false),
                            lastUsedAt = item.optLong("lastUsedAt", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveServers(servers: List<ServerConfig>) {
        val array = JSONArray()
        servers.forEach { server ->
            array.put(
                JSONObject()
                    .put("id", server.id)
                    .put("name", server.name)
                    .put("url", server.url)
                    .put("note", server.note)
                    .put("username", server.username)
                    .put("password", server.password)
                    .put("isDefault", server.isDefault)
                    .put("lastUsedAt", server.lastUsedAt)
            )
        }
        prefs.edit().putString(KEY_SERVERS, array.toString()).apply()
    }

    fun loadActiveId(): String? = prefs.getString(KEY_ACTIVE_ID, null)

    fun saveActiveId(id: String?) {
        prefs.edit().apply {
            if (id == null) remove(KEY_ACTIVE_ID) else putString(KEY_ACTIVE_ID, id)
        }.apply()
    }

    fun loadHandleFraction(): Float = prefs.getFloat(KEY_HANDLE_FRACTION, 0.5f).coerceIn(0.15f, 0.85f)

    fun saveHandleFraction(fraction: Float) {
        prefs.edit().putFloat(KEY_HANDLE_FRACTION, fraction.coerceIn(0.15f, 0.85f)).apply()
    }

    fun loadHandleOnRight(): Boolean = prefs.getBoolean(KEY_HANDLE_RIGHT, true)

    fun saveHandleOnRight(onRight: Boolean) {
        prefs.edit().putBoolean(KEY_HANDLE_RIGHT, onRight).apply()
    }

    fun loadHandleHidden(): Boolean = prefs.getBoolean(KEY_HANDLE_HIDDEN, false)

    fun saveHandleHidden(hidden: Boolean) {
        prefs.edit().putBoolean(KEY_HANDLE_HIDDEN, hidden).apply()
    }

    companion object {
        private const val KEY_SERVERS = "servers_json"
        private const val KEY_ACTIVE_ID = "active_server_id"
        private const val KEY_HANDLE_FRACTION = "handle_fraction"
        private const val KEY_HANDLE_RIGHT = "handle_right"
        private const val KEY_HANDLE_HIDDEN = "handle_hidden"
    }
}
