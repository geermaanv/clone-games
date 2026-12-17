package com.tengentetris.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.pow

enum class MusicTrack(val label: String) {
    BRADINSKY("BRADINSKY"),
    KALINKA("KALINKA"),
    TROIKA("TROIKA"),
    LOGINSKA("LOGINSKA"),
    OFF("OFF"),
}

private enum class WaveType { SQUARE, TRIANGLE, NOISE }

private class SfxVoice(
    val wave: WaveType,
    val freq: Double,
    val totalSamples: Int,
    val delaySamples: Int,
    val volume: Float,
) {
    var elapsed: Int = 0
    var phase: Double = 0.0
}

private data class TrackData(
    val bpm: Double,
    val melody: List<String?>,
    val harmony: List<String?>,
    val bass: List<String?>,
)

class NesAudioEngine {
    companion object {
        private const val SAMPLE_RATE = 44100
        private const val BUFFER_SAMPLES = 1024
    }

    private val noteFreqs: Map<String, Double> = buildNoteTable()
    private val tracks: Map<MusicTrack, TrackData> = buildTracks()

    @Volatile private var running = false
    @Volatile private var muted = false
    @Volatile private var musicPlaying = false
    @Volatile private var currentTrack: MusicTrack = MusicTrack.BRADINSKY
    @Volatile private var tempoMultiplier: Double = 1.0
    @Volatile private var resetTrackFlag = false

    private val sfxQueue = ConcurrentLinkedQueue<SfxVoice>()
    private val activeSfx = ArrayList<SfxVoice>(24)

    private var audioThread: Thread? = null
    private var audioTrack: AudioTrack? = null

    private var lfsr: Int = 0x7FFF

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

        audioThread = Thread(::renderLoop, "NesAudioThread").apply {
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

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
    }

    fun setTempoMultiplier(mult: Double) {
        tempoMultiplier = mult.coerceIn(0.85, 1.35)
    }

    fun startMusic(track: MusicTrack) {
        currentTrack = track
        if (track == MusicTrack.OFF) {
            musicPlaying = false
        } else {
            resetTrackFlag = true
            musicPlaying = true
        }
    }

    fun stopMusic() {
        musicPlaying = false
    }

    // --- 8-bit NES Sound Effects ---
    fun sfxMove() {
        enqueue(WaveType.SQUARE, 460.0, 0.025, 0.0, 0.14f)
    }

    fun sfxRotate() {
        enqueue(WaveType.SQUARE, 620.0, 0.030, 0.0, 0.14f)
        enqueue(WaveType.SQUARE, 880.0, 0.035, 0.025, 0.13f)
    }

    fun sfxLock() {
        enqueue(WaveType.TRIANGLE, 145.0, 0.065, 0.0, 0.28f)
        enqueue(WaveType.NOISE, 900.0, 0.040, 0.0, 0.09f)
    }

    fun sfxLineClear(lines: Int) {
        if (lines >= 4) {
            val notes = doubleArrayOf(523.25, 659.25, 783.99, 1046.5, 783.99, 1046.5)
            notes.forEachIndexed { i, f ->
                enqueue(WaveType.SQUARE, f, 0.090, i * 0.055, 0.22f)
            }
        } else {
            val notes = doubleArrayOf(440.0, 587.33, 783.99)
            notes.forEachIndexed { i, f ->
                enqueue(WaveType.SQUARE, f, 0.070, i * 0.045, 0.18f)
            }
        }
    }

    fun sfxLevelUp() {
        val notes = doubleArrayOf(440.0, 554.37, 659.25, 880.0)
        notes.forEachIndexed { i, f ->
            enqueue(WaveType.SQUARE, f, 0.100, i * 0.065, 0.20f)
        }
    }

    fun sfxMenuMove() {
        enqueue(WaveType.SQUARE, 720.0, 0.028, 0.0, 0.14f)
    }

    fun sfxMenuSelect() {
        enqueue(WaveType.SQUARE, 523.25, 0.040, 0.0, 0.16f)
        enqueue(WaveType.SQUARE, 1046.5, 0.080, 0.040, 0.16f)
    }

    fun sfxGameOver() {
        val notes = doubleArrayOf(392.0, 369.99, 349.23, 329.63, 293.66, 261.63)
        notes.forEachIndexed { i, f ->
            enqueue(WaveType.SQUARE, f, 0.140, i * 0.110, 0.20f)
            enqueue(WaveType.TRIANGLE, f / 2.0, 0.140, i * 0.110, 0.22f)
        }
    }

