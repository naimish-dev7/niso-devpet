package dev.naimish.niso

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

enum class NisoState(val label: String) {
    IDLE("idle"),
    WORKING("working"),
    DONE("done"),
    ERROR("error"),
    ALERT("alert");

    companion object {
        fun fromRaw(raw: String?): NisoState = when (raw?.trim()?.lowercase()) {
            "working", "running", "building" -> WORKING
            "done", "success", "ok" -> DONE
            "error", "fail", "failed" -> ERROR
            "alert", "warn", "warning", "focus" -> ALERT
            else -> IDLE
        }
    }
}

data class NisoStatus(
    val state: NisoState = NisoState.IDLE,
    val project: String = "Niso",
    val message: String = "Napping and watching builds.",
    val timestamp: String = "",
    val online: Boolean = false
)

object BridgeClient {
    const val DEFAULT_URL = "http://127.0.0.1:8765/status"

    fun fetchStatus(urlStr: String = DEFAULT_URL): NisoStatus {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 1500
                readTimeout = 1500
                setRequestProperty("Cache-Control", "no-store")
            }
            if (conn.responseCode in 200..299) {
                val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                val json = JSONObject(body)
                NisoStatus(
                    state = NisoState.fromRaw(json.optString("state", "idle")),
                    project = json.optString("project", "Niso").ifBlank { "Niso" },
                    message = json.optString("message", "Watching Termux..."),
                    timestamp = json.optString("timestamp", ""),
                    online = true
                )
            } else {
                NisoStatus(online = false)
            }
        } catch (_: Exception) {
            NisoStatus(online = false)
        } finally {
            conn?.disconnect()
        }
    }
}
