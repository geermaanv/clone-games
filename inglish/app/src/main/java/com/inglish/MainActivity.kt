package com.inglish

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.inglish.ui.HomeScreen
import com.inglish.ui.InglishTheme
import com.inglish.ui.ReviewScreen
import com.inglish.ui.SettingsScreen
import com.inglish.ui.SummaryScreen
import com.inglish.ui.TalkScreen

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private var afterPermission: (() -> Unit)? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic()) afterPermission?.invoke() else vm.message = "Sin permiso de micrófono no se puede practicar"
        afterPermission = null
    }
    private val exporter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        it?.let(vm::export)
    }
    private val importer = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::import) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            InglishTheme {
                val talk by TalkService.talk.collectAsState()
                BackHandler(vm.screen != Screen.Home && vm.screen != Screen.Talk) { vm.home() }
                when (vm.screen) {
                    Screen.Home -> HomeScreen(
                        due = vm.dueCount, pending = vm.pending != null, analyzing = vm.analyzing, message = vm.message,
                        onReview = { topic -> practise { vm.startReview(topic) } }, onTalk = { topic -> practise { vm.startTalk(topic) } },
                        onRetry = vm::retryAnalysis, onSettings = vm::openSettings,
                    )
                    Screen.Talk -> TalkScreen(
                        state = talk, onFinish = { TalkService.finish(this) },
                        onPress = { TalkService.press(this, it) },
                    )
                    is Screen.Summary -> vm.summary?.let { (session, cards) ->
                        SummaryScreen(session.note, cards, vm.message, vm::setActive, vm::say, vm::home)
                    }
                    Screen.Review -> ReviewScreen(
                        state = vm.review, onStop = vm::stopListening, onRetry = vm::retryAnswer, onRate = vm::rate,
                        onHold = vm::holdCountdown, onTalk = { practise { vm.startTalk(vm.nextTopic) } }, onHome = vm::home,
                    )
                    Screen.Settings -> SettingsScreen(
                        hasKey = vm.settings.apiKey != null, interests = vm.settings.interests,
                        handsFree = vm.settings.handsFree, message = vm.message,
                        onSave = { key, interests, handsFree ->
                            if (key.isNotBlank()) vm.settings.apiKey = key
                            vm.settings.interests = interests
                            vm.settings.handsFree = handsFree
                            vm.message = null
                            vm.home()
                        },
                        onExport = { exporter.launch("inglish-backup.db") },
                        onImport = { importer.launch(arrayOf("*/*")) },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (vm.screen == Screen.Home) vm.refresh()
    }

    override fun onStop() {
        super.onStop()
        vm.onBackground()
    }

    private fun hasMic() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun practise(action: () -> Unit) {
        when {
            vm.settings.apiKey == null -> vm.openSettings()
            hasMic() -> action()
            else -> {
                afterPermission = action
                permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS))
            }
        }
    }
}
