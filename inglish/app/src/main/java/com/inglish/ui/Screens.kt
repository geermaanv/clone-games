package com.inglish.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.inglish.Card
import com.inglish.Rating
import com.inglish.ReviewPhase
import com.inglish.ReviewState
import com.inglish.TalkPhase
import com.inglish.TalkState

@Composable
fun InglishTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF7FE0B0), onPrimary = Color(0xFF00331F),
        background = Color(0xFF101418), onBackground = Color(0xFFF2F4F5),
        surface = Color(0xFF101418), onSurface = Color(0xFFF2F4F5),
        surfaceVariant = Color(0xFF1D242A), onSurfaceVariant = Color(0xFFB9C3CA),
        error = Color(0xFFFFB4AB),
    )
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = colors.background, content = content)
    }
}

@Composable
private fun Page(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
    content = content,
)

@Composable
private fun BigButton(text: String, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().heightIn(min = 72.dp), shape = RoundedCornerShape(20.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
    }

@Composable
private fun Message(text: String?) {
    if (text != null) Text(text, color = MaterialTheme.colorScheme.error)
}

@Composable
private fun Label(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun HomeScreen(
    due: Int, pending: Boolean, analyzing: Boolean, message: String?,
    onReview: (String) -> Unit, onTalk: (String) -> Unit, onRetry: () -> Unit, onSettings: () -> Unit,
) = Page {
    var topic by rememberSaveable { mutableStateOf("") }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text("inglish", style = MaterialTheme.typography.headlineMedium)
        TextButton(onSettings) { Text("Ajustes") }
    }
    Message(message)
    if (pending) {
        OutlinedButton(onRetry, Modifier.fillMaxWidth(), enabled = !analyzing) {
            Text(if (analyzing) "Analizando la última charla…" else "Analizar la charla pendiente")
        }
    }
    Spacer(Modifier.height(24.dp))
    if (due > 0) {
        BigButton("Repaso de hoy ($due)") { onReview(topic) }
        Label("Después sigue la charla.")
    } else {
        BigButton("Charla de 10 min") { onTalk(topic) }
    }
    OutlinedTextField(
        topic, { topic = it.take(6_000) }, Modifier.fillMaxWidth(), minLines = 3, maxLines = 8,
        label = { Text("Tema o texto (opcional)") },
        supportingText = { Text("Vacío: el tutor elige según tus intereses.") },
    )
    if (due > 0) TextButton({ onTalk(topic) }) { Text("Ir directo a la charla") }
}

@Composable
fun TalkScreen(state: TalkState, onFinish: () -> Unit, onPress: (Boolean) -> Unit) {
    var reveal by remember { mutableStateOf(false) }
    val closing = state.phase == TalkPhase.ANALYZING
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().clickable { reveal = !reveal }.padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "%d:%02d".format(state.remainingSec / 60, state.remainingSec % 60),
            style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            val color = when (state.phase) {
                TalkPhase.LISTENING -> MaterialTheme.colorScheme.primary
                TalkPhase.SPEAKING -> Color(0xFF8EC5FF)
                else -> Color(0xFF55616A)
            }
            Box(Modifier.size(160.dp).clip(CircleShape).background(color))
            Text(
                when (state.phase) {
                    TalkPhase.LISTENING -> if (state.handsFree) "Escuchando" else "Tu turno"
                    TalkPhase.THINKING -> "Pensando"
                    TalkPhase.SPEAKING -> "Hablando"
                    TalkPhase.ANALYZING -> "Buscando lo más útil para corregir"
                    else -> "Conectando"
                },
                style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center,
            )
            if (reveal) {
                Column(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) {
                    if (state.lastUser.isNotEmpty()) Text("Vos: ${state.lastUser}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (state.lastTutor.isNotEmpty()) Text("Tutor: ${state.lastTutor}", Modifier.padding(top = 8.dp))
                }
            } else {
                Label("Tocá la pantalla para ver el último turno")
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (!state.handsFree && !closing) HoldToTalk(onPress)
            TextButton(onFinish, enabled = !closing) { Text("Finalizar sesión") }
        }
    }
}

@Composable
private fun HoldToTalk(onPress: (Boolean) -> Unit) {
    var down by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(24.dp))
            .background(if (down) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    down = true
                    onPress(true)
                    try {
                        awaitRelease()
                    } finally {
                        down = false
                        onPress(false)
                    }
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (down) "Soltá para enviar" else "Mantené apretado para hablar",
            color = if (down) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
fun SummaryScreen(
    note: String?, cards: List<Card>, message: String?,
    onToggle: (Card, Boolean) -> Unit, onSay: (String) -> Unit, onDone: () -> Unit,
) = Page {
    Text("Resumen", style = MaterialTheme.typography.headlineMedium)
    Message(message)
    if (!note.isNullOrBlank()) Text(note)
    if (cards.isEmpty()) Text("No hubo nada claro para corregir en esta charla.")
    cards.forEach { card ->
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Label("Dijiste")
            Text(card.originalEn.orEmpty())
            Label(if (card.kind == "upgrade") "Más natural en B2" else "Mejor forma")
            Text(card.targetEn, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Label("Por qué")
            Text(card.explanation)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                TextButton({ onSay(card.targetEn) }) { Text("Escuchar") }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Repasar")
                    Switch(card.active, { onToggle(card, it) })
                }
            }
        }
    }
    BigButton("Listo", onDone)
}

