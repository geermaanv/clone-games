package com.inglish

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Voz del sistema: gratis y sin red. */
class Speaker(context: Context) {
    private val ready = CompletableDeferred<Boolean>()
    private val waiting = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val tts = TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String) = Unit
            override fun onDone(id: String) = release(id)
            override fun onStop(id: String, interrupted: Boolean) = release(id)

            @Deprecated("Requerido por la clase base")
            override fun onError(id: String) = release(id)
            override fun onError(id: String, errorCode: Int) = release(id)
        })
    }

    private fun release(id: String) {
        waiting.remove(id)?.complete(Unit)
    }

    /** Suspende hasta terminar de hablar. Devuelve false si el idioma no está instalado. */
    suspend fun speak(text: String, locale: Locale): Boolean {
        if (!ready.await()) return false
        if (tts.setLanguage(locale) < TextToSpeech.LANG_AVAILABLE) return false
        val id = UUID.randomUUID().toString()
        val done = CompletableDeferred<Unit>()
        waiting[id] = done
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, id) != TextToSpeech.SUCCESS) {
            waiting.remove(id)
            return false
        }
        try {
            done.await()
        } finally {
            if (waiting.remove(id) != null) tts.stop()
        }
        return true
    }

    fun stop() {
        tts.stop()
    }

    fun shutdown() = tts.shutdown()

    companion object {
        val SPANISH: Locale = Locale.forLanguageTag("es-US")
        val ENGLISH: Locale = Locale.US
    }
}

/** Graba una respuesta hasta el silencio, hasta `shouldStop`, o hasta el máximo. Null si no hubo voz. */
@SuppressLint("MissingPermission") // La pantalla lo pide antes.
suspend fun recordAnswer(shouldStop: () -> Boolean): ByteArray? = withContext(Dispatchers.IO) {
    val frame = ByteArray(1_280)
    val minBuffer = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    val record = AudioRecord(
        MediaRecorder.AudioSource.VOICE_RECOGNITION, MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
        AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, frame.size * 8),
    )
    try {
        check(record.state == AudioRecord.STATE_INITIALIZED) { "No se pudo abrir el micrófono" }
        record.startRecording()
        val out = ByteArrayOutputStream()
        val detector = EndOfSpeech()
        while (true) {
            ensureActive()
            val n = record.read(frame, 0, frame.size)
            check(n > 0) { "El micrófono dejó de responder" }
            out.write(frame, 0, n)
            val result = detector.feed(rms(frame, n), n / 2 * 1000 / MIC_RATE)
            if (result == EndOfSpeech.Result.NOTHING) return@withContext null
            if (result == EndOfSpeech.Result.DONE || shouldStop()) break
        }
        out.toByteArray()
    } finally {
        record.release()
    }
}
