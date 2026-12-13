package com.shuaib.classmate.ai

import android.util.Base64
import android.util.Log
import com.shuaib.classmate.network.BackendApiClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time WebSocket client for Gemini Live Streaming Transcription (`gemini-3.5-transcribe-live`)
 * proxied securely through the ClassMate Cloudflare Worker (`/v1/ai/gemini/live`).
 */
class GeminiLiveTranscribeClient(
    private val client: OkHttpClient,
    private val onTranscriptUpdate: (finalized: String, interim: String) -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        private const val TAG = "GeminiLiveTranscribe"
        private const val LIVE_MODEL = "models/gemini-3.5-transcribe-live"
    }

    private var webSocket: WebSocket? = null
    private val isSetupComplete = AtomicBoolean(false)
    private val isClosed = AtomicBoolean(false)
    private val pendingAudioChunks = ConcurrentLinkedQueue<String>()
    private val finishDeferred = CompletableDeferred<Unit>()

    private val finalizedBuffer = StringBuilder()
    private var currentInterim = ""
    private val stateLock = Any()
    private val sendLock = Any()

    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        try {
            val wsUrl = BackendApiClient.url("/v1/ai/gemini/live")
                .replaceFirst("https://", "wss://")
                .replaceFirst("http://", "ws://")

            val request = BackendApiClient.authenticated(
                Request.Builder().url(wsUrl)
            )

            val setupDeferred = CompletableDeferred<Boolean>()

            webSocket = client.newWebSocket(request, object : WebSocketListener() {
                override fun onOpen(ws: WebSocket, response: Response) {
                    Log.d(TAG, "WebSocket opened, sending setup for $LIVE_MODEL")
                    val setupPayload = JSONObject().put(
                        "setup",
                        JSONObject()
                            .put("model", LIVE_MODEL)
                            .put(
                                "generationConfig",
                                JSONObject().put("responseModalities", JSONArray().put("TEXT"))
                            )
                            .put(
                                "inputAudioTranscription",
                                JSONObject().put("mode", "verbatim")
                            )
                    )
                    ws.send(setupPayload.toString())
                }

                override fun onMessage(ws: WebSocket, text: String) {
                    handleServerMessage(text, setupDeferred)
                }

                override fun onMessage(ws: WebSocket, bytes: ByteString) {
                    handleServerMessage(bytes.utf8(), setupDeferred)
                }

                override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "WebSocket closing: $code $reason")
                    ws.close(1000, null)
                }

                override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                    Log.d(TAG, "WebSocket closed: $code $reason")
                    isClosed.set(true)
                    if (!setupDeferred.isCompleted) setupDeferred.complete(false)
                    if (!finishDeferred.isCompleted) finishDeferred.complete(Unit)
                }

                override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                    val code = response?.code
                    val msg = t.message ?: "Live WebSocket connection failed"
                    Log.e(TAG, "WebSocket failure (HTTP $code): $msg", t)
                    isClosed.set(true)
                    if (!setupDeferred.isCompleted) setupDeferred.complete(false)
                    if (!finishDeferred.isCompleted) finishDeferred.complete(Unit)
                    onError(msg)
                }
            })

            withTimeoutOrNull(8000L) { setupDeferred.await() } ?: false
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initiate live WebSocket: ${e.message}", e)
            onError(e.message ?: "Failed to connect live transcription")
            false
        }
    }

    private fun handleServerMessage(raw: String, setupDeferred: CompletableDeferred<Boolean>) {
        try {
            val json = JSONObject(raw)

            if (json.has("setupComplete")) {
                Log.d(TAG, "Setup complete; flushing ${pendingAudioChunks.size} buffered chunks")
                isSetupComplete.set(true)
                if (!setupDeferred.isCompleted) setupDeferred.complete(true)
                flushPendingChunks()
                return
            }

            if (json.has("error")) {
                val errObj = json.optJSONObject("error")
                val errMsg = errObj?.optString("message")?.takeIf { it.isNotBlank() } ?: raw
                Log.e(TAG, "Server error: $errMsg")
                if (!setupDeferred.isCompleted) setupDeferred.complete(false)
                onError(errMsg)
                return
            }

            val serverContent = json.optJSONObject("serverContent") ?: return

            var snapshotFinal = ""
            var snapshotInterim = ""
            var updated = false

            synchronized(stateLock) {
                val interimObj = serverContent.optJSONObject("interimInputTranscription")
                if (interimObj != null) {
                    val interimText = interimObj.optString("text").trim()
                    if (interimText.isNotEmpty()) {
                        val existing = finalizedBuffer.toString().trim()
                        val normExisting = normalizeForCompare(existing)
                        val normInterim = normalizeForCompare(interimText)
                        currentInterim = when {
                            normInterim.isEmpty() -> ""
                            normExisting.isNotEmpty() && (
                                normExisting == normInterim ||
                                    normExisting.endsWith(normInterim) ||
                                    normExisting.contains(normInterim)
                                ) -> ""
                            normExisting.isNotEmpty() && normInterim.startsWith(normExisting) -> {
                                stripLeadingWordCount(interimText, normExisting.split(" ").size)
                            }
                            else -> stripWordOverlap(existing, interimText)
                        }
                        updated = true
                    }
                }

                val finalObj = serverContent.optJSONObject("inputTranscription")
                if (finalObj != null) {
                    val finalText = finalObj.optString("text").trim()
                    if (finalText.isNotEmpty()) {
                        mergeIntoFinalized(finalText)
                        currentInterim = ""
                        updated = true
                    }
                }

                if (serverContent.optBoolean("turnComplete", false)) {
                    if (currentInterim.isNotEmpty()) {
                        mergeIntoFinalized(currentInterim)
                        currentInterim = ""
                        updated = true
                    }
                    if (!finishDeferred.isCompleted) {
                        finishDeferred.complete(Unit)
                    }
                }

                if (updated) {
                    snapshotFinal = finalizedBuffer.toString()
                    snapshotInterim = currentInterim
                }
            }

            if (updated) {
                onTranscriptUpdate(snapshotFinal, snapshotInterim)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse live message: ${e.message}")
        }
    }

    private fun normalizeForCompare(text: String): String {
        return text
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .lowercase()
    }

    private fun stripLeadingWordCount(text: String, count: Int): String {
        val words = text.trim().split(Regex("\\s+"))
        return if (count >= words.size) "" else words.drop(count).joinToString(" ")
    }

    private fun stripWordOverlap(existing: String, incoming: String): String {
        if (existing.isBlank() || incoming.isBlank()) return incoming.trim()
        val existingWords = existing.trim().split(Regex("\\s+"))
        val incomingWords = incoming.trim().split(Regex("\\s+"))
        val normExisting = existingWords.map { normalizeForCompare(it) }
        val normIncoming = incomingWords.map { normalizeForCompare(it) }

        val maxOverlap = minOf(normExisting.size, normIncoming.size)
        var overlapCount = 0
        for (k in maxOverlap downTo 1) {
            val tail = normExisting.subList(normExisting.size - k, normExisting.size)
            val head = normIncoming.subList(0, k)
            if (tail == head) {
                overlapCount = k
                break
            }
        }
        return if (overlapCount > 0) {
            incomingWords.drop(overlapCount).joinToString(" ")
        } else {
            incoming.trim()
        }
    }

    private fun mergeIntoFinalized(incomingRaw: String) {
        val incoming = incomingRaw.trim().replace(Regex("\\s+"), " ")
        if (incoming.isEmpty()) return

        val existing = finalizedBuffer.toString().trim()
        if (existing.isEmpty()) {
            finalizedBuffer.append(incoming)
            return
        }

        val normExisting = normalizeForCompare(existing)
        val normIncoming = normalizeForCompare(incoming)
        if (normIncoming.isEmpty()) return

        // Exact duplicate or already contained at tail (ignoring punctuation/case)
        if (normExisting == normIncoming || normExisting.endsWith(normIncoming)) {
            return
        }

        // Cumulative update: incoming starts with existing (ignoring punctuation/case)
        if (normIncoming.startsWith(normExisting)) {
            finalizedBuffer.clear()
            finalizedBuffer.append(incoming)
            return
        }

        val remaining = stripWordOverlap(existing, incoming)
        if (remaining.isNotEmpty()) {
            finalizedBuffer.append(' ').append(remaining)
        }
    }

    fun sendPcmChunk(pcmBytes: ByteArray, length: Int) {
        if (isClosed.get() || length <= 0) return
        val base64 = Base64.encodeToString(pcmBytes, 0, length, Base64.NO_WRAP)
        val payload = JSONObject().put(
            "realtimeInput",
            JSONObject().put(
                "audio",
                JSONObject()
                    .put("mimeType", "audio/pcm;rate=16000")
                    .put("data", base64)
            )
        ).toString()

        synchronized(sendLock) {
            if (!isSetupComplete.get()) {
                // Buffer up to ~5s of chunks while WebSocket handshake completes
                if (pendingAudioChunks.size < 50) {
                    pendingAudioChunks.add(payload)
                }
                return
            }

            flushPendingChunks()
            webSocket?.send(payload)
        }
    }

    private fun flushPendingChunks() {
        synchronized(sendLock) {
            val ws = webSocket ?: return
            while (true) {
                val next = pendingAudioChunks.poll() ?: break
                ws.send(next)
            }
        }
    }

    suspend fun finishAndAwaitFinal(timeoutMs: Long = 1800L): String {
        if (!isClosed.get() && isSetupComplete.get()) {
            flushPendingChunks()
            val endPayload = JSONObject().put(
                "realtimeInput",
                JSONObject().put("audioStreamEnd", true)
            ).toString()
            synchronized(sendLock) {
                webSocket?.send(endPayload)
            }
            withTimeoutOrNull(timeoutMs) {
                finishDeferred.await()
            }
        }
        close()
        return synchronized(stateLock) {
            buildString {
                append(finalizedBuffer.toString().trim())
                if (currentInterim.isNotBlank()) {
                    if (isNotEmpty()) append(' ')
                    append(currentInterim.trim())
                }
            }
        }
    }

    fun close() {
        isClosed.set(true)
        pendingAudioChunks.clear()
        try {
            webSocket?.close(1000, "Recording ended")
        } catch (_: Exception) {}
        webSocket = null
    }
}
