package com.inglish

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class TalkPhase { IDLE, CONNECTING, LISTENING, THINKING, SPEAKING, ANALYZING, FINISHED, ERROR }

data class TalkState(
    val phase: TalkPhase = TalkPhase.IDLE,
    val sessionId: Long? = null,
    val remainingSec: Int = TalkService.SESSION_SEC,
    val handsFree: Boolean = true,
    val lastUser: String = "",
    val lastTutor: String = "",
    val error: String? = null,
)

/** Charla en primer plano: sigue con la pantalla apagada y el teléfono en el bolsillo. */
class TalkService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var store: Store
    private lateinit var settings: Settings
    private lateinit var audioManager: AudioManager

    private var wakeLock: PowerManager.WakeLock? = null
    private var focusRequest: AudioFocusRequest? = null
    private var micThread: Thread? = null
    private var playThread: Thread? = null
    private var sessionId = 0L
    private var systemPrompt = ""
    private var apiKey = ""
    private var handsFree = true
    private var started = false
    private var finishing = false
    private var reconnects = 0
    private var resumeHandle: String? = null
    private val userLine = StringBuilder()
    private val tutorLine = StringBuilder()

    @Volatile private var running = false
    @Volatile private var client: LiveClient? = null
    @Volatile private var talkPressed = false
    @Volatile private var flushPlayback = false
    @Volatile private var playingUntil = 0L
    @Volatile private var lastVoiceAt = 0L
    @Volatile private var awaitingReply = false
    @Volatile private var speakingMs = 0L
    private val playback = LinkedBlockingQueue<ByteArray>()

    private val tutorSpeaking get() = playback.isNotEmpty() || SystemClock.elapsedRealtime() < playingUntil

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> if (!started) start(intent.getStringExtra(EXTRA_TOPIC).orEmpty())
            ACTION_FINISH -> if (started) finish() else stopSelf()
            ACTION_TALK_DOWN -> press(true)
            ACTION_TALK_UP -> press(false)
        }
        return START_NOT_STICKY
    }

    private fun start(topic: String) {
        started = true
        store = Store(this)
        settings = Settings(this)
        audioManager = getSystemService(AudioManager::class.java)
        try {
            startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            return fail("No se pudo iniciar el micrófono en primer plano")
        }
        apiKey = settings.apiKey ?: return fail("Falta la API key de Gemini")
        handsFree = settings.handsFree
        val focus = B2_FOCUSES[store.sessionCount() % B2_FOCUSES.size]
        systemPrompt = Prompts.tutor(topic, settings.interests, focus)
        sessionId = store.startSession(topic.lineSequence().firstOrNull().orEmpty().take(120), focus, System.currentTimeMillis())
        state.value = TalkState(TalkPhase.CONNECTING, sessionId, handsFree = handsFree)

        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "inglish:talk").apply { acquire(20 * 60_000L) }
        routeAudio()
        running = true
        connect()
        startPlayback()
        startMic()
        scope.launch { clock() }
    }

    // Conexión

    private fun connect() {
        val setup = LiveProtocol.setup(systemPrompt, handsFree, resumeHandle)
        lateinit var created: LiveClient
        created = LiveClient(apiKey, setup) { event ->
            scope.launch(Dispatchers.Main) { if (client === created) handle(event) }
        }
        client = created
    }

    private fun handle(event: LiveEvent) {
        if (finishing) return
        when (event) {
            LiveEvent.Ready -> if (resumeHandle == null) {
                awaitingReply = true
                sendPrompt(if (reconnects == 0) Prompts.OPENING else "(The call dropped and is back. Briefly pick up the conversation about the topic.)")
            }
            is LiveEvent.Audio -> {
                awaitingReply = false
                playback.add(event.pcm)
            }
            is LiveEvent.UserText -> {
                userLine.append(event.text)
                state.update { it.copy(lastUser = userLine.toString().trim()) }
            }
            is LiveEvent.TutorText -> {
                tutorLine.append(event.text)
                state.update { it.copy(lastTutor = tutorLine.toString().trim()) }
            }
            LiveEvent.Interrupted -> {
                playback.clear()
                flushPlayback = true
                playingUntil = 0
            }
            LiveEvent.TurnComplete -> {
                awaitingReply = false
                saveTurn()
            }
            is LiveEvent.Resumption -> resumeHandle = event.handle
            is LiveEvent.Closed -> reconnect(event.reason)
        }
    }

    private fun sendPrompt(text: String) {
        client?.send(LiveProtocol.text(text))
    }

    private fun reconnect(reason: String) {
        reconnects++
        if (reconnects > MAX_RECONNECTS) {
            finish(error = "Se perdió la conexión: $reason")
            return
        }
        state.update { it.copy(phase = TalkPhase.CONNECTING) }
        // Un handle vencido haría fallar todos los reintentos.
        if (reconnects >= 3) resumeHandle = null
        scope.launch {
            delay(1_000L * reconnects)
            if (!finishing) connect()
        }
    }

    private fun saveTurn() {
        val now = System.currentTimeMillis()
        userLine.toString().trim().takeIf { it.isNotEmpty() }?.let { store.addUtterance(sessionId, "user", it, now) }
        tutorLine.toString().trim().takeIf { it.isNotEmpty() }?.let { store.addUtterance(sessionId, "assistant", it, now) }
        userLine.clear()
        tutorLine.clear()
    }

    private fun press(down: Boolean) {
        if (!running || handsFree || talkPressed == down) return
        if (down) {
            playback.clear()
            flushPlayback = true
            playingUntil = 0
            client?.send(LiveProtocol.activityStart())
            talkPressed = true
        } else {
            talkPressed = false
            client?.send(LiveProtocol.activityEnd())
            awaitingReply = true
        }
    }

    /** Actualiza el indicador y corta al llegar al techo, sin pisar al tutor. */
    private suspend fun clock() {
        val startedAt = SystemClock.elapsedRealtime()
        while (!finishing) {
            val elapsed = ((SystemClock.elapsedRealtime() - startedAt) / 1000).toInt()
            val now = SystemClock.elapsedRealtime()
            val phase = when {
                client?.ready != true -> TalkPhase.CONNECTING
                tutorSpeaking -> TalkPhase.SPEAKING
                awaitingReply || (handsFree && userLine.isNotEmpty() && now - lastVoiceAt > 1_200) -> TalkPhase.THINKING
                else -> TalkPhase.LISTENING
            }
            state.update { it.copy(phase = phase, remainingSec = (SESSION_SEC - elapsed).coerceAtLeast(0)) }
            val userBusy = talkPressed || now - lastVoiceAt < 2_000
            if (elapsed >= SESSION_SEC + GRACE_SEC || (elapsed >= SESSION_SEC && !tutorSpeaking && !userBusy)) {
                finish()
                return
            }
            delay(200)
        }
    }

    // Audio

    private fun routeAudio() {
        val attributes = voiceAttributes()
        focusRequest = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS) finish() }
            .build().also { audioManager.requestAudioFocus(it) }
        audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
        // Auriculares con micrófono si hay; si no, el altavoz (no el auricular de llamadas).
        val devices = audioManager.availableCommunicationDevices
        val device = DEVICE_ORDER.firstNotNullOfOrNull { type -> devices.firstOrNull { it.type == type } }
        if (device != null) runCatching { audioManager.setCommunicationDevice(device) }
    }

    private fun voiceAttributes() = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    @SuppressLint("MissingPermission") // MainActivity lo pide antes de iniciar el servicio.
    private fun startMic() {
        val minBuffer = AudioRecord.getMinBufferSize(MIC_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val record = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION, MIC_RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, FRAME_BYTES * 8),
            ).also { check(it.state == AudioRecord.STATE_INITIALIZED); it.startRecording() }
        }.getOrElse { return finish(error = "No se pudo abrir el micrófono") }
        val echo = if (AcousticEchoCanceler.isAvailable()) AcousticEchoCanceler.create(record.audioSessionId) else null
        echo?.enabled = true

        val file = File(noBackupFilesDir, "session-$sessionId.pcm")
        store.setAudio(sessionId, file.path)
        micThread = thread(name = "talk-mic") {
            val frame = ByteArray(FRAME_BYTES)
            var written = 0L
            try {
                file.outputStream().buffered().use { out ->
                    while (running) {
                        val n = record.read(frame, 0, frame.size)
                        if (n <= 0) break
                        if (!handsFree && !talkPressed) continue
                        client?.sendAudio(frame, n)
                        // El audio del análisis excluye los turnos del tutor: menos eco y menos peso.
                        if (tutorSpeaking) continue
                        if (rms(frame, n) > VOICE_RMS) {
                            speakingMs += n / 2 * 1000L / MIC_RATE
                            lastVoiceAt = SystemClock.elapsedRealtime()
                        }
                        if (written < MAX_AUDIO_BYTES) {
                            out.write(frame, 0, n)
                            written += n
                        }
                    }
                }
            } finally {
                echo?.release()
                record.release()
            }
            if (running) scope.launch(Dispatchers.Main) { finish(error = "El micrófono dejó de responder") }
        }
    }

    private fun startPlayback() {
        val format = AudioFormat.Builder().setSampleRate(TUTOR_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
        val minBuffer = AudioTrack.getMinBufferSize(TUTOR_RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val track = AudioTrack.Builder().setAudioAttributes(voiceAttributes()).setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer, TUTOR_RATE / 5)).build()
        track.play()
        playThread = thread(name = "talk-play") {
            try {
                while (running) {
                    if (flushPlayback) {
                        flushPlayback = false
                        track.pause(); track.flush(); track.play()
                    }
                    val chunk = playback.poll(50, TimeUnit.MILLISECONDS) ?: continue
                    var offset = 0
                    // Escribir de a poco permite cortar enseguida cuando el usuario interrumpe.
                    while (offset < chunk.size && running && !flushPlayback) {
                        val size = minOf(1_920, chunk.size - offset)
                        val now = SystemClock.elapsedRealtime()
                        playingUntil = maxOf(now, playingUntil) + size / 2 * 1000L / TUTOR_RATE
                        if (track.write(chunk, offset, size) < 0) break
                        offset += size
                    }
                }
            } finally {
                track.release()
            }
        }
    }

    // Cierre

    private fun finish(error: String? = null) {
        if (finishing) return
        finishing = true
        state.update { it.copy(phase = TalkPhase.ANALYZING) }
        running = false
        client?.close()
        client = null
        val duration = SESSION_SEC - state.value.remainingSec
        scope.launch {
            withContext(Dispatchers.IO) {
                micThread?.join(2_000)
                playThread?.join(2_000)
            }
            releaseAudio()
            saveTurn()
            store.endSession(sessionId, duration, speakingMs)
            val result = runCatching { analyzeSession(store, apiKey, sessionId) }
            val problem = result.exceptionOrNull()?.let { "Análisis pendiente: ${it.message}" } ?: error
            val analyzed = result.isSuccess
            state.update {
                it.copy(phase = if (analyzed) TalkPhase.FINISHED else TalkPhase.ERROR, error = problem)
            }
            stopSelf()
        }
    }

    private fun fail(message: String) {
        finishing = true
        state.value = TalkState(TalkPhase.ERROR, error = message)
        stopSelf()
    }

    private fun releaseAudio() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
        audioManager.clearCommunicationDevice()
        audioManager.mode = AudioManager.MODE_NORMAL
    }

    override fun onDestroy() {
        running = false
        client?.close()
        if (focusRequest != null) releaseAudio()
        wakeLock?.takeIf { it.isHeld }?.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Charla en curso", NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val end = PendingIntent.getService(this, 1, intent(this, ACTION_FINISH), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mic)
            .setContentTitle("Charla en curso")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Finalizar", end).build())
            .build()
    }

    companion object {
        const val SESSION_SEC = 600
        private const val GRACE_SEC = 30
        private const val MAX_RECONNECTS = 5
        private const val FRAME_BYTES = 1_280 // 40 ms
        private const val VOICE_RMS = 500.0
        // En base64 son 18,7 MB; el límite de la API es 20 MB por pedido.
        private const val MAX_AUDIO_BYTES = 14_000_000L
        private const val CHANNEL = "talk"
        private const val NOTIFICATION_ID = 1
        private const val EXTRA_TOPIC = "topic"
        private const val ACTION_START = "start"
        private const val ACTION_FINISH = "finish"
        private const val ACTION_TALK_DOWN = "talk_down"
        private const val ACTION_TALK_UP = "talk_up"
        private val DEVICE_ORDER = listOf(
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )

        private val state = MutableStateFlow(TalkState())
        val talk: StateFlow<TalkState> = state.asStateFlow()

        private fun intent(context: Context, action: String) =
            Intent(context, TalkService::class.java).setAction(action)

        fun start(context: Context, topic: String) {
            state.value = TalkState(TalkPhase.CONNECTING)
            context.startForegroundService(intent(context, ACTION_START).putExtra(EXTRA_TOPIC, topic))
        }

        fun finish(context: Context) {
            context.startService(intent(context, ACTION_FINISH))
        }

        fun press(context: Context, down: Boolean) {
            context.startService(intent(context, if (down) ACTION_TALK_DOWN else ACTION_TALK_UP))
        }

        fun reset() {
            state.value = TalkState()
        }
    }
}

/** Analiza una sesión cerrada y borra su audio. Si falla, queda pendiente y se puede reintentar. */
suspend fun analyzeSession(store: Store, apiKey: String, sessionId: Long) = withContext(Dispatchers.IO) {
    val session = store.session(sessionId) ?: return@withContext
    if (session.status == Store.DONE) return@withContext
    val transcript = store.transcript(sessionId)
    val file = session.audioPath?.let(::File)?.takeIf { it.length() >= MIC_RATE * 2 }
    val spoke = transcript.any { it.first == "user" }
    val audioToDelete = if (!spoke) {
        store.discardSession(sessionId)
    } else {
        val analysis = GeminiApi(apiKey).analyze(file?.readBytes(), transcript, store.recentMistakes(), session.focus)
        store.saveAnalysis(sessionId, analysis, System.currentTimeMillis())
    }
    audioToDelete?.let { File(it).delete() }
}
