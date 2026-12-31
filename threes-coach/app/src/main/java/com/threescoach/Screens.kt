package com.threescoach

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val numbers = NumberFormat.getIntegerInstance(Locale.forLanguageTag("es-AR"))
private fun percent(loss: Float) = "${(loss * 100).toInt()}%"
private val dates = DateTimeFormatter.ofPattern("d/M HH:mm")

@Composable
fun CoachTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(primary = Color(0xFF2F6888), onSurface = Ink, onBackground = Ink, onSurfaceVariant = Ink),
        content = content,
    )
}

/** Pradera dibujada: cielo, pasto y pinos. */
@Composable
private fun Meadow(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    Canvas(Modifier.fillMaxSize()) {
        drawRect(Brush.verticalGradient(listOf(Color(0xFF8FD0F0), Color(0xFFD8F1E8)), endY = size.height * 0.12f))
        drawRect(Color(0xFFA5CE63), Offset(0f, size.height * 0.10f), Size(size.width, size.height))
        fun pine(x: Float, y: Float, s: Float) {
            drawOval(Color(0x33405A1A), Offset(x - s * 0.5f, y - s * 0.08f), Size(s, s * 0.18f))
            for (k in 0..2) {
                val top = y - s * (1.35f - k * 0.38f)
                val half = s * (0.26f + k * 0.1f)
                drawPath(
                    Path().apply { moveTo(x, top); lineTo(x + half, top + s * 0.55f); lineTo(x - half, top + s * 0.55f); close() },
                    listOf(Color(0xFF6E9B55), Color(0xFF4C7A3A), Color(0xFF355E2C))[k],
                )
            }
        }
        val w = size.width
        pine(w * 0.12f, size.height * 0.955f, w * 0.17f)
        pine(w * 0.88f, size.height * 0.95f, w * 0.20f)
        pine(w * 0.70f, size.height * 0.985f, w * 0.13f)
    }
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, content = content,
    )
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color(0xF2FBFFE3)).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp), content = content,
)

@Composable
private fun Big(text: String, color: Color = Color(0xFF2F6888), onClick: () -> Unit) = Button(
    onClick, Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(12.dp),
    colors = ButtonDefaults.buttonColors(containerColor = color),
) { Text(text, fontWeight = FontWeight.Bold) }

@Composable
private fun Chip(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xE6FBFFE3)).clickable(onClick = onClick).padding(12.dp, 12.dp),
    style = MaterialTheme.typography.labelLarge,
)

@Composable
private fun Header(title: String, onBack: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    TextButton(onBack) { Text("← Volver", color = Ink) }
    Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
}

private val boardShape = Modifier.fillMaxWidth().aspectRatio(0.86f)

@Composable
fun PlayScreen(
    play: Play?, warning: Verdict?, warnings: Boolean, sound: Boolean,
    onMove: (Dir) -> Unit, onNew: () -> Unit, onProgress: () -> Unit, onReview: (Long) -> Unit,
    onWarnings: () -> Unit, onSound: () -> Unit,
) = Meadow {
    var confirm by remember(play?.game?.id) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Chip("Aprender", onProgress)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip(if (sound) "Sonido sí" else "Sonido no", onSound)
            Chip(if (confirm) "¿Abandonar?" else "Nueva") { if (confirm || play?.over == true) onNew() else confirm = true }
        }
    }
    if (play == null) return@Meadow
    Spacer(Modifier.height(16.dp))
    // Como en el original, el puntaje recién aparece al terminar.
    Box(Modifier.fillMaxWidth().height(64.dp), Alignment.Center) {
        if (play.over) Text(
            "RÉCORD ${numbers.format(play.highScore)}\nPUNTAJE ${numbers.format(play.game.score)}",
            Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xE6FFFFFF)).padding(16.dp, 8.dp),
            fontWeight = FontWeight.Black, textAlign = TextAlign.Center,
        )
    }
    Spacer(Modifier.height(8.dp))
    BoardView(play.board, boardShape, entry = play.entry, scores = play.over, onMove = if (play.over) null else onMove)
    Spacer(Modifier.height(16.dp))
    when {
        play.over -> Panel {
            Text("Sin movimientos", fontWeight = FontWeight.Black)
            Big("Ver mis errores") { onReview(play.game.id) }
            Big("Jugar de nuevo", Color(0xFFD85555), onNew)
        }
        warning != null -> Panel {
            Text(
                "${warning.played.arrow} te cuesta un ${percent(warning.loss)} de lo que podías sumar. Mejor ${warning.best.arrow} ${warning.best.label}.",
                fontWeight = FontWeight.Bold, color = PlayedColor,
            )
            warning.detail?.let { Text(it) }
            TextButton(onWarnings) { Text("No avisar mientras juego") }
        }
        !warnings -> Chip("Avisarme los errores graves", onWarnings)
    }
}

