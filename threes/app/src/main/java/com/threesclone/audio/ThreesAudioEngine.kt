package com.threesclone.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

private class ToneVoice(
    val freq: Double,
    val totalSamples: Int,
    val delaySamples: Int,
    val volume: Float,
    val decay: Double,
    val harmonic2: Float = 0.22f,
    val noiseMix: Float = 0f,
) {
    var elapsed: Int = 0
    var phase: Double = 0.0
}

// Warm acoustic/marimba AudioTrack synthesizer inspired by Jimmy Hinson's cozy Threes! soundscape
class ThreesAudioEngine {
    companion object {
        private const val SAMPLE_RATE = 44100
        private const val BUFFER_SAMPLES = 1024
    }

    @Volatile private var running = false
    @Volatile private var sfxMuted = false
    @Volatile private var musicEnabled = true
    @Volatile private var appPaused = false

    private val voiceQueue = ConcurrentLinkedQueue<ToneVoice>()
    private val activeVoices = ArrayList<ToneVoice>(32)

    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null
    private var rngState: Int = 0x13579BDF

    // Gentle whimsical Rhodes/marimba chord progression (F major 7 -> Dm7 -> Bbmaj7 -> C7)
    private val melodyNotes = arrayOf(
        "A4", null, "C5", "D5", "F5", null, "E5", "C5",
        "D5", null, "A4", null, "C5", "D5", "A4", null,
        "G4", null, "A4", "Bb4", "D5", null, "C5", "A4",
        "G4", null, "E4", null, "G4", null, "C5", null,
    )
    private val bassNotes = arrayOf(
        "F3", null, null, null, "C3", null, null, null,
        "D3", null, null, null, "A2", null, null, null,
        "Bb2", null, null, null, "F3", null, null, null,
        "C3", null, null, null, "G3", null, null, null,
    )
    private val noteFreqs: Map<String, Double> = buildNoteTable()

