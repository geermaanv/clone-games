package com.tengentetris.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tengentetris.game.GamePhase
import com.tengentetris.game.InputAction
import com.tengentetris.game.TengenEngine
import kotlin.math.min

@Composable
fun TengenScreen(
    engine: TengenEngine,
    onToggleMute: (Boolean) -> Unit,
) {
    var frameCounter by remember { mutableLongStateOf(0L) }
    var showCrt by remember { mutableStateOf(true) }
    var isMuted by remember { mutableStateOf(false) }

    // Fixed 60Hz simulation loop driven by display vsync
    LaunchedEffect(engine) {
        var lastNanos = 0L
        var accNanos = 0L
        val stepNanos = 16_666_667L
        while (true) {
            withFrameNanos { now ->
                if (lastNanos == 0L) lastNanos = now
                val dt = (now - lastNanos).coerceAtMost(100_000_000L)
                lastNanos = now
                accNanos += dt
                while (accNanos >= stepNanos) {
                    engine.stepFrame()
                    accNanos -= stepNanos
                }
                frameCounter++
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1B22), Color(0xFF0E0E13))))
            .safeDrawingPadding()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "TENGEN",
                    color = Color(0xFFD92626),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Black,
                    fontSize = 15.sp,
                    letterSpacing = 3.sp,
                )
                Text(
                    text = "1989",
                    color = Color(0xFFE6B84C),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniToggleChip(
                    label = "CRT",
                    active = showCrt,
                    onClick = { showCrt = !showCrt },
                )
                MiniToggleChip(
                    label = if (isMuted) "MUTE" else "SFX",
                    active = !isMuted,
                    onClick = {
                        isMuted = !isMuted
                        onToggleMute(isMuted)
                    },
                )
            }
        }

        // CRT Screen Bezel
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0C0C10))
                .border(2.dp, Color(0xFF2C2C38), RoundedCornerShape(14.dp))
                .padding(8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(6.dp))
                    .pointerInput(engine) {
                        detectTapGestures { offset ->
                            if (engine.phase == GamePhase.MENU) {
                                val scale = min(
                                    size.width / TengenCanvasRenderer.NES_W,
                                    size.height / TengenCanvasRenderer.NES_H,
                                )
                                val offsetY = (size.height - TengenCanvasRenderer.NES_H * scale) / 2f
                                val nesY = (offset.y - offsetY) / scale
                                if (nesY in 82f..185f) {
                                    val row = ((nesY - 84f) / 18f).toInt()
                                    engine.onMenuTapRow(row)
                                }
                            }
                        }
                    },
            ) {
                // Read frameCounter so Compose redraws every frame
                @Suppress("UNUSED_VARIABLE")
                val tick = frameCounter
                TengenCanvasRenderer.render(this, engine, showCrt)
            }
        }

        // Authentic Family Game / NES Controller Deck
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Brush.verticalGradient(listOf(Color(0xFF23232E), Color(0xFF16161E))))
                .border(1.5.dp, Color(0xFF323242), RoundedCornerShape(18.dp))
                .padding(horizontal = 12.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // D-Pad
                DPadController(
                    onPress = { engine.pressAction(it) },
                    onRelease = { engine.releaseAction(it) },
                )

                // SELECT / START
                Column(
                    modifier = Modifier.padding(top = 42.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    MetaPillButton(
                        label = "SELECT",
                        onPress = { engine.pressAction(InputAction.SELECT) },
                        onRelease = { engine.releaseAction(InputAction.SELECT) },
                    )
                    MetaPillButton(
                        label = "START",
                        onPress = { engine.pressAction(InputAction.START) },
                        onRelease = { engine.releaseAction(InputAction.START) },
                    )
                }

                // B & A Round Red Buttons
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(
                        modifier = Modifier.offset(y = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        RoundActionButton(
                            label = "B",
                            onPress = { engine.pressAction(InputAction.ROTATE_CCW) },
                            onRelease = { engine.releaseAction(InputAction.ROTATE_CCW) },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("↺", color = Color(0xFF9898A8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Column(
                        modifier = Modifier.offset(y = (-10).dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        RoundActionButton(
                            label = "A",
                            onPress = { engine.pressAction(InputAction.ROTATE_CW) },
                            onRelease = { engine.releaseAction(InputAction.ROTATE_CW) },
                        )
                        Spacer(Modifier.height(4.dp))
                        Text("↻", color = Color(0xFF9898A8), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniToggleChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (active) Color(0xFF311F22) else Color(0xFF23232E))
            .border(
                1.dp,
                if (active) Color(0xFFD92626) else Color(0xFF3A3A4A),
                RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFFE6B84C) else Color(0xFF9090A4),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun DPadController(
    onPress: (InputAction) -> Unit,
    onRelease: (InputAction) -> Unit,
) {
    val cellSize = 48.dp
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        DPadSegment(
            symbol = "▲",
            size = cellSize,
            shape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp),
            onPress = { onPress(InputAction.UP) },
            onRelease = { onRelease(InputAction.UP) },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            DPadSegment(
                symbol = "◀",
                size = cellSize,
                shape = RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp),
                onPress = { onPress(InputAction.LEFT) },
                onRelease = { onRelease(InputAction.LEFT) },
            )
            Box(
                modifier = Modifier
                    .size(cellSize)
                    .background(Color(0xFF262632)),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1A1A24)),
                )
            }
            DPadSegment(
                symbol = "▶",
                size = cellSize,
                shape = RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp),
                onPress = { onPress(InputAction.RIGHT) },
                onRelease = { onRelease(InputAction.RIGHT) },
            )
        }
        DPadSegment(
            symbol = "▼",
            size = cellSize,
            shape = RoundedCornerShape(bottomStart = 8.dp, bottomEnd = 8.dp),
            onPress = { onPress(InputAction.DOWN) },
            onRelease = { onRelease(InputAction.DOWN) },
        )
    }
}

@Composable
private fun DPadSegment(
    symbol: String,
    size: Dp,
    shape: RoundedCornerShape,
    onPress: () -> Unit,
    onRelease: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(if (pressed) Color(0xFF424256) else Color(0xFF2C2C3A))
            .border(1.dp, Color(0xFF101016), shape)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        if (down.changes.any { it.pressed }) {
                            if (!pressed) {
                                pressed = true
                                onPress()
                            }
                            down.changes.forEach { it.consume() }
                            while (true) {
                                val next = awaitPointerEvent()
                                next.changes.forEach { it.consume() }
                                if (next.changes.none { it.pressed }) {
                                    pressed = false
                                    onRelease()
                                    break
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            color = if (pressed) Color(0xFFE6B84C) else Color(0xFF8888A0),
            fontSize = 15.sp,
        )
    }
}

@Composable
private fun MetaPillButton(
    label: String,
    onPress: () -> Unit,
    onRelease: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .width(46.dp)
                .height(16.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (pressed) Color(0xFF6B6B82) else Color(0xFF444454))
                .border(1.dp, Color(0xFF0E0E14), RoundedCornerShape(999.dp))
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            val down = awaitPointerEvent()
                            if (down.changes.any { it.pressed }) {
                                if (!pressed) {
                                    pressed = true
                                    onPress()
                                }
                                down.changes.forEach { it.consume() }
                                while (true) {
                                    val next = awaitPointerEvent()
                                    next.changes.forEach { it.consume() }
                                    if (next.changes.none { it.pressed }) {
                                        pressed = false
                                        onRelease()
                                        break
                                    }
                                }
                            }
                        }
                    }
                },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color(0xFFD92626),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 9.sp,
            letterSpacing = 1.sp,
        )
    }
}

@Composable
private fun RoundActionButton(
    label: String,
    onPress: () -> Unit,
    onRelease: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(64.dp)
            .clip(CircleShape)
            .background(
                if (pressed) {
                    Brush.radialGradient(listOf(Color(0xFFD92626), Color(0xFF7A1010)))
                } else {
                    Brush.radialGradient(listOf(Color(0xFFFF4D4D), Color(0xFFD92626), Color(0xFF8F1414)))
                },
            )
            .border(2.dp, Color(0xFF5A0A0A), CircleShape)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val down = awaitPointerEvent()
                        if (down.changes.any { it.pressed }) {
                            if (!pressed) {
                                pressed = true
                                onPress()
                            }
                            down.changes.forEach { it.consume() }
                            while (true) {
                                val next = awaitPointerEvent()
                                next.changes.forEach { it.consume() }
                                if (next.changes.none { it.pressed }) {
                                    pressed = false
                                    onRelease()
                                    break
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Black,
            fontSize = 20.sp,
        )
    }
}
