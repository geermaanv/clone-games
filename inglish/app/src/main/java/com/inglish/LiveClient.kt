package com.inglish

import java.util.Base64
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject

sealed interface LiveEvent {
    data object Ready : LiveEvent
    class Audio(val pcm: ByteArray) : LiveEvent
    data class UserText(val text: String) : LiveEvent
    data class TutorText(val text: String) : LiveEvent
    data object Interrupted : LiveEvent
    data object TurnComplete : LiveEvent
    data class Resumption(val handle: String) : LiveEvent
    /** Conexión perdida o cerrada por el servidor. */
    data class Closed(val reason: String) : LiveEvent
}

/** Mensajes de la Live API: https://aistudio.google.com/api-reference/live */
object LiveProtocol {
    const val MODEL = "models/gemini-live-1"

    fun setup(system: String, handsFree: Boolean, resumeHandle: String?): String {
        val vad = if (handsFree) {
            // Un alumno B1 hace pausas largas para pensar: esperar más antes de responder.
            JSONObject().put("endOfSpeechSensitivity", "END_SENSITIVITY_LOW").put("silenceDurationMs", 1200)
        } else {
            JSONObject().put("disabled", true)
        }
        val setup = JSONObject()
            .put("model", MODEL)
            .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO")))
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("inputAudioTranscription", JSONObject())
            .put("outputAudioTranscription", JSONObject())
            .put("realtimeInputConfig", JSONObject().put("automaticActivityDetection", vad))
            .put("contextWindowCompression", JSONObject().put("slidingWindow", JSONObject()))
            .put("sessionResumption", JSONObject().apply { resumeHandle?.let { put("handle", it) } })
        return JSONObject().put("setup", setup).toString()
    }

    fun audio(pcm: ByteArray, length: Int): String {
        val data = Base64.getEncoder().encodeToString(pcm.copyOf(length))
        return realtime("audio", JSONObject().put("data", data).put("mimeType", "audio/pcm;rate=$MIC_RATE"))
    }

    fun text(text: String) = realtime("text", text)
    fun activityStart() = realtime("activityStart", JSONObject())
    fun activityEnd() = realtime("activityEnd", JSONObject())

    private fun realtime(key: String, value: Any) =
        JSONObject().put("realtimeInput", JSONObject().put(key, value)).toString()

    /** Un mensaje puede traer varias partes; el orden importa: transcripción y audio antes del cierre de turno. */
    fun parse(raw: String): List<LiveEvent> = buildList {
        val json = JSONObject(raw)
        if (json.has("setupComplete")) add(LiveEvent.Ready)
        json.optJSONObject("sessionResumptionUpdate")?.let {
            val handle = it.optString("newHandle")
            if (it.optBoolean("resumable") && handle.isNotEmpty()) add(LiveEvent.Resumption(handle))
        }
        val content = json.optJSONObject("serverContent") ?: return@buildList
        content.optJSONObject("inputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }
            ?.let { add(LiveEvent.UserText(it)) }
        content.optJSONObject("outputTranscription")?.optString("text")?.takeIf { it.isNotEmpty() }
            ?.let { add(LiveEvent.TutorText(it)) }
        content.optJSONObject("modelTurn")?.optJSONArray("parts")?.let { parts ->
            for (i in 0 until parts.length()) {
                val data = parts.getJSONObject(i).optJSONObject("inlineData")?.optString("data").orEmpty()
                if (data.isNotEmpty()) add(LiveEvent.Audio(Base64.getDecoder().decode(data)))
            }
        }
        if (content.optBoolean("interrupted")) add(LiveEvent.Interrupted)
        if (content.optBoolean("turnComplete")) add(LiveEvent.TurnComplete)
    }
}

/** Una conexión. Emite Closed una sola vez, salvo que se cierre desde acá. */
class LiveClient(
    apiKey: String,
    setup: String,
    baseUrl: String = "wss://generativelanguage.googleapis.com",
    private val onEvent: (LiveEvent) -> Unit,
) {
    @Volatile private var open = true
    @Volatile var ready = false
        private set

    private val listener = object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) {
            webSocket.send(setup)
        }

        override fun onMessage(webSocket: WebSocket, text: String) {
            if (!open) return
            LiveProtocol.parse(text).forEach {
                if (it is LiveEvent.Ready) ready = true
                onEvent(it)
            }
        }

        override fun onMessage(webSocket: WebSocket, bytes: ByteString) = onMessage(webSocket, bytes.utf8())

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            webSocket.close(1000, null)
            closed(reason.ifBlank { "conexión cerrada ($code)" })
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
            closed(response?.let { "HTTP ${it.code}" } ?: "sin conexión")
    }

    private val socket: WebSocket = http.newWebSocket(
        Request.Builder()
            .url("$baseUrl/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey")
            .build(),
        listener,
    )

    @Synchronized
    private fun closed(reason: String) {
        if (!open) return
        open = false
        ready = false
        onEvent(LiveEvent.Closed(reason))
    }

    fun sendAudio(pcm: ByteArray, length: Int) {
        // Con la red caída no acumular audio viejo (256 KB son unos 6 s).
        if (ready && socket.queueSize() < 256_000) socket.send(LiveProtocol.audio(pcm, length))
    }

    fun send(message: String) {
        if (ready) socket.send(message)
    }

    @Synchronized
    fun close() {
        open = false
        ready = false
        socket.close(1000, null)
    }

    private companion object {
        val http: OkHttpClient = OkHttpClient.Builder()
            .readTimeout(0, TimeUnit.SECONDS)
            .pingInterval(15, TimeUnit.SECONDS)
            .build()
    }
}
