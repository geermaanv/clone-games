package com.threescoach

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

val Ink = Color(0xFF3B4A14)
val PlayedColor = Color(0xFFE4572E)
val BestColor = Color(0xFF1E8E5A)

private data class CardColors(val face: Color, val edge: Color, val text: Color)

private fun colors(rank: Int, faded: Boolean) = when {
    faded && rank < 3 -> CardColors(Color(0xFF8C8C8C), Color(0xFF6B6B6B), Color.White)
    rank == 1 -> CardColors(Color(0xFF468FB5), Color(0xFF2F6888), Color.White)
    rank == 2 -> CardColors(Color(0xFFF76B6B), Color(0xFFC24A4A), Color.White)
    else -> CardColors(Color(0xFFFBFFE3), Color(0xFFC3CBA0), Ink)
}

/**
 * Tablero 4×4. Con `onMove` se puede arrastrar y las cartas siguen al dedo antes de soltar.
 * `played` y `best` dibujan flechas de comparación; `scores` muestra los puntos de cada carta.
 */
@Composable
fun BoardView(
    board: IntArray,
    modifier: Modifier = Modifier,
    entry: Entry? = null,
    scores: Boolean = false,
    played: Dir? = null,
    best: Dir? = null,
    onMove: ((Dir) -> Unit)? = null,
) {
    val density = LocalDensity.current
    var dir by remember(board) { mutableStateOf<Dir?>(null) }
    var fraction by remember(board) { mutableFloatStateOf(0f) }
    val moving = remember(board, dir) { dir?.let { Rules.slide(board, it).moving }.orEmpty() }
    val entering = remember { Animatable(1f) }
    val commit by rememberUpdatedState(onMove)
    LaunchedEffect(entry?.serial) {
        if (entry != null) {
            entering.snapTo(0f)
            entering.animateTo(1f, tween(150))
        }
    }

    BoxWithConstraints(
        modifier.clip(RoundedCornerShape(16.dp)).background(Color(0x55FFFFFF)).padding(8.dp)
            .semantics { contentDescription = "Tablero: " + board.joinToString(" ") { Rules.face(it).toString() } },
    ) {
        val gap = 8.dp
        val w = (maxWidth - gap * 3) / 4
        val h = (maxHeight - gap * 3) / 4
        val stepX = with(density) { (w + gap).toPx() }
        val stepY = with(density) { (h + gap).toPx() }

        for (i in 0 until 16) {
            Box(Modifier.offset((w + gap) * (i % 4), (h + gap) * (i / 4)).size(w, h).clip(RoundedCornerShape(9.dp)).background(Color(0xFF9CC47B)))
        }
        for (i in 0 until 16) {
            val rank = board[i]
            if (rank == 0) continue
            var x = i % 4 * stepX
            var y = i / 4 * stepY
            dir?.let { d ->
                if (i in moving) { x += d.dx * fraction * stepX; y += d.dy * fraction * stepY }
            }
            if (entry != null && entry.cell == i && entering.value < 1f) {
                x -= entry.dir.dx * (1 - entering.value) * stepX
                y -= entry.dir.dy * (1 - entering.value) * stepY
            }
            val c = colors(rank, scores)
            val label = Rules.face(rank).toString()
            Box(
                Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(w, h)
                    .clip(RoundedCornerShape(9.dp)).background(c.edge).padding(bottom = h * 0.09f)
                    .clip(RoundedCornerShape(9.dp)).background(c.face),
                contentAlignment = Alignment.Center,
            ) {
                val size = with(density) { (w * when (label.length) { 1 -> 0.6f; 2 -> 0.52f; 3 -> 0.4f; else -> 0.3f }).toSp() }
                Text(label, color = c.text, fontSize = size, fontWeight = FontWeight.Black)
                if (scores && rank >= 3) {
                    Text(
                        "+${Rules.points(rank)}", Modifier.align(Alignment.TopCenter), color = Color(0xFFB7791F),
                        fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        if (played != null || best != null) {
            Canvas(Modifier.fillMaxSize()) {
                fun arrow(d: Dir, color: Color, shift: Float) {
                    val side = Offset(abs(d.dy) * shift, abs(d.dx) * shift)
                    val reach = size.minDimension * 0.30f
                    val vector = Offset(d.dx * reach, d.dy * reach)
                    val from = center + side - vector
                    val to = center + side + vector
                    val head = size.minDimension * 0.09f
                    val back = Offset(d.dx * head, d.dy * head)
                    val across = Offset(d.dy * head, d.dx * head)
                    for ((ink, width) in listOf(Color.White to 26f, color to 16f)) {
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
        }

        if (onMove != null) {
            Box(
                Modifier.fillMaxSize().pointerInput(board) {
                    var total = Offset.Zero
                    fun reset() { dir = null; fraction = 0f }
                    detectDragGestures(
                        onDragStart = { total = Offset.Zero; reset() },
                        onDragCancel = { reset() },
                        onDragEnd = {
                            val d = dir
                            val far = fraction >= 0.3f
                            reset()
                            if (d != null && far) commit?.invoke(d)
                        },
                    ) { change, amount ->
                        change.consume()
                        total += amount
                        // El eje queda fijo en cuanto el dedo se decide; el sentido puede invertirse.
                        val horizontal = dir?.let { it.dx != 0 } ?: (abs(total.x) >= abs(total.y))
                        if (dir == null && total.getDistance() < viewConfiguration.touchSlop) return@detectDragGestures
                        dir = when {
                            horizontal -> if (total.x >= 0) Dir.RIGHT else Dir.LEFT
                            else -> if (total.y >= 0) Dir.DOWN else Dir.UP
                        }
                        val progress = if (horizontal) abs(total.x) / stepX else abs(total.y) / stepY
                        fraction = progress.coerceAtMost(1f)
                    }
                },
            )
        }
    }
}
