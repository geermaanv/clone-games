package com.threescoach

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.min

val Dosis = FontFamily(Font(R.font.dosis_extrabold, FontWeight.ExtraBold))
val Ink = Color(0xFF4F5D0F)
val PlayedColor = Color(0xFFD9432F)
val BestColor = Color(0xFF1E7F4F)
val EnteredColor = Color(0xFFFFC21A)

/** Proporción del tablero del juego original. */
const val BOARD_RATIO = 521f / 697f

// Tiempos medidos en el video. En una unión, la carta de adelante se aplasta mientras viaja, la otra llega encima
// y se desvanece, y después se abre la nueva.
private const val SQUASH_MS = 80f
private const val SLIDE_MS = 160f
private const val FADE_MS = 240f
private const val OPEN_MS = 290f
private const val ENTER_MS = 330f
private const val TOTAL_MS = 390f

private class CardColors(val face: Color, val edge: Color, val text: Color)

private val blue = CardColors(Color(0xFF5293B1), Color(0xFF2E5B73), Color.White)
private val red = CardColors(Color(0xFFEB586B), Color(0xFF96394A), Color.White)
private val cream = CardColors(Color(0xFFF7FFDB), Color(0xFF969984), Ink)
private val gray = CardColors(Color(0xFF808080), Color(0xFF4A4B49), Color.White)
private val pale = CardColors(Color(0xFFE8E6E7), Color(0xFF7F7F7F), Ink)

/**
 * Tablero 4×4. Con `onMove` acepta deslizamientos y anima `step`. `played` y `best` dibujan flechas de comparación;
 * `entered` es la casilla de la última carta que entró, para resaltarla; `scores` muestra los puntos de cada carta, como al terminar la partida.
 */
@Composable
fun BoardView(
    board: IntArray,
    modifier: Modifier = Modifier,
    step: Step? = null,
    scores: Boolean = false,
    played: Dir? = null,
    best: Dir? = null,
    entered: Int? = null,
    onMove: ((Dir) -> Unit)? = null,
) {
    val measurer = rememberTextMeasurer(64)
    // Lo que ya estaba al abrir la pantalla no se anima.
    val first = remember { step?.serial }
    val clock = remember(step?.serial) { Animatable(if (step?.serial == first) TOTAL_MS else 0f) }
    LaunchedEffect(clock) { clock.animateTo(TOTAL_MS, tween(TOTAL_MS.toInt(), easing = LinearEasing)) }
    val slide = remember(step?.serial) { step?.let { Rules.slide(it.before, it.dir) } }
    val commit by rememberUpdatedState(onMove)

    Canvas(
        modifier.aspectRatio(BOARD_RATIO)
            .semantics { contentDescription = "Tablero: " + board.joinToString(" ") { Rules.face(it).toString() } }
            .then(if (onMove == null) Modifier else Modifier.pointerInput(Unit) { detectSwipes { commit?.invoke(it) } }),
    ) {
        val unit = size.width / 521f
        val card = Size(104 * unit, 155 * unit)
        fun corner(cell: Int) = Offset((21 + cell % 4 * 125) * unit, (15 + cell / 4 * 170.3f) * unit)

        drawRoundRect(Color(0x52FFFFFF), cornerRadius = CornerRadius(20 * unit))
        for (i in 0 until 16) drawRoundRect(Color(0x384B7A1E), corner(i), card, CornerRadius(15 * unit))

        val ms = clock.value
        val moving = step != null && slide != null && ms < TOTAL_MS
        fun flat(rank: Int, at: Offset, height: Float) =
            scale(1f, height.coerceAtLeast(0.03f), at + Offset(card.width / 2, card.height / 2)) {
                // Como en el original, las de una cifra pierden el número al aplastarse.
                drawCard(measurer, rank, at, card, unit, blank = Rules.face(rank) < 10)
            }
        if (step != null && slide != null && moving && ms < SLIDE_MS) {
            val t = FastOutSlowInEasing.transform(ms / SLIDE_MS)
            // Desde la pared: la primera que llega a una casilla con unión es la que se aplasta, debajo de la otra.
            val order = Rules.cells[step.dir.ordinal].flatMap { it.asList() }.filter { slide.target[it] >= 0 }
            val front = order.filter { slide.target[it] in slide.merges }.distinctBy { slide.target[it] }.toSet()
            for (i in front + order) {
                val at = corner(i) + (corner(slide.target[i]) - corner(i)) * t
                if (i !in front) drawCard(measurer, step.before[i], at, card, unit)
                else if (ms < SQUASH_MS) flat(step.before[i], at, 1 - ms / SQUASH_MS)
            }
        } else {
            for (i in 0 until 16) {
                if (board[i] == 0 || moving && i == step!!.cell) continue
                if (moving && i in slide!!.merges) {
                    val last = Rules.cells[step!!.dir.ordinal].flatMap { it.asList() }.last { slide.target[it] == i }
                    if (ms < FADE_MS) drawCard(measurer, step.before[last], corner(i), card, unit, alpha = 1 - (ms - SLIDE_MS) / (FADE_MS - SLIDE_MS))
                    if (ms > OPEN_MS) flat(board[i], corner(i), (ms - OPEN_MS) / (TOTAL_MS - OPEN_MS))
                } else {
                    drawCard(measurer, board[i], corner(i), card, unit, scores)
                }
            }
        }
        if (moving) {
            val t = (ms / ENTER_MS).coerceAtMost(1f)
            val shift = (1 - FastOutSlowInEasing.transform(t)) * 0.45f
            val from = Offset(-step!!.dir.dx * shift * 125 * unit, -step.dir.dy * shift * 170 * unit)
            drawCard(measurer, board[step.cell], corner(step.cell) + from, card, unit, alpha = t)
        }
        if (entered != null && !moving) {
            val gap = 5 * unit
            val frame = Size(card.width + 2 * gap, card.height + 2 * gap)
            for ((ink, width) in listOf(Ink to 14 * unit, EnteredColor to 9 * unit)) {
                drawRoundRect(ink, corner(entered) - Offset(gap, gap), frame, CornerRadius(20 * unit), Stroke(width))
            }
        }
        if (played != null || best != null) arrows(played, best)
    }
}