@Composable
fun ProgressScreen(
    data: Progress, message: String?, onBack: () -> Unit, onPractice: () -> Unit, onOpen: (Long) -> Unit, onExport: () -> Unit,
) = Meadow {
    Header("Aprender", onBack)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        message?.let { Panel { Text(it) } }
        if (data.habits.isEmpty()) {
            Panel { Text("Jugá una partida completa: acá vas a ver qué hábitos te cuestan más puntos.") }
        } else {
            val main = data.habits.first()
            Panel {
                Text("Lo primero para corregir", style = MaterialTheme.typography.labelLarge)
                Text(main.reason.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                Text(main.reason.tip)
            }
            if (data.pending > 0) Big("Practicar ${data.pending} errores tuyos", onClick = onPractice)
            Panel {
                Text("De dónde vienen tus pérdidas (últimas 10 partidas)", style = MaterialTheme.typography.labelLarge)
                data.habits.forEach { habit ->
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        Text(habit.reason.title, Modifier.weight(1f))
                        Text("${habit.share}% · ${habit.count}", fontWeight = FontWeight.Bold)
                    }
                    LinearProgressIndicator({ habit.share / 100f }, Modifier.fillMaxWidth(), color = PlayedColor, trackColor = Color(0x22000000))
                }
            }
        }
        if (data.games.isNotEmpty()) {
            Panel {
                Text("Partidas", style = MaterialTheme.typography.labelLarge)
                val scores = data.games.map { it.score }
                if (scores.size >= 10) {
                    Text("Últimas 5: ${numbers.format(scores.take(5).average().toInt())} de promedio. Las 5 anteriores: ${numbers.format(scores.subList(5, 10).average().toInt())}.")
                }
                data.games.forEach { game ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onOpen(game.id) }.padding(vertical = 10.dp),
                        Arrangement.SpaceBetween, Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("${numbers.format(game.score)} puntos", fontWeight = FontWeight.Bold)
                            Text(
                                "${dates.format(Instant.ofEpochMilli(game.startedAt).atZone(ZoneId.systemDefault()))} · ${game.moves} jugadas",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${game.precision ?: "–"}% buenas")
                            Text("${game.blunders} graves · ${game.mistakes} leves", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TextButton(onExport) { Text("Exportar registro (CSV)") }
            }
        }
    }
}

@Composable
private fun Explanation(played: Dir, best: Dir, loss: Float, severity: Severity, reason: Reason?, detail: String?) {
    when {
        severity == Severity.GOOD && played == best -> Text("${played.arrow} La mejor jugada.", color = BestColor, fontWeight = FontWeight.Bold)
        severity == Severity.GOOD -> Text("${played.arrow} Bien. ${best.arrow} era apenas mejor.", color = BestColor, fontWeight = FontWeight.Bold)
        else -> {
            Text(
                (if (severity == Severity.BLUNDER) "Error grave" else "Error leve") + ": ${percent(loss)} menos de lo que podías sumar",
                color = PlayedColor, fontWeight = FontWeight.Black,
            )
            Text("Jugaste ${played.arrow} ${played.label}. Mejor ${best.arrow} ${best.label}.")
            detail?.let { Text(it) }
            reason?.let { Text(it.tip, style = MaterialTheme.typography.bodySmall) }
        }
    }
}

@Composable
fun ReplayScreen(replay: Replay, onBack: () -> Unit, onSeek: (Int) -> Unit) = Meadow {
    val move = replay.move
    val errors = replay.moves.indices.filter { replay.moves[it].severity != Severity.GOOD }
    Header("${numbers.format(replay.game.score)} puntos", onBack)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BoardView(Rules.decode(move.board), boardShape, played = move.dir, best = move.best)
        Panel {
            Text("Jugada ${move.number} de ${replay.moves.size}", style = MaterialTheme.typography.labelLarge)
            if (move.best == null) Text("Todavía sin analizar") else Explanation(move.dir, move.best, move.loss, move.severity, move.reason, move.detail)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
            Chip("‹ Jugada") { onSeek(replay.index - 1) }
            val previous = errors.lastOrNull { it < replay.index }
            val next = errors.firstOrNull { it > replay.index }
            Chip("‹ Error") { previous?.let(onSeek) }
            Chip("Error ›") { next?.let(onSeek) }
            Chip("Jugada ›") { onSeek(replay.index + 1) }
        }
        if (replay.moves.size > 1) Slider(replay.index.toFloat(), { onSeek(it.toInt()) }, valueRange = 0f..(replay.moves.size - 1).toFloat())
    }
}

@Composable
fun PracticeScreen(practice: Practice, onBack: () -> Unit, onAnswer: (Dir) -> Unit, onNext: () -> Unit) = Meadow {
    val move = practice.move
    Header("Practicar", onBack)
    if (move == null) {
        Panel {
            Text("Listo", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
            Text("Las posiciones que no resolviste vuelven a aparecer la próxima vez.")
            Big("Volver", onClick = onBack)
        }
        return@Meadow
    }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        val verdict = practice.verdict
        val board = remember(move.id) { Rules.decode(move.board) }
        BoardView(
            board, boardShape, played = verdict?.played, best = verdict?.best,
            onMove = if (verdict == null) onAnswer else null,
        )
        Panel {
            Text("${practice.index + 1} de ${practice.moves.size}", style = MaterialTheme.typography.labelLarge)
            if (verdict == null) {
                Text("Acá te equivocaste. ¿Hacia dónde deslizás ahora?", fontWeight = FontWeight.Bold)
            } else {
                Explanation(verdict.played, verdict.best, verdict.loss, verdict.severity, verdict.reason, verdict.detail)
                Big("Siguiente", onClick = onNext)
            }
        }
    }
}
