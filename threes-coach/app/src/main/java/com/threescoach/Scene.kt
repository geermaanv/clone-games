package com.threescoach

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Medidas de referencia de la escena; se escala al ancho y se apoya en el borde inferior. */
private const val W = 576f
private const val H = 1296f

/** La pradera se puebla con la carta más alta del tablero, como en el original: de 3 (pino) a 96 (piedra). */
@Composable
fun Scene(top: Int) {
    val grown = (3..8).map { rank ->
        animateFloatAsState(if (top >= rank) 1f else 0f, spring(dampingRatio = 0.6f, stiffness = 200f), label = "adorno").value
    }
    Canvas(Modifier.fillMaxSize()) {
        val horizon = size.height * 0.097f
        drawRect(Color(0xFF78CBEB), size = Size(size.width, horizon))
        drawRect(
            Brush.verticalGradient(0f to Color(0xFFC1E67A), 0.68f to Color(0xFF9DCF60), 1f to Color(0xFF86C04E), startY = horizon, endY = size.height),
            Offset(0f, horizon), Size(size.width, size.height - horizon),
        )
        scene {
            // Matas de pasto cerca del horizonte, medidas desde arriba, y sobre el campo.
            val rise = H - size.height / (size.width / W) + horizon / (size.width / W)
            for ((x, y, s) in listOf(Triple(50f, 42f, 2.1f), Triple(170f, 25f, 1f), Triple(320f, 14f, 1f), Triple(467f, 14f, 1f), Triple(555f, 180f, 1.6f), Triple(12f, 300f, 1f))) grass(x, rise + y, s)
            for ((x, y, s) in listOf(Triple(430f, 740f, 1.9f), Triple(335f, 920f, 1.2f), Triple(140f, 1286f, .8f), Triple(420f, 1284f, .8f), Triple(50f, 1020f, 1.2f))) grass(x, y, s)

            leafy()
            grow(grown[2], 528f, 1240f) { umbrella() }
            grow(grown[4], 196f, 1205f) { bush() }
            grow(grown[0], 281f, 1240f) { pine() }
            grow(grown[1], 108f, 1240f) { mushroom() }
            grow(grown[3], 280f, 1244f) { rabbit() }
            grow(grown[5], 497f, 1248f) { stone() }
        }
    }
    Butterfly()
}

@Composable
private fun Butterfly() {
    val clock = rememberInfiniteTransition(label = "mariposa")
    val turn by clock.animateFloat(0f, 1f, infiniteRepeatable(tween(16_000, easing = LinearEasing)), label = "vuelo")
    Canvas(Modifier.fillMaxSize()) {
        scene {
            val a = turn * 2 * PI
            val x = 185f + 95f * sin(a).toFloat()
            val y = 1110f + 30f * sin(3 * a).toFloat()
            shadow(x, 1238f, 26f)
            val flap = 0.25f + 0.75f * abs(cos(a * 40)).toFloat()
            for (side in listOf(-1f, 1f)) {
                shape(Color(0xFF35B6DE), x, y, x + side * 6 * flap, y - 16, x + side * 20 * flap, y - 15, x + side * 17 * flap, y - 1, x + side * 10 * flap, y + 9)
                shape(Color(0xFF1D90BC), x, y, x + side * 12 * flap, y + 1, x + side * 9 * flap, y + 9)
            }
        }
    }
}

private fun DrawScope.scene(draw: DrawScope.() -> Unit) {
    val k = size.width / W
    withTransform({ translate(0f, size.height - H * k); scale(k, k, Offset.Zero) }, draw)
}

private fun DrawScope.grow(amount: Float, x: Float, y: Float, draw: DrawScope.() -> Unit) {
    if (amount > 0.01f) scale(amount, amount, Offset(x, y), draw)
}

private fun DrawScope.shadow(x: Float, y: Float, half: Float) =
    drawOval(Color(0x4D2F4A12), Offset(x - half, y - half * 0.13f), Size(half * 2, half * 0.26f))

private fun DrawScope.shape(color: Color, vararg p: Float) = drawPath(
    Path().apply {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        close()
    },
    color,
)

private fun DrawScope.grass(x: Float, y: Float, s: Float) {
    for ((dx, h) in listOf(-14f to 11f, -8f to 17f, -1f to 22f, 6f to 16f, 13f to 12f)) {
        shape(Color(0x7F5E9030), x + dx * 0.6f * s - 2.5f * s, y, x + dx * 1.25f * s, y - h * s, x + dx * 0.6f * s + 2.5f * s, y)
    }
}

/** Copa en capas, con el borde inferior dentado. */
private fun DrawScope.canopy(x: Float, top: Float, half: Float, height: Float, color: Color, teeth: Int) {
    val base = top + height
    drawPath(
        Path().apply {
            moveTo(x - half, base)
            cubicTo(x - half * 0.75f, base - height * 0.7f, x - half * 0.4f, top, x, top)
            cubicTo(x + half * 0.4f, top, x + half * 0.75f, base - height * 0.7f, x + half, base)
            val w = 2 * half / teeth
            for (i in 0 until teeth) {
                lineTo(x + half - w * (i + 0.55f), base + 13f + (i % 3) * 4f)
                lineTo(x + half - w * (i + 1), base - 3f + (i % 2) * 4f)
            }
            close()
        },
        color,
    )
}