private fun DrawScope.drawCard(
    measurer: TextMeasurer, rank: Int, at: Offset, card: Size, unit: Float,
    scores: Boolean = false, blank: Boolean = false, alpha: Float = 1f,
) {
    val c = when {
        scores -> if (rank < 3) gray else pale
        rank == 1 -> blue
        rank == 2 -> red
        else -> cream
    }
    val radius = CornerRadius(15 * unit)
    drawRoundRect(c.edge, at, card, radius, alpha = alpha)
    drawRoundRect(c.face, at, Size(card.width, card.height - 10 * unit), radius, alpha = alpha)
    if (blank) return
    val label = Rules.face(rank).toString()
    val fontSize = floatArrayOf(96f, 78f, 60f, 46f)[label.length - 1] * unit
    val text = measurer.measure(label, TextStyle(fontFamily = Dosis, fontWeight = FontWeight.ExtraBold, fontSize = fontSize.toSp()), maxLines = 1, softWrap = false)
    val y = at.y + (card.height - 10 * unit - text.size.height) / 2
    drawText(text, c.text, Offset(at.x + (card.width - text.size.width) / 2, y), alpha)
    if (scores && rank >= 3) {
        val plus = measurer.measure("+${Rules.points(rank)}", TextStyle(fontFamily = Dosis, fontWeight = FontWeight.ExtraBold, fontSize = (30 * unit).toSp()))
        val corner = Offset(at.x + (card.width - plus.size.width) / 2, at.y - 12 * unit)
        drawText(plus, Color(0xFF6B4A00), corner, drawStyle = Stroke(5 * unit))
        drawText(plus, Color(0xFFFFD21F), corner, drawStyle = Fill)
    }
}

private fun DrawScope.arrows(played: Dir?, best: Dir?) {
    fun arrow(d: Dir, color: Color, shift: Float) {
        val side = Offset(abs(d.dy) * shift, abs(d.dx) * shift)
        val reach = size.minDimension * 0.30f
        val vector = Offset(d.dx * reach, d.dy * reach)
        val from = center + side - vector
        val to = center + side + vector
        val head = size.minDimension * 0.10f
        val back = Offset(d.dx * head, d.dy * head)
        val across = Offset(d.dy * head, d.dx * head)
        for ((ink, width) in listOf(Color.White to 13.dp.toPx(), color to 8.dp.toPx())) {
            drawLine(ink, from, to, width, StrokeCap.Round)
            drawLine(ink, to, to - back + across, width, StrokeCap.Round)
            drawLine(ink, to, to - back - across, width, StrokeCap.Round)
        }
    }
    val parallel = played != null && best != null && played != best && abs(played.dx) == abs(best.dx)
    val shift = if (parallel) size.minDimension * 0.13f else 0f
    if (played != null && played != best) arrow(played, PlayedColor, -shift)
    if (best != null) arrow(best, BestColor, shift)
}

/** Avisa una vez por gesto, en cuanto el dedo se decidió por una dirección. */
suspend fun androidx.compose.ui.input.pointer.PointerInputScope.detectSwipes(onSwipe: (Dir) -> Unit) {
    var total = Offset.Zero
    var done = false
    detectDragGestures(onDragStart = { total = Offset.Zero; done = false }) { change, amount ->
        change.consume()
        total += amount
        val x = abs(total.x)
        val y = abs(total.y)
        if (done || maxOf(x, y) < 22.dp.toPx() || min(x, y) > maxOf(x, y) * 0.8f) return@detectDragGestures
        done = true
        onSwipe(if (x > y) (if (total.x > 0) Dir.RIGHT else Dir.LEFT) else if (total.y > 0) Dir.DOWN else Dir.UP)
    }
}
