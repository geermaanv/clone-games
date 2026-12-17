package com.tengentetris

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.tengentetris.audio.NesAudioEngine
import com.tengentetris.game.HapticCue
import com.tengentetris.game.TengenEngine
import com.tengentetris.ui.TengenScreen

class MainActivity : ComponentActivity() {
    private lateinit var audioEngine: NesAudioEngine
    private lateinit var gameEngine: TengenEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences("tengen_tetris_prefs", Context.MODE_PRIVATE)
        val savedHigh = prefs.getInt("high_score", 0)

        audioEngine = NesAudioEngine().apply { start() }
        gameEngine = TengenEngine(
            audio = audioEngine,
            initialHighScore = savedHigh,
            onSaveHighScore = { newHigh ->
                prefs.edit().putInt("high_score", newHigh).apply()
            },
            onHaptic = ::triggerHaptic,
        )

        setContent {
            TengenScreen(
                engine = gameEngine,
                onToggleMute = { muted -> audioEngine.setMuted(muted) },
            )
        }
    }

    override fun onPause() {
        super.onPause()
        gameEngine.pauseIfPlaying()
    }

    override fun onDestroy() {
        super.onDestroy()
        audioEngine.release()
    }

    @Suppress("DEPRECATION")
    private fun triggerHaptic(cue: HapticCue) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return

        val effect = when (cue) {
            HapticCue.TICK -> VibrationEffect.createOneShot(8, 60)
            HapticCue.ROTATE -> VibrationEffect.createOneShot(12, 90)
            HapticCue.LOCK -> VibrationEffect.createOneShot(20, 140)
            HapticCue.TETRIS -> VibrationEffect.createWaveform(longArrayOf(0, 25, 30, 50), intArrayOf(0, 180, 0, 240), -1)
            HapticCue.GAMEOVER -> VibrationEffect.createWaveform(longArrayOf(0, 60, 40, 110), intArrayOf(0, 180, 0, 220), -1)
        }
        runCatching { vibrator.vibrate(effect) }
    }
}
