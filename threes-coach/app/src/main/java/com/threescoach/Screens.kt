package com.threescoach

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** Pantalla de lectura sobre la pradera. */
@Composable
private fun Meadow(content: @Composable ColumnScope.() -> Unit) = Box(Modifier.fillMaxSize()) {
    Scene(top = 8)
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, content = content,
    )
}

private enum class Icon { MUSIC, SOUND, LEARN, RESTART, UNDO }

/** Botón redondo gris del original. `on` = false lo dibuja tachado. */
@Composable
private fun RoundButton(icon: Icon, description: String, on: Boolean = true, onClick: () -> Unit) = Canvas(
    Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = description, onClick = onClick)
        .semantics { contentDescription = description }.padding(5.dp),
) {
    val r = size.minDimension / 2
    drawCircle(Color(0xFF5F5F5F), r, center + Offset(0f, r * 0.09f))
    drawCircle(Color(0xFF808080), r * 0.97f)
    val u = r / 10
    fun at(x: Float, y: Float) = center + Offset(x * u, y * u)
    fun line(x1: Float, y1: Float, x2: Float, y2: Float, w: Float = 1.5f) = drawLine(Color.White, at(x1, y1), at(x2, y2), w * u, StrokeCap.Round)
    when (icon) {
        Icon.MUSIC -> {
            drawCircle(Color.White, 1.9f * u, at(-3.4f, 3.6f))
            drawCircle(Color.White, 1.9f * u, at(if (on) 2.8f else 1.2f, 2.4f))
            line(-2.2f, 3.2f, -2.2f, -4f); line(-2.2f, -4f, 4f, -5f, 2.2f)
            line(4f, 2.2f.takeIf { on } ?: -1f, 4f, -5f)
        }
        Icon.SOUND -> {
            drawPath(
                Path().apply {
                    listOf(-5f to -1.8f, -2.8f to -1.8f, 0.4f to -4.8f, 0.4f to 4.8f, -2.8f to 1.8f, -5f to 1.8f)
                        .forEachIndexed { i, (x, y) -> at(x, y).let { if (i == 0) moveTo(it.x, it.y) else lineTo(it.x, it.y) } }
                    close()
                },
                Color.White,
            )
            if (on) for (q in listOf(2.6f, 4.8f)) drawArc(Color.White, -45f, 90f, false, at(-q + 0.6f, -q), Size(2 * q * u, 2 * q * u), style = Stroke(1.2f * u, cap = StrokeCap.Round))
        }
        Icon.LEARN -> { line(-4.5f, 4.5f, -4.5f, 1f, 2.2f); line(-1.4f, 4.5f, -1.4f, -1.4f, 2.2f); line(1.7f, 4.5f, 1.7f, 0.2f, 2.2f); line(4.8f, 4.5f, 4.8f, -4.6f, 2.2f) }
        Icon.UNDO -> {
            drawArc(Color.White, -90f, 180f, false, at(-3.2f, -3f), Size(7.6f * u, 7.4f * u), style = Stroke(1.7f * u, cap = StrokeCap.Round))
            line(-4.6f, -3f, 0.6f, -3f); line(-3f, 4.4f, 0.6f, 4.4f)
            line(-4.6f, -3f, -2f, -5.6f); line(-4.6f, -3f, -2f, -0.4f)
        }
        Icon.RESTART -> {
            drawArc(Color.White, -40f, 290f, false, at(-4.4f, -4.4f), Size(8.8f * u, 8.8f * u), style = Stroke(1.6f * u, cap = StrokeCap.Round))
            line(3.6f, -2.8f, 4.4f, -6f); line(3.6f, -2.8f, 0.6f, -3.4f)
        }
    }
    if (!on) { line(2.8f, 1.6f, 6f, 4.8f, 1.3f); line(6f, 1.6f, 2.8f, 4.8f, 1.3f) }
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
) { Text(text, fontFamily = Dosis, fontSize = 21.sp) }

@Composable
private fun Chip(text: String, onClick: () -> Unit) = Text(
    text,
    Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xE6FBFFE3)).clickable(onClick = onClick).padding(12.dp, 12.dp),
    style = MaterialTheme.typography.labelLarge,
)

@Composable
private fun Header(title: String, onBack: () -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    TextButton(onBack) { Text("← Volver", color = Ink) }
    Text(title, fontFamily = Dosis, fontSize = 26.sp)
}

/** Duración del cierre de la partida, en milisegundos. */
private const val END_MS = 3000f

/** Tablero más chico, para que la explicación entre en la misma pantalla. */
private val smallBoard = Modifier.fillMaxWidth(0.8f)