    fun start() {
        if (running) return
        running = true

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(BUFFER_SAMPLES * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack = track
        track.play()

        audioThread = Thread(::renderLoop, "ThreesAudioThread").apply {
            isDaemon = true
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    fun release() {
        running = false
        audioThread?.join(300)
        audioThread = null
        audioTrack?.let {
            runCatching {
                it.pause()
                it.flush()
                it.release()
            }
        }
        audioTrack = null
    }

    fun setSfxMuted(muted: Boolean) {
        sfxMuted = muted
    }

    fun setMusicEnabled(enabled: Boolean) {
        musicEnabled = enabled
    }

    fun setAppPaused(paused: Boolean) {
        appPaused = paused
    }

    fun sfxSlide() {
        if (sfxMuted) return
        enqueue(freq = 280.0, durationSec = 0.065, delaySec = 0.0, volume = 0.14f, decay = 28.0, harmonic2 = 0.08f, noiseMix = 0.25f)
    }

    fun sfxBump() {
        if (sfxMuted) return
        enqueue(freq = 140.0, durationSec = 0.055, delaySec = 0.0, volume = 0.16f, decay = 36.0, harmonic2 = 0.05f)
    }

    fun sfxMerge(mergedValue: Int) {
        if (sfxMuted) return
        // Warm rising marimba interval based on merged value
        val steps = when {
            mergedValue <= 3 -> 0
            mergedValue <= 6 -> 2
            mergedValue <= 12 -> 4
            mergedValue <= 24 -> 5
            mergedValue <= 48 -> 7
            mergedValue <= 96 -> 9
            mergedValue <= 192 -> 11
            else -> 12
        }
        val baseFreq = 349.23 * 2.0.pow(steps / 12.0) // F4 scale
        enqueue(baseFreq, 0.18, 0.0, 0.22f, decay = 12.0, harmonic2 = 0.28f)
        enqueue(baseFreq * 1.5, 0.20, 0.035, 0.16f, decay = 11.0, harmonic2 = 0.20f)
    }

    fun sfxNewHighTile() {
        if (sfxMuted) return
        val chord = doubleArrayOf(523.25, 659.25, 783.99, 1046.5)
        chord.forEachIndexed { idx, f ->
            enqueue(f, 0.28, idx * 0.055, 0.18f, decay = 8.5, harmonic2 = 0.25f)
        }
    }

    fun sfxGameOver() {
        if (sfxMuted) return
        val notes = doubleArrayOf(523.25, 493.88, 440.0, 392.0, 349.23)
        notes.forEachIndexed { idx, f ->
            enqueue(f, 0.28, idx * 0.11, 0.18f, decay = 7.5, harmonic2 = 0.18f)
        }
    }

    private fun enqueue(
        freq: Double,
        durationSec: Double,
        delaySec: Double,
        volume: Float,
        decay: Double,
        harmonic2: Float = 0.2f,
        noiseMix: Float = 0f,
    ) {
        voiceQueue.offer(
            ToneVoice(
                freq = freq,
                totalSamples = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(1),
                delaySamples = (delaySec * SAMPLE_RATE).toInt().coerceAtLeast(0),
                volume = volume,
                decay = decay,
                harmonic2 = harmonic2,
                noiseMix = noiseMix,
            ),
        )
    }

    private fun nextNoise(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x and 0xFFFF) / 32768f - 1f
    }

    private fun renderLoop() {
        val pcm = ShortArray(BUFFER_SAMPLES)
        var stepIdx = 0
        var sampleInStep = 0
        val samplesPerStep = (SAMPLE_RATE * 0.34).toInt() // cozy ~88 BPM eighth notes

        while (running) {
            while (true) {
                val next = voiceQueue.poll() ?: break
                if (activeVoices.size < 32) activeVoices.add(next)
            }

            for (i in 0 until BUFFER_SAMPLES) {
                if (musicEnabled && !appPaused) {
                    if (sampleInStep == 0) {
                        val idx = stepIdx % melodyNotes.size
                        melodyNotes[idx]?.let { name ->
                            noteFreqs[name]?.let { f ->
                                if (activeVoices.size < 28) {
                                    activeVoices.add(
                                        ToneVoice(f, (SAMPLE_RATE * 0.38).toInt(), 0, 0.085f, decay = 7.5, harmonic2 = 0.18f),
                                    )
                                }
                            }
                        }
                        bassNotes[idx]?.let { name ->
                            noteFreqs[name]?.let { f ->
                                if (activeVoices.size < 28) {
                                    activeVoices.add(
                                        ToneVoice(f, (SAMPLE_RATE * 0.72).toInt(), 0, 0.095f, decay = 4.2, harmonic2 = 0.10f),
                                    )
                                }
                            }
                        }
                    }
                    sampleInStep++
                    if (sampleInStep >= samplesPerStep) {
                        sampleInStep = 0
                        stepIdx++
                    }
                }

                var mix = 0f
                var vIdx = activeVoices.size - 1
                while (vIdx >= 0) {
                    val v = activeVoices[vIdx]
                    if (v.elapsed < v.delaySamples) {
                        v.elapsed++
                    } else {
                        val pos = v.elapsed - v.delaySamples
                        if (pos >= v.totalSamples) {
                            activeVoices.removeAt(vIdx)
                        } else {
                            val t = pos.toDouble() / SAMPLE_RATE.toDouble()
                            val attack = (pos / 120.0).coerceAtMost(1.0)
                            val env = (attack * exp(-v.decay * t)).toFloat()
                            v.phase = (v.phase + 2.0 * PI * v.freq / SAMPLE_RATE) % (2.0 * PI)
                            val fundamental = sin(v.phase).toFloat()
                            val overtone = sin(v.phase * 2.0).toFloat() * v.harmonic2
                            val noise = if (v.noiseMix > 0f) nextNoise() * v.noiseMix else 0f
                            mix += (fundamental + overtone + noise) * v.volume * env
                            v.elapsed++
                        }
                    }
                    vIdx--
                }

                val clamped = (mix * 0.85f).coerceIn(-1f, 1f)
                pcm[i] = (clamped * 32767f).toInt().toShort()
            }

            audioTrack?.write(pcm, 0, BUFFER_SAMPLES)
        }
    }

    private fun buildNoteTable(): Map<String, Double> {
        val names = mapOf(
            "C" to 0, "C#" to 1, "Db" to 1, "D" to 2, "D#" to 3, "Eb" to 3,
            "E" to 4, "F" to 5, "F#" to 6, "Gb" to 6, "G" to 7, "G#" to 8,
            "Ab" to 8, "A" to 9, "A#" to 10, "Bb" to 10, "B" to 11,
        )
        val map = HashMap<String, Double>()
        for (oct in 2..6) {
            for ((name, semitone) in names) {
                val midi = (oct + 1) * 12 + semitone
                map["$name$oct"] = 440.0 * 2.0.pow((midi - 69) / 12.0)
            }
        }
        return map
    }
}