private fun DrawScope.trunk(x: Float, top: Float, base: Float, half: Float) {
    shape(Color(0xFF6B4431), x - half, top, x + half, top, x + half * 1.3f, base, x - half * 1.3f, base)
    shape(Color(0xFF4F3022), x, top, x + half, top, x + half * 1.3f, base, x, base)
}

private fun DrawScope.leafy() {
    shadow(72f, 1240f, 62f)
    trunk(73f, 1090f, 1240f, 7f)
    canopy(66f, 1040f, 92f, 92f, Color(0xFF2C4A24), 11)
    canopy(70f, 1018f, 80f, 74f, Color(0xFF3C6530), 9)
    canopy(80f, 1000f, 66f, 52f, Color(0xFF527F41), 7)
    canopy(100f, 997f, 42f, 28f, Color(0xFF6B9455), 5)
}

private fun DrawScope.pine() {
    shadow(281f, 1238f, 68f)
    trunk(281f, 1185f, 1238f, 8f)
    listOf(
        Triple(1100f, 76f, Color(0xFF273F24)), Triple(1068f, 66f, Color(0xFF304D2A)), Triple(1034f, 52f, Color(0xFF45703A)), Triple(1002f, 35f, Color(0xFF668F55)),
    ).forEach { (top, half, color) ->
        val base = top + half * 1.25f
        shape(
            color, 281f, top, 281f + half * 0.55f, top + (base - top) * 0.62f, 281f + half, base,
            281f + half * 0.6f, base + 3, 281f + half * 0.45f, base + 12, 281f + half * 0.15f, base + 5, 281f, base + 13,
            281f - half * 0.2f, base + 5, 281f - half * 0.5f, base + 12, 281f - half * 0.62f, base + 3, 281f - half, base, 281f - half * 0.55f, top + (base - top) * 0.62f,
        )
    }
}

private fun DrawScope.umbrella() {
    shadow(530f, 1238f, 58f)
    trunk(528f, 1040f, 1238f, 5f)
    shape(Color(0xFF5A392A), 524f, 1110f, 500f, 1062f, 507f, 1060f, 530f, 1098f)
    shape(Color(0xFF5A392A), 532f, 1110f, 562f, 1062f, 555f, 1060f, 528f, 1098f)
    canopy(530f, 1010f, 96f, 50f, Color(0xFF27391F), 10)
    canopy(530f, 992f, 82f, 40f, Color(0xFF3A5E30), 8)
    canopy(528f, 976f, 62f, 30f, Color(0xFF628C50), 6)
}

private fun DrawScope.bush() {
    shadow(200f, 1204f, 50f)
    canopy(196f, 1124f, 42f, 74f, Color(0xFF35542D), 7)
    canopy(194f, 1122f, 36f, 46f, Color(0xFF4B7440), 5)
    canopy(192f, 1121f, 24f, 22f, Color(0xFF66905A), 4)
}

private fun DrawScope.mushroom() {
    shadow(110f, 1238f, 34f)
    drawOval(Color(0xFFF3EBDD), Offset(97f, 1200f), Size(24f, 40f))
    val cap = Path().apply {
        moveTo(77f, 1206f)
        cubicTo(78f, 1162f, 139f, 1162f, 140f, 1206f)
        cubicTo(138f, 1220f, 80f, 1220f, 77f, 1206f)
        close()
    }
    drawPath(cap, Color(0xFFD62B2B))
    for ((x, y, r) in listOf(Triple(95f, 1190f, 7f), Triple(117f, 1183f, 6f), Triple(127f, 1203f, 6f), Triple(106f, 1206f, 5f), Triple(86f, 1207f, 4f))) {
        drawOval(Color(0xFFF7E9E2), Offset(x - r, y - r * 0.8f), Size(r * 2, r * 1.6f))
    }
}

private fun DrawScope.rabbit() {
    shadow(284f, 1243f, 36f)
    val fur = Color(0xFFEFE3DA)
    val shade = Color(0xFFD9C8BD)
    drawOval(shade, Offset(305f, 1205f), Size(18f, 18f))
    drawOval(fur, Offset(264f, 1196f), Size(52f, 44f))
    drawOval(fur, Offset(247f, 1180f), Size(32f, 27f))
    withTransform({ rotate(62f, Offset(272f, 1182f)) }) { drawOval(shade, Offset(267f, 1160f), Size(10f, 28f)) }
    withTransform({ rotate(38f, Offset(268f, 1182f)) }) { drawOval(fur, Offset(262f, 1156f), Size(10f, 30f)) }
    drawOval(fur, Offset(262f, 1226f), Size(16f, 17f))
    drawOval(shade, Offset(286f, 1230f), Size(30f, 13f))
    drawCircle(Color(0xFF3A2A26), 2.6f, Offset(257f, 1190f))
    drawCircle(Color(0xFFE79A9A), 2f, Offset(248f, 1195f))
}

private fun DrawScope.stone() {
    shadow(500f, 1246f, 52f)
    shape(Color(0xFF8E9E97), 452f, 1240f, 460f, 1207f, 487f, 1184f, 512f, 1190f, 531f, 1214f, 541f, 1246f, 480f, 1249f)
    shape(Color(0xFFB4C1BB), 460f, 1212f, 487f, 1186f, 510f, 1192f, 502f, 1212f, 474f, 1224f)
    shape(Color(0xFF43524C), 476f, 1234f, 524f, 1224f, 541f, 1246f, 480f, 1249f)
}