@Composable
fun PlayScreen(
    play: Play?, warning: Verdict?, warnings: Boolean, music: Boolean, sound: Boolean,
    onMove: (Dir) -> Unit, onUndo: () -> Unit, onNew: () -> Unit, onProgress: () -> Unit, onReview: (Long) -> Unit,
    onDismiss: () -> Unit, onWarnings: () -> Unit, onMusic: () -> Unit, onSound: () -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
    var confirm by remember(play?.game?.id) { mutableStateOf(false) }
    val boardWidth = minOf(maxWidth * 0.905f, maxHeight * 0.56f * BOARD_RATIO)
    val boardTop = maxHeight * 0.19f
    Scene(top = play?.board?.max() ?: 0)

    Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 4.dp), Arrangement.SpaceBetween) {
        Column {
            Row {
                RoundButton(Icon.LEARN, "Aprender", onClick = onProgress)
                if (play != null && play.game.moves > 0) RoundButton(Icon.UNDO, "Deshacer jugada", onClick = onUndo)
            }
            RoundButton(Icon.RESTART, "Partida nueva") { if (play?.over == true) onNew() else confirm = true }
        }
        Column {
            RoundButton(Icon.MUSIC, if (music) "Apagar música" else "Encender música", music, onMusic)
            RoundButton(Icon.SOUND, if (sound) "Apagar sonido" else "Encender sonido", sound, onSound)
        }
    }
    if (play == null) return@BoxWithConstraints
    // Cierre como en el original: aviso, cartas grises, puntaje que cuenta y recién después los botones.
    val end = remember(play.game.id) { Animatable(0f) }
    LaunchedEffect(play.over) { if (!play.over) end.snapTo(0f) else end.animateTo(END_MS, tween(END_MS.toInt(), easing = LinearEasing)) }
    val graded = play.over && end.value > 900
    if (play.over) {
        val counted = (play.game.score * ((end.value - 900) / 900).coerceIn(0f, 1f)).toInt()
        Box(Modifier.align(Alignment.TopCenter).height(boardTop).padding(bottom = 12.dp), Alignment.BottomCenter) {
            Column(
                Modifier.background(Color(0xE6FFFFFF), RoundedCornerShape(5.dp)).padding(horizontal = 28.dp, vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("RÉCORD - ${numbers.format(play.highScore)}", fontFamily = Dosis, fontSize = 19.sp)
                Text("PUNTAJE - ${numbers.format(counted)}", fontFamily = Dosis, fontSize = 19.sp)
            }
        }
    }
    Column(Modifier.align(Alignment.TopCenter).padding(top = boardTop), horizontalAlignment = Alignment.CenterHorizontally) {
        BoardView(play.board, Modifier.width(boardWidth), step = play.step, scores = graded, onMove = if (play.over) null else onMove)
        Column(
            Modifier.width(boardWidth).padding(top = 10.dp).verticalScroll(rememberScrollState()).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            when {
                play.over -> Text(
                    "SIN MOVIMIENTOS",
                    Modifier.padding(top = 24.dp).background(Color.White, RoundedCornerShape(10.dp)).padding(horizontal = 18.dp, vertical = 8.dp),
                    fontFamily = Dosis, fontSize = 20.sp,
                )
                confirm -> Panel {
                    Text(if (play.pending) "¿Dejar esta y volver a la partida que tenías empezada?" else "¿Abandonar esta partida? Queda guardada en el registro.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onNew) { Text(if (play.pending) "Volver a mi partida" else "Empezar otra") }
                        TextButton({ confirm = false }) { Text("Seguir jugando") }
                    }
                }
                !warnings -> Chip("Avisarme los errores graves", onWarnings)
            }
        }
    }
    val shade = ((end.value - 2600) / (END_MS - 2600)).coerceIn(0f, 1f)
    if (play.over && shade > 0) {
        Column(
            Modifier.fillMaxSize().graphicsLayer { alpha = shade }.background(Color(0xBF10160A)).pointerInput(Unit) {}.padding(horizontal = 48.dp),
            Arrangement.spacedBy(14.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
        ) {
            Text("PUNTAJE - ${numbers.format(play.game.score)}", color = Color.White, fontFamily = Dosis, fontSize = 34.sp)
            play.game.origin?.let { Text("La primera vez: ${numbers.format(it.score)}", color = Color.White, fontFamily = Dosis, fontSize = 22.sp) }
            Big("Ver mis errores") { onReview(play.game.id) }
            Big(if (play.pending) "Volver a mi partida" else "Jugar de nuevo", Color(0xFFE95570), onNew)
            Big("Deshacer última jugada", Color(0xFF5F6B52), onUndo)
        }
    }
    if (warning != null && play.step != null) {
        // Espera a que termine la animación, para que se vea entrar la carta.
        val shown = remember(warning) { Animatable(0f) }
        LaunchedEffect(shown) { shown.animateTo(1f, tween(200, delayMillis = 450)) }
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }.background(Color(0x99304012)).pointerInput(Unit) { detectSwipes {} }
                .safeDrawingPadding().padding(horizontal = 12.dp),
            Alignment.Center,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Panel {
                    Text("Esa jugada te costó", color = PlayedColor, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                    BeforeAfter(play.step.before, play.step.dir, play.board, play.step.cell)
                    Text("Convenía ${warning.best.arrow} ${warning.best.label}.", color = BestColor, fontWeight = FontWeight.Bold)
                    warning.detail?.let { Text(it) }
                    Big("Deshacer y probar otra", onClick = onUndo)
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                        TextButton(onDismiss) { Text("Seguir así") }
                        TextButton(onWarnings) { Text("No avisarme más") }
                    }
                }
            }
        }
    }
}

