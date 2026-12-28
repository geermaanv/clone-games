package com.inglish

import android.app.Application
import java.io.IOException
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class GeminiTest {
    private val server = MockWebServer()
    private val card = Card(1, 1, "error", "preposition", "consigna", "bad", "good", "porque", true, Memory(0))

    @After fun stop() = server.shutdown()

    private fun api() = GeminiApi("key", server.url("/").toString().trimEnd('/'))

    private fun reply(text: String) = MockResponse().setBody(
        JSONObject().put("status", "completed").put(
            "steps",
            JSONArray().put(JSONObject().put("type", "thought")).put(
                JSONObject().put("type", "model_output")
                    .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", text))),
            ),
        ).toString(),
    )

    private fun item(kind: String, said: String, target: String, confidence: Double) = JSONObject()
        .put("kind", kind).put("category", "other").put("user_original_en", said).put("native_target_en", target)
        .put("prompt_es", "p").put("explanation", "e").put("confidence", confidence)

    @Test
    fun analysisKeepsOnlySolidFindings() = runBlocking {
        val items = JSONArray()
            .put(item("error", "I am agree", "I agree", 0.9))
            .put(item("error", "Same thing.", "same thing", 0.9)) // sin cambio real
            .put(item("error", "dudoso", "doubtful", 0.4))
            .put(item("error", "depends of", "depends on", 0.8))
            .put(item("error", "tercero", "third", 0.9)) // excede el máximo de errores
            .put(item("upgrade", "it's good", "it's worth it", 0.9))
        server.enqueue(reply(JSONObject().put("fluency_note", "n").put("items", items).toString()))
        val pcm = ByteArray(100) { it.toByte() }
        val result = api().analyze(pcm, listOf("user" to "hola"), listOf("[x] a -> b"), "foco")
        assertEquals(listOf("I agree", "depends on", "it's worth it"), result.items.map { it.targetEn })

        val request = server.takeRequest()
        assertEquals("/v1beta/interactions", request.path)
        assertEquals("key", request.getHeader("x-goog-api-key"))
        val body = JSONObject(request.body.readUtf8())
        assertFalse(body.getBoolean("store"))
        val sent = Base64.getDecoder().decode(body.getJSONArray("input").getJSONObject(1).getString("data"))
        assertEquals("RIFF", String(sent, 0, 4))
        assertArrayEquals(pcm, sent.copyOfRange(44, sent.size))
    }

    @Test
    fun evaluationAndErrors() {
        server.enqueue(reply("""{"transcript":"t","rating":"easy","feedback_es":"f"}"""))
        assertEquals(Rating.EASY, runBlocking { api().evaluate(ByteArray(10), card) }.rating)
        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        val e = assertThrows(IOException::class.java) { runBlocking { api().evaluate(ByteArray(10), card) } }
        assertTrue(e.message!!.contains("API key"))
        server.enqueue(MockResponse().setBody("""{"status":"incomplete","steps":[]}"""))
        assertThrows(IOException::class.java) { runBlocking { api().evaluate(ByteArray(10), card) } }
    }

    @Test
    fun liveConversationOverWebSocket() {
        val received = LinkedBlockingQueue<JSONObject>()
        val pcm = byteArrayOf(1, 2, 3, 4)
        val audio = Base64.getEncoder().encodeToString(pcm)
        server.enqueue(
            MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val json = JSONObject(text)
                    received.add(json)
                    if (json.has("setup")) {
                        webSocket.send("""{"setupComplete":{}}""".encodeUtf8()) // marco binario
                    } else {
                        webSocket.send("""{"serverContent":{"inputTranscription":{"text":"hi"},"outputTranscription":{"text":"hello"},"modelTurn":{"parts":[{"inlineData":{"data":"$audio"}},{"inlineData":{"data":"$audio"}}]},"turnComplete":true}}""")
                        webSocket.send("""{"sessionResumptionUpdate":{"newHandle":"h1","resumable":true}}""")
                        webSocket.send("""{"serverContent":{"interrupted":true}}""")
                        webSocket.close(1008, "bye")
                    }
                }
            }),
        )
        val events = LinkedBlockingQueue<LiveEvent>()
        fun next() = events.poll(5, TimeUnit.SECONDS)
        val base = server.url("/").toString().trimEnd('/')
        val client = LiveClient("key", LiveProtocol.setup("sys", true, "old"), base) { events.add(it) }

        assertEquals(LiveEvent.Ready, next())
        val setup = received.poll(5, TimeUnit.SECONDS)!!.getJSONObject("setup")
        assertEquals("old", setup.getJSONObject("sessionResumption").getString("handle"))
        client.sendAudio(pcm + pcm, 4)
        val sent = received.poll(5, TimeUnit.SECONDS)!!.getJSONObject("realtimeInput").getJSONObject("audio")
        assertEquals(audio, sent.getString("data"))
        assertEquals(LiveEvent.UserText("hi"), next())
        assertEquals(LiveEvent.TutorText("hello"), next())
        repeat(2) { assertArrayEquals(pcm, (next() as LiveEvent.Audio).pcm) }
        assertEquals(LiveEvent.TurnComplete, next())
        assertEquals(LiveEvent.Resumption("h1"), next())
        assertEquals(LiveEvent.Interrupted, next())
        assertEquals(LiveEvent.Closed("bye"), next())
        assertFalse(client.ready)
    }

    @Test
    fun pushToTalkDisablesServerVad() {
        val vad = JSONObject(LiveProtocol.setup("s", false, null)).getJSONObject("setup")
            .getJSONObject("realtimeInputConfig").getJSONObject("automaticActivityDetection")
        assertTrue(vad.getBoolean("disabled"))
    }
}