    private fun enqueue(wave: WaveType, freq: Double, durationSec: Double, delaySec: Double, volume: Float) {
        if (muted) return
        sfxQueue.offer(
            SfxVoice(
                wave = wave,
                freq = freq,
                totalSamples = (durationSec * SAMPLE_RATE).toInt().coerceAtLeast(1),
                delaySamples = (delaySec * SAMPLE_RATE).toInt().coerceAtLeast(0),
                volume = volume,
            ),
        )
    }

    private fun nextNoiseSample(): Float {
        val bit = (lfsr xor (lfsr shr 1)) and 1
        lfsr = (lfsr shr 1) or (bit shl 14)
        return if ((lfsr and 1) == 1) 1f else -1f
    }

    private fun renderLoop() {
        val pcm = ShortArray(BUFFER_SAMPLES)
        var stepIndex = 0
        var sampleInStep = 0
        var melPhase = 0.0
        var harmPhase = 0.0
        var bassPhase = 0.0
        var noiseHold = 0f
        var noiseCounter = 0

        while (running) {
            if (resetTrackFlag) {
                resetTrackFlag = false
                stepIndex = 0
                sampleInStep = 0
            }

            while (true) {
                val next = sfxQueue.poll() ?: break
                if (activeSfx.size < 24) activeSfx.add(next)
            }

            val trackData = if (musicPlaying) tracks[currentTrack] else null
            val samplesPerStep = if (trackData != null) {
                ((60.0 / (trackData.bpm * tempoMultiplier)) / 2.0 * SAMPLE_RATE).toInt().coerceAtLeast(1000)
            } else {
                8000
            }

            for (i in 0 until BUFFER_SAMPLES) {
                var mix = 0f

                if (!muted && trackData != null) {
                    val idx = stepIndex % trackData.melody.size
                    val progress = sampleInStep.toFloat() / samplesPerStep.toFloat()

                    val melFreq = trackData.melody[idx]?.let { noteFreqs[it] } ?: 0.0
                    if (melFreq > 0.0 && progress < 0.84f) {
                        melPhase = (melPhase + melFreq / SAMPLE_RATE) % 1.0
                        val env = if (progress > 0.70f) (0.84f - progress) / 0.14f else 1f
                        val sq = if (melPhase < 0.25) 1f else -1f
                        mix += sq * 0.15f * env
                    }

                    val harmFreq = trackData.harmony[idx]?.let { noteFreqs[it] } ?: 0.0
                    if (harmFreq > 0.0 && progress < 0.76f) {
                        harmPhase = (harmPhase + harmFreq / SAMPLE_RATE) % 1.0
                        val sq = if (harmPhase < 0.50) 1f else -1f
                        mix += sq * 0.07f
                    }

                    val bassFreq = trackData.bass[idx]?.let { noteFreqs[it] } ?: 0.0
                    if (bassFreq > 0.0 && progress < 0.90f) {
                        bassPhase = (bassPhase + bassFreq / SAMPLE_RATE) % 1.0
                        val tri = (4.0 * abs(bassPhase - 0.5) - 1.0).toFloat()
                        mix += tri * 0.22f
                    }

                    // Crisp 8-bit NES noise percussion
                    val percEnv = when {
                        idx % 4 == 2 && progress < 0.16f -> (1f - progress / 0.16f) * 0.055f
                        idx % 4 == 0 && progress < 0.10f -> (1f - progress / 0.10f) * 0.04f
                        else -> 0f
                    }
                    if (percEnv > 0f) {
                        noiseCounter++
                        if (noiseCounter >= 6) {
                            noiseCounter = 0
                            noiseHold = nextNoiseSample()
                        }
                        mix += noiseHold * percEnv
                    }

                    sampleInStep++
                    if (sampleInStep >= samplesPerStep) {
                        sampleInStep = 0
                        stepIndex++
                    }
                }

                // Mix active SFX voices
                var vIdx = activeSfx.size - 1
                while (vIdx >= 0) {
                    val v = activeSfx[vIdx]
                    if (v.elapsed < v.delaySamples) {
                        v.elapsed++
                    } else {
                        val activePos = v.elapsed - v.delaySamples
                        if (activePos >= v.totalSamples) {
                            activeSfx.removeAt(vIdx)
                        } else {
                            if (!muted) {
                                val env = 1f - (activePos.toFloat() / v.totalSamples.toFloat())
                                val sample = when (v.wave) {
                                    WaveType.SQUARE -> {
                                        v.phase = (v.phase + v.freq / SAMPLE_RATE) % 1.0
                                        if (v.phase < 0.5) 1f else -1f
                                    }
                                    WaveType.TRIANGLE -> {
                                        v.phase = (v.phase + v.freq / SAMPLE_RATE) % 1.0
                                        (4.0 * abs(v.phase - 0.5) - 1.0).toFloat()
                                    }
                                    WaveType.NOISE -> nextNoiseSample()
                                }
                                mix += sample * v.volume * env
                            }
                            v.elapsed++
                        }
                    }
                    vIdx--
                }

                val clamped = (mix * 0.72f).coerceIn(-1f, 1f)
                pcm[i] = (clamped * 32767f).toInt().toShort()
            }

            audioTrack?.write(pcm, 0, BUFFER_SAMPLES)
        }
    }