/** Una jugada contada en dos tableros: cómo estaba y cómo quedó, con la carta que entró marcada. */
@Composable
private fun BeforeAfter(before: IntArray, dir: Dir, after: IntArray, cell: Int) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Row(Modifier.fillMaxWidth().background(Color(0xFF9CC75A), RoundedCornerShape(12.dp)).padding(8.dp), Arrangement.spacedBy(12.dp)) {
        for ((title, board) in listOf("Antes" to before, "Después" to after)) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, fontFamily = Dosis, fontSize = 18.sp)
                BoardView(board, Modifier.fillMaxWidth(), entered = if (board === after) cell else null)
            }
        }
    }
    Text("Deslizaste ${dir.arrow} ${dir.label}.", fontWeight = FontWeight.Bold)
    EnteredLegend("Entró un ${Rules.face(after[cell])} ${dir.entrySide}.")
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
            data.blindSpot?.let {
                Panel {
                    Text("La dirección que no estás viendo", style = MaterialTheme.typography.labelLarge)
                    Text("${it.dir.arrow} ${it.dir.label}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                    Text("Era la mejor en ${it.errors} de tus ${it.total} errores, y la usás en el ${it.usage}% de tus jugadas. Antes de deslizar, probala mentalmente.")
                }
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
                val scores = data.games.filter { it.origin == null }.map { it.score }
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
                                "${dates.format(Instant.ofEpochMilli(game.startedAt).atZone(ZoneId.systemDefault()))} · ${game.moves} jugadas" + (game.origin?.let { " · retomada" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("${game.precision ?: "–"}% buenas")
                            Text("${game.blunders} graves · ${game.mistakes} leves" + if (game.undone > 0) " · ${game.undone} deshechas" else "", style = MaterialTheme.typography.bodySmall)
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
private fun EnteredLegend(text: String = "Última ficha que entró") = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Canvas(Modifier.size(14.dp, 18.dp)) {
        drawRoundRect(Ink, cornerRadius = CornerRadius(4.dp.toPx()), style = Stroke(4.dp.toPx()))
        drawRoundRect(EnteredColor, cornerRadius = CornerRadius(4.dp.toPx()), style = Stroke(2.5.dp.toPx()))
    }
    Text(text)
}

@Composable
fun ReplayScreen(replay: Replay, onBack: () -> Unit, onSeek: (Int) -> Unit, onPlayFrom: () -> Unit) = Meadow {
    val move = replay.move
    val errors = replay.moves.indices.filter { replay.moves[it].severity != Severity.GOOD }
    Header("${numbers.format(replay.game.score)} puntos", onBack)
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Panel {
            Text("Jugada ${move.number} de ${replay.moves.size}", style = MaterialTheme.typography.labelLarge)
            val before = remember(move.id) { Rules.decode(move.board) }
            val after = remember(move.id) { Rules.slide(before, move.dir).board.also { it[move.cell] = move.card } }
            BeforeAfter(before, move.dir, after, move.cell)
            when {
                move.best == null -> Text("Todavía sin analizar")
                move.severity == Severity.GOOD -> Text("Bien jugada.", color = BestColor, fontWeight = FontWeight.Bold)
                else -> {
                    Text(
                        "${if (move.severity == Severity.BLUNDER) "Error grave" else "Error leve"}. Convenía ${move.best.arrow} ${move.best.label}.",
                        color = PlayedColor, fontWeight = FontWeight.Black,
                    )
                    move.detail?.let { Text(it) }
                }
            }
            Big("Jugar desde acá", onClick = onPlayFrom)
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
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val verdict = practice.verdict
        val board = remember(move.id) { Rules.decode(move.board) }
        BoardView(
            board, smallBoard, played = verdict?.played, best = verdict?.best, entered = practice.entered[move.id],
            onMove = if (verdict == null) onAnswer else null,
        )
        Panel {
            Text("${practice.index + 1} de ${practice.moves.size}", style = MaterialTheme.typography.labelLarge)
            if (move.id in practice.entered) EnteredLegend()
            if (verdict == null) {
                Text("Acá te equivocaste. ¿Hacia dónde deslizás ahora?", fontWeight = FontWeight.Bold)
            } else {
                Explanation(verdict.played, verdict.best, verdict.loss, verdict.severity, verdict.reason, verdict.detail)
                Big("Siguiente", onClick = onNext)
            }
        }
    }
}
