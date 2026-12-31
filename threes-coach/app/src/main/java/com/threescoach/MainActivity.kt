package com.threescoach

import android.os.Bundle
import android.view.HapticFeedbackConstants
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: GameViewModel by viewModels()
    private val audio = ThreesAudioEngine()
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { it?.let(vm::export) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        audio.start()
        setContent {
            CoachTheme {
                audio.setSfxMuted(!vm.sound)
                audio.setMusicEnabled(vm.music)
                BackHandler(vm.screen != Screen.Play) { vm.back() }
                when (vm.screen) {
                    Screen.Play -> PlayScreen(
                        vm.play, vm.warning, vm.warnings, vm.music, vm.sound, ::move, vm::undo, vm::newGame, vm::openProgress, vm::openReplay,
                        vm::dismissWarning, vm::toggleWarnings, vm::toggleMusic, vm::toggleSound,
                    )
                    Screen.Progress -> vm.progress?.let {
                        ProgressScreen(it, vm.message, vm::back, vm::openPractice, vm::openReplay) { exporter.launch("threes-coach.csv") }
                    }
                    Screen.Replay -> vm.replay?.let { ReplayScreen(it, vm::back, vm::seek, vm::playFromReplay) }
                    Screen.Practice -> vm.practice?.let { PracticeScreen(it, vm::back, vm::answer, vm::nextPractice) }
                }
            }
        }
    }

    private fun move(dir: Dir) {
        val merged = vm.move(dir)
        when {
            merged == null -> audio.sfxBump()
            vm.play?.over == true -> audio.sfxGameOver()
            merged > 0 -> audio.sfxMerge(Rules.face(merged))
            else -> audio.sfxSlide()
        }
        window.decorView.performHapticFeedback(
            if (merged == null) HapticFeedbackConstants.LONG_PRESS else HapticFeedbackConstants.CLOCK_TICK,
        )
    }

    override fun onResume() {
        super.onResume()
        audio.setAppPaused(false)
    }

    override fun onPause() {
        super.onPause()
        audio.setAppPaused(true)
    }

    override fun onDestroy() {
        audio.release()
        super.onDestroy()
    }
}
