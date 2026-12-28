package com.inglish

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

const val MIC_RATE = 16_000
const val TUTOR_RATE = 24_000

/** PCM de 16 bits mono a 16 kHz con encabezado WAV. */
fun wav(pcm: ByteArray, rate: Int = MIC_RATE): ByteArray =
    ByteBuffer.allocate(44 + pcm.size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
        put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
        putInt(rate); putInt(rate * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(pcm.size); put(pcm)
    }.array()

fun rms(pcm: ByteArray, length: Int = pcm.size): Double {
    val samples = length / 2
    if (samples == 0) return 0.0
    var sum = 0.0
    for (i in 0 until samples) {
        val v = (pcm[2 * i].toInt() and 0xFF) or (pcm[2 * i + 1].toInt() shl 8)
        sum += v.toDouble() * v
    }
    return sqrt(sum / samples)
}

/** Detecta el fin de una respuesta corta. Umbral adaptado al ruido ambiente. */
class EndOfSpeech(private val silenceMs: Int = 2_000, private val noSpeechMs: Int = 12_000, private val maxMs: Int = 30_000) {
    enum class Result { CONTINUE, DONE, NOTHING }

    private var floor = Double.MAX_VALUE
    private var elapsed = 0
    private var voiced = 0
    private var silence = 0

    fun feed(level: Double, frameMs: Int): Result {
        elapsed += frameMs
        // El piso baja al instante y sube lento: sigue al ruido sin aprender la voz.
        floor = if (level < floor) level else floor * 1.002 + 0.02
        if (level > maxOf(350.0, floor * 3)) {
            voiced += frameMs
            silence = 0
        } else {
            silence += frameMs
        }
        val spoke = voiced >= 200
        return when {
            spoke && (silence >= silenceMs || elapsed >= maxMs) -> Result.DONE
            !spoke && elapsed >= noSpeechMs -> Result.NOTHING
            else -> Result.CONTINUE
        }
    }
}