    private fun buildNoteTable(): Map<String, Double> {
        val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
        val map = HashMap<String, Double>()
        for (oct in 1..7) {
            for (i in names.indices) {
                val midi = (oct + 1) * 12 + i
                map[names[i] + oct] = 440.0 * 2.0.pow((midi - 69) / 12.0)
            }
        }
        return map
    }

    private fun buildTracks(): Map<MusicTrack, TrackData> = mapOf(
        MusicTrack.BRADINSKY to TrackData(
            bpm = 152.0,
            melody = listOf(
                "E5","E5","B4","E5","G5","F#5","E5","D#5",
                "E5","B4","G4","B4","E5",null,"B4",null,
                "C5","C5","G4","C5","E5","D5","C5","B4",
                "A4","B4","C5","D5","B4",null,"E5",null,
                "G5","G5","F#5","E5","F#5","F#5","E5","D#5",
                "E5","E5","D5","C5","B4","A4","G4","F#4",
                "E4","G4","B4","E5","F#5","G5","F#5","D#5",
                "E5",null,"B4",null,"E5",null,null,null,
            ),
            bass = listOf(
                "E3","B3","E3","B3","E3","B3","B2","F#3",
                "E3","B3","E3","B3","E3","G3","B3","E3",
                "C3","G3","C3","G3","A2","E3","A2","E3",
                "F#2","C3","A2","F#3","B2","F#3","B2","D#3",
                "E3","B3","G3","E3","B2","F#3","D#3","B2",
                "C3","G3","A2","E3","B2","F#3","B2","D#3",
                "E3","B3","G3","E3","A2","C3","B2","F#3",
                "E3","B2","E3","B2","E3",null,"B2",null,
            ),
            harmony = listOf(
                "B4",null,"G4",null,"B4",null,"A4",null,
                "G4",null,"E4",null,"G4",null,"F#4",null,
                "G4",null,"E4",null,"C5",null,"A4",null,
                "F#4",null,"A4",null,"F#4",null,"B4",null,
                "B4",null,"B4",null,"A4",null,"A4",null,
                "G4",null,"E4",null,"F#4",null,"D#4",null,
                "G4",null,"B4",null,"C5",null,"A4",null,
                "G4",null,"F#4",null,"G4",null,null,null,
            ),
        ),
        MusicTrack.KALINKA to TrackData(
            bpm = 158.0,
            melody = listOf(
                "A5",null,"G5","F5","E5","F5","G5","E5",
                "F5",null,"D5",null,"D5",null,null,null,
                "A5",null,"G5","F5","E5","F5","G5","E5",
                "F5",null,"D5",null,"D5",null,"A4",null,
                "F5","F5","E5","D5","E5","E5","D5","C#5",
                "D5","E5","F5","G5","A5",null,"F5",null,
                "G5","G5","F5","E5","F5","F5","E5","D5",
                "E5","C#5","A4","C#5","D5",null,null,null,
            ),
            bass = listOf(
                "D3","A3","D3","A3","A2","E3","A2","E3",
                "D3","A3","D3","F3","D3","A2","D3","A2",
                "D3","A3","D3","A3","A2","E3","A2","E3",
                "D3","A3","D3","F3","D3","A2","D3",null,
                "D3","A3","D3","A3","A2","E3","A2","E3",
                "D3","A3","F3","D3","F3","C4","A3","F3",
                "G2","D3","G2","D3","D3","A3","D3","A3",
                "A2","E3","A2","E3","D3","A2","D3",null,
            ),
            harmony = listOf(
                "F5",null,"E5","D5","C#5","D5","E5","C#5",
                "D5",null,"A4",null,"A4",null,null,null,
                "F5",null,"E5","D5","C#5","D5","E5","C#5",
                "D5",null,"A4",null,"A4",null,null,null,
                "D5",null,"A4",null,"C#5",null,"A4",null,
                "A4",null,"D5",null,"F5",null,"D5",null,
                "D5",null,"B4",null,"D5",null,"A4",null,
                "C#5",null,"A4",null,"A4",null,null,null,
            ),
        ),
        MusicTrack.TROIKA to TrackData(
            bpm = 146.0,
            melody = listOf(
                "E5","A5","G5","F5","E5","D5","C5","B4",
                "A4","C5","E5","A5","G#5",null,"E5",null,
                "F5","A5","G5","F5","E5","G5","F5","E5",
                "D5","F5","E5","D5","C5","B4","A4",null,
                "C5","E5","G5","E5","D5","F5","A5","F5",
                "E5","G#5","B5","G#5","A5",null,"E5",null,
                "F5","E5","D5","C5","B4","C5","D5","E5",
                "C5","B4","A4","G#4","A4",null,null,null,
            ),
            bass = listOf(
                "A2","E3","A2","E3","A2","E3","A2","E3",
                "A2","E3","C3","A2","E2","B2","E3","B2",
                "D3","A3","D3","A3","C3","G3","C3","G3",
                "B2","F3","E2","B2","A2","E3","A2","E3",
                "C3","G3","C3","G3","D3","A3","D3","A3",
                "E2","B2","E3","B2","A2","E3","C3","A2",
                "D3","A3","F3","D3","E2","B2","E3","B2",
                "A2","E3","E2","B2","A2",null,"E2",null,
            ),
            harmony = listOf(
                "C5",null,"E5",null,"C5",null,"A4",null,
                "E4",null,"A4",null,"B4",null,"G#4",null,
                "A4",null,"D5",null,"G4",null,"C5",null,
                "F4",null,"G#4",null,"E4",null,"C5",null,
                "G4",null,"C5",null,"A4",null,"D5",null,
                "B4",null,"E5",null,"C5",null,"A4",null,
                "A4",null,"F4",null,"G#4",null,"B4",null,
                "E4",null,"E4",null,"E4",null,null,null,
            ),
        ),
        MusicTrack.LOGINSKA to TrackData(
            bpm = 148.0,
            melody = listOf(
                "E5",null,"B4","C5","D5",null,"C5","B4",
                "A4",null,"A4","C5","E5",null,"D5","C5",
                "B4",null,null,"C5","D5",null,"E5",null,
                "C5",null,"A4",null,"A4",null,null,null,
                null,"D5",null,"F5","A5",null,"G5","F5",
                "E5",null,null,"C5","E5",null,"D5","C5",
                "B4",null,"B4","C5","D5",null,"E5",null,
                "C5",null,"A4",null,"A4",null,null,null,
            ),
            bass = listOf(
                "E2","E3","E2","E3","E2","E3","E2","E3",
                "A2","A3","A2","A3","A2","A3","A2","A3",
                "G#2","G#3","G#2","G#3","E2","E3","E2","E3",
                "A2","A3","A2","A3","A2","B2","C3","D3",
                "D3","D4","D3","D4","D3","D4","D3","D4",
                "C3","C4","C3","C4","C3","C4","C3","C4",
                "B2","B3","E2","E3","E2","E3","G#2","B2",
                "A2","E3","A2","E3","A2",null,null,null,
            ),
            harmony = listOf(
                "B4",null,"G#4","A4","B4",null,"A4","G#4",
                "E4",null,"E4","A4","C5",null,"B4","A4",
                "G#4",null,null,"A4","B4",null,"C5",null,
                "A4",null,"E4",null,"E4",null,null,null,
                null,"A4",null,"D5","F5",null,"E5","D5",
                "C5",null,null,"A4","C5",null,"B4","A4",
                "G#4",null,"G#4","A4","B4",null,"C5",null,
                "A4",null,"E4",null,"E4",null,null,null,
            ),
        ),
    )
}