@Composable
fun ReviewScreen(
    state: ReviewState, onStop: () -> Unit, onRetry: () -> Unit, onRate: (Rating) -> Unit,
    onHold: () -> Unit, onTalk: () -> Unit, onHome: () -> Unit,
) {
    KeepScreenOn()
    val card = state.card
    if (state.phase == ReviewPhase.FINISHED || card == null) {
        Page {
            Text("Repaso terminado", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            BigButton("Seguir con la charla", onTalk)
            TextButton(onHome) { Text("Volver al inicio") }
        }
        return
    }
    Page {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Label("${state.index + 1} de ${state.cards.size}")
            TextButton(onHome) { Text("Salir") }
        }
        Text(card.promptEs, style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        when (state.phase) {
            ReviewPhase.PROMPT -> Label("Escuchá la consigna")
            ReviewPhase.LISTENING -> {
                Text("Decilo en inglés", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onStop, Modifier.fillMaxWidth()) { Text("Ya respondí") }
            }
            ReviewPhase.EVALUATING -> Label("Evaluando")
            else -> {
                Message(state.problem)
                state.evaluation?.let {
                    Label("Dijiste")
                    Text(it.transcript.ifBlank { "(sin voz)" })
                    Text(it.feedbackEs)
                }
                Label("Referencia")
                Text(card.targetEn, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                    listOf(Rating.AGAIN to "Otra vez", Rating.GOOD to "Bien", Rating.EASY to "Fácil").forEach { (rating, label) ->
                        val modifier = Modifier.weight(1f).heightIn(min = 64.dp)
                        if (state.evaluation?.rating == rating) {
                            Button({ onRate(rating) }, modifier) { Text(label) }
                        } else {
                            OutlinedButton({ onRate(rating) }, modifier) { Text(label) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                    TextButton(onRetry) { Text("Repetir respuesta") }
                    state.countdown?.let { TextButton(onHold) { Text("Esperar ($it)") } }
                }
            }
        }
    }
}

@Composable
private fun KeepScreenOn() {
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }
}

@Composable
fun SettingsScreen(
    hasKey: Boolean, interests: String, handsFree: Boolean, message: String?,
    onSave: (String, String, Boolean) -> Unit, onExport: () -> Unit, onImport: () -> Unit,
) = Page {
    var key by remember { mutableStateOf("") }
    var topics by rememberSaveable { mutableStateOf(interests) }
    var free by rememberSaveable { mutableStateOf(handsFree) }
    var confirmImport by remember { mutableStateOf(false) }
    Text("Ajustes", style = MaterialTheme.typography.headlineMedium)
    Message(message)
    OutlinedTextField(
        key, { key = it }, Modifier.fillMaxWidth(), singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        label = { Text(if (hasKey) "API key de Gemini (guardada)" else "API key de Gemini") },
        supportingText = { Text("Se cifra en este teléfono. Usá un proyecto con facturación: en el nivel gratuito Google usa tu voz para mejorar sus productos.") },
    )
    OutlinedTextField(
        topics, { topics = it.take(1_000) }, Modifier.fillMaxWidth(), minLines = 2,
        label = { Text("Tus intereses") },
    )
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Manos libres")
            Label("Apagalo en lugares ruidosos: hablás con un botón y calificás a mano.")
        }
        Switch(free, { free = it })
    }
    BigButton("Guardar") { onSave(key, topics, free) }
    Label("Los datos están solo en este teléfono.")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onExport) { Text("Exportar backup") }
        OutlinedButton({ if (confirmImport) onImport() else confirmImport = true }) {
            Text(if (confirmImport) "¿Reemplazar todo?" else "Restaurar")
        }
    }
}
