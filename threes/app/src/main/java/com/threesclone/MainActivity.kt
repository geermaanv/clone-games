package com.threesclone

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.threesclone.audio.ThreesAudioEngine
import com.threesclone.game.ThreesEngine
import com.threesclone.ui.ThreesHaptic
import com.threesclone.ui.ThreesScreen

class MainActivity : ComponentActivity() {
    private lateinit var audioEngine: ThreesAudioEngine
    private lateinit var gameEngine: ThreesEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val prefs = getSharedPreferences("threes_clone_prefs", Context.MODE_PRIVATE)
        val savedHigh = prefs.getInt("high_score", 0)
        val savedBestTile = prefs.getInt("best_tile", 3)

        audioEngine = ThreesAudioEngine().apply { start() }
        gameEngine = ThreesEngine(
            initialHighScore = savedHigh,
            initialBestTile = savedBestTile,
        )

        prefs.getString("saved_run", null)?.let { serialized ->
            gameEngine.restore(serialized)
        }

        setContent {
            ThreesScreen(
                engine = gameEngine,
                audio = audioEngine,
                onSaveState = { saveState() },
                onHaptic = ::triggerHaptic,
            )
        }
    }

    override fun onResume() {
        super.onResume()
        audioEngine.setAppPaused(false)
    }

    override fun onPause() {
        super.onPause()
        saveState()
        audioEngine.setAppPaused(true)
    }

    override fun onDestroy() {
        super.onDestroy()
        saveState()
        audioEngine.release()
    }

    private fun saveState() {
        val prefs = getSharedPreferences("threes_clone_prefs", Context.MODE_PRIVATE)
        prefs.edit()
            .putInt("high_score", gameEngine.highScore)
            .putInt("best_tile", gameEngine.bestTileEver)
            .putString("saved_run", gameEngine.serialize())
            .apply()
    }

    @Suppress("DEPRECATION")
    private fun triggerHaptic(cue: ThreesHaptic) {
        val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
        if (vibrator == null || !vibrator.hasVibrator()) return

        val effect = when (cue) {
            ThreesHaptic.SLIDE -> VibrationEffect.createOneShot(8, 55)
            ThreesHaptic.MERGE -> VibrationEffect.createOneShot(16, 115)
            ThreesHaptic.NEW_BEST -> VibrationEffect.createWaveform(longArrayOf(0, 20, 35, 35), intArrayOf(0, 140, 0, 220), -1)
            ThreesHaptic.BUMP -> VibrationEffect.createOneShot(10, 45)
            ThreesHaptic.GAME_OVER -> VibrationEffect.createWaveform(longArrayOf(0, 40, 40, 80), intArrayOf(0, 120, 0, 180), -1)
        }
        runCatching { vibrator.vibrate(effect) }
    }
}
