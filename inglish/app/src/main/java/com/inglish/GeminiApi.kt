package com.inglish

import java.io.IOException
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

data class Finding(
    val kind: String,
    val category: String,
    val originalEn: String?,
    val targetEn: String,
    val promptEs: String,
    val explanation: String,
    val confidence: Double = 1.0,
)

data class Analysis(val note: String, val items: List<Finding>)

data class Evaluation(val transcript: String, val rating: Rating, val feedbackEs: String)

/** Interactions API: https://aistudio.google.com/docs/interactions-overview */
class GeminiApi(
    private val apiKey: String,
    private val baseUrl: String = "https://generativelanguage.googleapis.com",
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun analyze(
        pcm: ByteArray?,
        transcript: List<Pair<String, String>>,
        known: List<String>,
        focus: String,
    ): Analysis {
        val text = buildString {
            append("<recorded_mistakes>\n").append(known.joinToString("\n")).append("\n</recorded_mistakes>\n")
            append("<transcript>\n")
            transcript.forEach { (role, line) -> append(if (role == "user") "LEARNER: " else "TUTOR: ").append(line).append('\n') }
            append("</transcript>")
        }
        return parseAnalysis(call(ANALYSIS_MODEL, Prompts.extractor(focus), text, pcm, ANALYSIS_SCHEMA, "medium"))
    }

    suspend fun evaluate(pcm: ByteArray, card: Card): Evaluation {
        val text = "Prompt (Spanish): ${card.promptEs}\nReference answer: ${card.targetEn}\nPractised point: ${card.explanation}"
        val json = call(EVALUATION_MODEL, Prompts.EVALUATOR, text, pcm, EVALUATION_SCHEMA, "low")
        return Evaluation(
            transcript = json.getString("transcript"),
            rating = when (json.getString("rating")) {
                "easy" -> Rating.EASY
                "good" -> Rating.GOOD
                else -> Rating.AGAIN
            },
            feedbackEs = json.getString("feedback_es"),
        )
    }

    private suspend fun call(
        model: String, system: String, text: String, pcm: ByteArray?, schema: String, thinking: String,
    ): JSONObject = withContext(Dispatchers.IO) {
        val input = JSONArray().put(JSONObject().put("type", "text").put("text", text))
        if (pcm != null) {
            input.put(
                JSONObject().put("type", "audio").put("mime_type", "audio/wav")
                    .put("data", Base64.getEncoder().encodeToString(wav(pcm))),
            )
        }
        val body = JSONObject()
            .put("model", model)
            .put("system_instruction", system)
            .put("input", input)
            .put(
                "response_format",
                JSONObject().put("type", "text").put("mime_type", "application/json").put("schema", JSONObject(schema)),
            )
            .put("generation_config", JSONObject().put("thinking_level", thinking))
            .put("store", false)
        val request = Request.Builder()
            .url("$baseUrl/v1beta/interactions")
            .header("x-goog-api-key", apiKey)
            .header("Api-Revision", "2026-05-20")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            if (!response.isSuccessful) throw IOException(errorMessage(response.code, raw))
            JSONObject(outputText(raw))
        }
    }

    companion object {
        const val ANALYSIS_MODEL = "gemini-3.8-flash"
        const val EVALUATION_MODEL = "gemini-3.5-flash-lite"
        const val MIN_CONFIDENCE = 0.7

        fun outputText(raw: String): String {
            val json = JSONObject(raw)
            val status = json.optString("status")
            if (status != "completed") throw IOException("Gemini no completó la respuesta ($status)")
            val steps = json.getJSONArray("steps")
            val text = StringBuilder()
            for (i in 0 until steps.length()) {
                val step = steps.getJSONObject(i)
                if (step.optString("type") != "model_output") continue
                val content = step.optJSONArray("content") ?: continue
                for (j in 0 until content.length()) {
                    val part = content.getJSONObject(j)
                    if (part.optString("type") == "text") text.append(part.getString("text"))
                }
            }
            if (text.isEmpty()) throw IOException("Gemini devolvió una respuesta vacía")
            return text.toString()
        }

        /** El modelo propone; los límites (cantidad, confianza, coherencia) se imponen acá. */
        fun parseAnalysis(json: JSONObject): Analysis {
            val array = json.getJSONArray("items")
            val items = (0 until array.length()).map { array.getJSONObject(it) }.map {
                Finding(
                    kind = it.getString("kind"),
                    category = it.getString("category"),
                    originalEn = it.getString("user_original_en").trim(),
                    targetEn = it.getString("native_target_en").trim(),
                    promptEs = it.getString("prompt_es").trim(),
                    explanation = it.getString("explanation").trim(),
                    confidence = it.getDouble("confidence"),
                )
            }.filter {
                it.confidence >= MIN_CONFIDENCE && it.targetEn.isNotEmpty() && it.promptEs.isNotEmpty() &&
                    !it.originalEn.isNullOrEmpty() && normalize(it.originalEn) != normalize(it.targetEn)
            }.distinctBy { normalize(it.targetEn) }
            return Analysis(
                note = json.getString("fluency_note"),
                items = items.filter { it.kind == "error" }.take(2) + items.filter { it.kind == "upgrade" }.take(1),
            )
        }

        private fun normalize(s: String) = s.lowercase().filter { it.isLetterOrDigit() || it == '\'' }

        private fun errorMessage(code: Int, raw: String): String {
            val detail = runCatching { JSONObject(raw).getJSONObject("error").getString("message") }.getOrNull()
            return when (code) {
                401, 403 -> "API key rechazada ($code)"
                429 -> "Límite de uso de Gemini alcanzado (429)"
                else -> "Error de Gemini $code${detail?.let { ": $it" }.orEmpty()}"
            }
        }

        private const val ANALYSIS_SCHEMA = """{"type":"object","properties":{
            "fluency_note":{"type":"string"},
            "items":{"type":"array","maxItems":3,"items":{"type":"object","properties":{
              "kind":{"type":"string","enum":["error","upgrade"]},
              "category":{"type":"string","enum":["verb_tense","verb_pattern","preposition","article","word_order","word_choice","false_friend","missing_vocabulary","connector","collocation","other"]},
              "user_original_en":{"type":"string"},"native_target_en":{"type":"string"},
              "prompt_es":{"type":"string"},"explanation":{"type":"string"},
              "confidence":{"type":"number","minimum":0,"maximum":1}},
              "required":["kind","category","user_original_en","native_target_en","prompt_es","explanation","confidence"]}}},
            "required":["fluency_note","items"]}"""

        private const val EVALUATION_SCHEMA = """{"type":"object","properties":{
            "transcript":{"type":"string"},
            "rating":{"type":"string","enum":["again","good","easy"]},
            "feedback_es":{"type":"string"}},
            "required":["transcript","rating","feedback_es"]}"""
    }
}
