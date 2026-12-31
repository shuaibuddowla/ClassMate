package com.shuaib.classmate.data.remote.supabase

import android.os.Handler
import android.os.Looper
import android.util.Log
import com.shuaib.classmate.BuildConfig
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight Supabase Realtime WebSocket client built directly on OkHttp (zero extra dependencies).
 *
 * Implements the Supabase Realtime Phoenix Channel protocol:
 * - Connects to `wss://<project>.supabase.co/realtime/v1/websocket?apikey=<key>&vsn=1.0.0`
 * - Subscribes to `postgres_changes` for routine, notice, and assessment tables
 * - Keeps the socket healthy with a 25s Phoenix heartbeat
 * - Automatically disconnects cleanly via [disconnect] when the screen is detached
 */
class ClassMateRealtimeClient(
    private val tables: List<String>,
    private val schema: String = "classmate",
    private val onTableChanged: (table: String) -> Unit
) {
    private val tag = "ClassMateRealtime"
    private val mainHandler = Handler(Looper.getMainLooper())
    private val refCounter = AtomicInteger(1)
    private var webSocket: WebSocket? = null
    private var closedManually = false
    private var reconnectDelayMs = 3_000L

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS) // Required for persistent WebSockets
        .connectTimeout(15, TimeUnit.SECONDS)
        .pingInterval(30, TimeUnit.SECONDS)
        .build()

    private val heartbeatRunnable = object : Runnable {
        override fun run() {
            val ws = webSocket ?: return
            if (closedManually) return
            val hb = JSONObject()
                .put("topic", "phoenix")
                .put("event", "heartbeat")
                .put("payload", JSONObject())
                .put("ref", refCounter.getAndIncrement().toString())
            ws.send(hb.toString())
            mainHandler.postDelayed(this, 25_000L)
        }
    }

    private val reconnectRunnable = Runnable {
        if (!closedManually) connectInternal()
    }

    fun connect() {
        closedManually = false
        connectInternal()
    }

    fun disconnect() {
        closedManually = true
        mainHandler.removeCallbacks(heartbeatRunnable)
        mainHandler.removeCallbacks(reconnectRunnable)
        runCatching { webSocket?.close(1000, "screen detached") }
        webSocket = null
    }

    private fun connectInternal() {
        val httpBase = BuildConfig.CLASSMATE_URL.trim().ifBlank { BuildConfig.SUPABASE_URL.trim() }.trimEnd('/')
        val apiKey = BuildConfig.CLASSMATE_PUBLISHABLE_KEY.trim().ifBlank { BuildConfig.SUPABASE_PUBLISHABLE_KEY.trim() }
        if (httpBase.isBlank() || apiKey.isBlank()) return

        val wsBase = when {
            httpBase.startsWith("https://") -> "wss://" + httpBase.removePrefix("https://")
            httpBase.startsWith("http://") -> "ws://" + httpBase.removePrefix("http://")
            else -> return
        }
        val url = "$wsBase/realtime/v1/websocket?apikey=$apiKey&vsn=1.0.0"

        val request = Request.Builder().url(url).build()
        webSocket?.cancel()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, response: Response) {
                reconnectDelayMs = 3_000L
                val changes = JSONArray()
                tables.forEach { table ->
                    changes.put(
                        JSONObject()
                            .put("event", "*")
                            .put("schema", schema)
                            .put("table", table)
                    )
                }
                val config = JSONObject().put("postgres_changes", changes)
                val payload = JSONObject().put("config", config)
                ClassMateAuthApi.accessToken?.takeIf { it.isNotBlank() }?.let { token ->
                    payload.put("access_token", token)
                }
                val joinMsg = JSONObject()
                    .put("topic", "realtime:classmate_live")
                    .put("event", "phx_join")
                    .put("payload", payload)
                    .put("ref", refCounter.getAndIncrement().toString())
                ws.send(joinMsg.toString())

                mainHandler.removeCallbacks(heartbeatRunnable)
                mainHandler.postDelayed(heartbeatRunnable, 25_000L)
            }

            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    val event = json.optString("event")
                    if (event == "postgres_changes") {
                        val table = json.optJSONObject("payload")
                            ?.optJSONObject("data")
                            ?.optString("table")
                            .orEmpty()
                        mainHandler.post { onTableChanged(table) }
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                Log.d(tag, "Realtime socket failure: ${t.message}")
                scheduleReconnect()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (!closedManually) scheduleReconnect()
            }
        })
    }

    private fun scheduleReconnect() {
        mainHandler.removeCallbacks(heartbeatRunnable)
        if (closedManually) return
        mainHandler.removeCallbacks(reconnectRunnable)
        mainHandler.postDelayed(reconnectRunnable, reconnectDelayMs)
        reconnectDelayMs = (reconnectDelayMs * 2).coerceAtMost(30_000L)
    }
}
