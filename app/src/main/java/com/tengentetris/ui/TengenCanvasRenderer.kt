package com.tengentetris.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import com.tengentetris.game.GamePhase
import com.tengentetris.game.PieceType
import com.tengentetris.game.TengenEngine
import com.tengentetris.game.TengenShapes
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

object TengenCanvasRenderer {
    const val NES_W = 256f
    const val NES_H = 240f
    private const val CELL = 10f
    private const val WELL_X = 18f
    private const val WELL_Y = 20f

    private data class BlockPalette(
        val main: Color,
        val light: Color,
        val dark: Color,
        val inner: Color,
    )

    private val PIECE_PALETTES = mapOf(
        PieceType.I to BlockPalette(Color(0xFFE40058), Color(0xFFFF6B9D), Color(0xFF7A002B), Color(0xFFC40048)),
        PieceType.J to BlockPalette(Color(0xFF0058F8), Color(0xFF68A4FF), Color(0xFF002888), Color(0xFF0044CC)),
        PieceType.L to BlockPalette(Color(0xFFF87800), Color(0xFFFFB860), Color(0xFF8C3C00), Color(0xFFD86000)),
        PieceType.O to BlockPalette(Color(0xFFF8D800), Color(0xFFFFF480), Color(0xFF947800), Color(0xFFD8B400)),
        PieceType.S to BlockPalette(Color(0xFF00A800), Color(0xFF60E860), Color(0xFF005400), Color(0xFF008800)),
        PieceType.T to BlockPalette(Color(0xFF00D8D8), Color(0xFF78FFFF), Color(0xFF006C74), Color(0xFF00B4B8)),
        PieceType.Z to BlockPalette(Color(0xFFD800CC), Color(0xFFFF74F8), Color(0xFF74006C), Color(0xFFB400A8)),
    )

    private val LEVEL_BORDERS = listOf(
        Triple(Color(0xFFB85C28), Color(0xFFE89050), Color(0xFF682C10)),
        Triple(Color(0xFF3C78B8), Color(0xFF74B4F0), Color(0xFF1C4068)),
        Triple(Color(0xFF3C9848), Color(0xFF78D484), Color(0xFF1C5424)),
        Triple(Color(0xFF9C3C88), Color(0xFFDC78C8), Color(0xFF541C48)),
        Triple(Color(0xFFB88820), Color(0xFFF0C458), Color(0xFF684808)),
        Triple(Color(0xFFB82838), Color(0xFFF06474), Color(0xFF681018)),
    )

    private val FONT_5X7: Map<Char, IntArray> = mapOf(
        'A' to intArrayOf(0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11),
        'B' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E),
        'C' to intArrayOf(0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E),
        'D' to intArrayOf(0x1C, 0x12, 0x11, 0x11, 0x11, 0x12, 0x1C),
        'E' to intArrayOf(0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F),
        'F' to intArrayOf(0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10),
        'G' to intArrayOf(0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F),
        'H' to intArrayOf(0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11),
        'I' to intArrayOf(0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E),
        'J' to intArrayOf(0x07, 0x02, 0x02, 0x02, 0x02, 0x12, 0x0C),
        'K' to intArrayOf(0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11),
        'L' to intArrayOf(0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F),
        'M' to intArrayOf(0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11),
        'N' to intArrayOf(0x11, 0x19, 0x15, 0x13, 0x11, 0x11, 0x11),
        'O' to intArrayOf(0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E),
        'P' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10),
        'Q' to intArrayOf(0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D),
        'R' to intArrayOf(0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11),
        'S' to intArrayOf(0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E),
        'T' to intArrayOf(0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04),
        'U' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E),
        'V' to intArrayOf(0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04),
        'W' to intArrayOf(0x11, 0x11, 0x11, 0x15, 0x15, 0x1B, 0x11),
        'X' to intArrayOf(0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11),
        'Y' to intArrayOf(0x11, 0x11, 0x0A, 0x04, 0x04, 0x04, 0x04),
        'Z' to intArrayOf(0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F),
        '0' to intArrayOf(0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E),
        '1' to intArrayOf(0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E),
        '2' to intArrayOf(0x0E, 0x11, 0x01, 0x06, 0x08, 0x10, 0x1F),
        '3' to intArrayOf(0x1E, 0x01, 0x01, 0x0E, 0x01, 0x01, 0x1E),
        '4' to intArrayOf(0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02),
        '5' to intArrayOf(0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E),
        '6' to intArrayOf(0x0E, 0x10, 0x1E, 0x11, 0x11, 0x11, 0x0E),
        '7' to intArrayOf(0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08),
        '8' to intArrayOf(0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E),
        '9' to intArrayOf(0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C),
        '-' to intArrayOf(0x00, 0x00, 0x00, 0x1F, 0x00, 0x00, 0x00),
        ':' to intArrayOf(0x00, 0x04, 0x00, 0x00, 0x00, 0x04, 0x00),
        '!' to intArrayOf(0x04, 0x04, 0x04, 0x04, 0x04, 0x00, 0x04),
        '>' to intArrayOf(0x10, 0x08, 0x04, 0x02, 0x04, 0x08, 0x10),
        '<' to intArrayOf(0x02, 0x04, 0x08, 0x10, 0x08, 0x04, 0x02),
        '/' to intArrayOf(0x01, 0x02, 0x02, 0x04, 0x08, 0x08, 0x10),
        '(' to intArrayOf(0x02, 0x04, 0x08, 0x08, 0x08, 0x04, 0x02),
        ')' to intArrayOf(0x08, 0x04, 0x02, 0x02, 0x02, 0x04, 0x08),
        ' ' to intArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00),
    )

    fun render(scope: DrawScope, engine: TengenEngine, showCrt: Boolean) {
        val scale = min(scope.size.width / NES_W, scope.size.height / NES_H)
        val offsetX = (scope.size.width - NES_W * scale) / 2f
        val offsetY = (scope.size.height - NES_H * scale) / 2f

        scope.drawRect(Color.Black)

        scope.withTransform({
            translate(left = offsetX, top = offsetY)
            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero)
        }) {
            if (engine.phase == GamePhase.MENU) {
                renderMenu(engine)
            } else {
                renderGameplay(engine)
            }

            if (showCrt) {
                var y = 0f
                while (y < NES_H) {
                    drawRect(
                        color = Color(0x28000000),
                        topLeft = Offset(0f, y),
                        size = Size(NES_W, 1f),
                    )
                    y += 2f
                }
            }
        }
    }

    private fun DrawScope.drawPixelText(
        text: String,
        x: Float,
        y: Float,
        color: Color = Color.White,
        scale: Float = 1f,
        align: Int = 0, // 0 left, 1 center, 2 right
    ) {
        val upper = text.uppercase()
        val charW = 6f * scale
        val totalW = upper.length * charW - scale
        var drawX = when (align) {
            1 -> x - totalW / 2f
            2 -> x - totalW
            else -> x
        }

        for (ch in upper) {
            val glyph = FONT_5X7[ch] ?: FONT_5X7.getValue(' ')
            for (row in 0 until 7) {
                val bits = glyph[row]
                for (col in 0 until 5) {
                    if ((bits and (1 shl (4 - col))) != 0) {
                        drawRect(
                            color = color,
                            topLeft = Offset(drawX + col * scale, y + row * scale),
                            size = Size(scale, scale),
                        )
                    }
                }
            }
            drawX += charW
        }
    }

    private fun DrawScope.drawBeveledBlock(px: Float, py: Float, size: Float, type: PieceType) {
        val pal = PIECE_PALETTES.getValue(type)
        drawRect(pal.main, Offset(px, py), Size(size, size))
        drawRect(pal.light, Offset(px, py), Size(size, 1f))
        drawRect(pal.light, Offset(px, py), Size(1f, size))
        drawRect(pal.dark, Offset(px, py + size - 1f), Size(size, 1f))
        drawRect(pal.dark, Offset(px + size - 1f, py), Size(1f, size))
        if (size >= 8f) {
            drawRect(pal.inner, Offset(px + 2f, py + 2f), Size(size - 4f, size - 4f))
            drawRect(Color.White, Offset(px + 1f, py + 1f), Size(1f, 1f))
        }
    }

    private fun DrawScope.drawMasonryTile(
        px: Float,
        py: Float,
        size: Float,
        palette: Triple<Color, Color, Color>,
    ) {
        val (base, hi, sh) = palette
        drawRect(base, Offset(px, py), Size(size, size))
        drawRect(hi, Offset(px, py), Size(size, 1f))
        drawRect(hi, Offset(px, py), Size(1f, size))
        drawRect(sh, Offset(px, py + size - 1f), Size(size, 1f))
        drawRect(sh, Offset(px + size - 1f, py), Size(1f, size))
        drawRect(sh, Offset(px + 2f, py + size / 2f), Size(size - 4f, 1f))
        drawRect(sh, Offset(px + size / 2f, py + 2f), Size(1f, size / 2f - 2f))
    }

    private fun DrawScope.drawKremlinSkyline(tick: Int, yBase: Float) {
        drawRect(Color(0xFF141428), Offset.Zero, Size(NES_W, NES_H))

        val stars = arrayOf(
            22f to 18f, 58f to 28f, 96f to 14f, 144f to 24f,
            188f to 16f, 228f to 32f, 40f to 50f, 212f to 48f,
        )
        for ((sx, sy) in stars) {
            if ((tick + sx.toInt()) % 45 > 6) {
                drawRect(Color(0xFF7878AA), Offset(sx, sy), Size(1f, 1f))
            }
        }

        drawRect(Color(0xFF24142C), Offset(0f, yBase - 26f), Size(NES_W, 26f))

        fun drawDome(cx: Float, topY: Float, r: Int, mainColor: Color, stripeColor: Color) {
            drawRect(Color(0xFFF8D800), Offset(cx, topY - 6f), Size(1f, 6f))
            drawRect(Color(0xFFF8D800), Offset(cx - 2f, topY - 4f), Size(5f, 1f))
            for (dy in 0 until r * 2) {
                val w = max(1, (sin((dy.toDouble() / (r * 2)) * PI) * r).roundToInt())
                drawRect(mainColor, Offset(cx - w, topY + dy), Size((w * 2 + 1).toFloat(), 1f))
            }
            drawRect(stripeColor, Offset(cx - 1f, topY + 2f), Size(3f, (r * 2 - 4).toFloat()))
        }

        drawRect(Color(0xFF641824), Offset(72f, yBase - 18f), Size(112f, 18f))
        drawRect(Color(0xFF882434), Offset(92f, yBase - 32f), Size(72f, 32f))
        drawRect(Color(0xFFA83040), Offset(114f, yBase - 44f), Size(28f, 44f))

        drawDome(84f, yBase - 32f, 7, Color(0xFF00A800), Color(0xFFF8D800))
        drawDome(104f, yBase - 46f, 8, Color(0xFF0058F8), Color(0xFF00D8D8))
        drawDome(128f, yBase - 62f, 10, Color(0xFFE40058), Color(0xFFF8D800))
        drawDome(152f, yBase - 46f, 8, Color(0xFFF87800), Color(0xFFF8D800))
        drawDome(172f, yBase - 32f, 7, Color(0xFFD800CC), Color(0xFF00D8D8))

        drawRect(Color(0xFF30141C), Offset(0f, yBase), Size(NES_W, NES_H - yBase))
    }

    private fun DrawScope.renderMenu(engine: TengenEngine) {
        drawKremlinSkyline(engine.animTick, 226f)

        drawRect(Color(0xFF8C1018), Offset(16f, 12f), Size(224f, 46f))
        drawRect(Color(0xFFF8D800), Offset(17f, 13f), Size(222f, 44f), style = Stroke(width = 2f))

        drawPixelText("TETRIS", 129f, 21f, Color.Black, 3f, 1)
        drawPixelText("TETRIS", 128f, 20f, Color(0xFFF8D800), 3f, 1)
        drawPixelText("THE SOVIET MIND GAME", 128f, 46f, Color.White, 1f, 1)
        drawPixelText("TENGEN / ATARI  1989", 128f, 65f, Color(0xFFFF6B6B), 1f, 1)

        drawRect(Color(0xE0080810), Offset(24f, 78f), Size(208f, 110f))
        drawRect(Color(0xFFD86000), Offset(24.5f, 78.5f), Size(207f, 109f), style = Stroke(width = 1f))

        val rows = listOf(
            "LEVEL" to engine.menu.startLevel.toString(),
            "HANDICAP" to engine.menu.handicap.toString(),
            "MUSIC" to engine.menu.track.label,
            "NEXT" to if (engine.menu.showNext) "ON" else "OFF",
            "START GAME" to "",
        )

        rows.forEachIndexed { idx, (label, value) ->
            val y = 90f + idx * 18f
            val selected = engine.menu.cursor == idx
            if (selected) {
                drawRect(Color(0x58E40058), Offset(30f, y - 3f), Size(196f, 13f))
                val blink = ((engine.animTick shr 4) % 2) == 0
                drawPixelText(">", 34f, y, if (blink) Color(0xFFF8D800) else Color(0xFFFF6B6B), 1f, 0)
            }

            if (idx == 4) {
                drawPixelText(label, 128f, y + 2f, if (selected) Color(0xFFF8D800) else Color.White, 1f, 1)
            } else {
                drawPixelText(label, 46f, y, if (selected) Color(0xFFF8D800) else Color(0xFFD0D0E0), 1f, 0)
                drawPixelText("< $value >", 220f, y, if (selected) Color(0xFF00FFFF) else Color(0xFFA8A8C0), 1f, 2)
            }
        }

        val hi = engine.highScore.toString().padStart(6, '0')
        drawPixelText("HIGH SCORE: $hi", 128f, 198f, Color(0xFFF8D800), 1f, 1)
        drawPixelText("D-PAD: SELECT   START/A: PLAY", 128f, 212f, Color(0xFFB0B0C8), 1f, 1)
    }

    private fun DrawScope.renderGameplay(engine: TengenEngine) {
        val bgColor = if (engine.flashTimer > 0 && (engine.flashTimer % 4 < 2)) {
            Color(0xFF382820)
        } else {
            Color(0xFF101018)
        }
        drawRect(bgColor, Offset.Zero, Size(NES_W, NES_H))

        val borderPal = LEVEL_BORDERS[(engine.level / 2) % LEVEL_BORDERS.size]
        val tileSize = 8f
        val frameLeft = WELL_X - tileSize
        val frameTop = WELL_Y - tileSize
        val frameRight = WELL_X + TengenEngine.COLS * CELL
        val frameBottom = WELL_Y + TengenEngine.ROWS * CELL

        var fx = frameLeft
        while (fx <= frameRight) {
            drawMasonryTile(fx, frameTop, tileSize, borderPal)
            drawMasonryTile(fx, frameBottom, tileSize, borderPal)
            fx += tileSize
        }
        var fy = WELL_Y
        while (fy < frameBottom) {
            drawMasonryTile(frameLeft, fy, tileSize, borderPal)
            drawMasonryTile(frameRight, fy, tileSize, borderPal)
            fy += tileSize
        }

        // Black playfield
        drawRect(Color.Black, Offset(WELL_X, WELL_Y), Size(TengenEngine.COLS * CELL, TengenEngine.ROWS * CELL))

        // Subtle alignment dots (not a modern ghost piece)
        for (r in 1 until TengenEngine.ROWS) {
            for (c in 1 until TengenEngine.COLS) {
                drawRect(Color(0xFF14141E), Offset(WELL_X + c * CELL, WELL_Y + r * CELL), Size(1f, 1f))
            }
        }

        // Locked blocks
        for (r in 0 until TengenEngine.ROWS) {
            val isClearing = engine.phase == GamePhase.LINE_CLEAR && r in engine.lineClearRows
            for (c in 0 until TengenEngine.COLS) {
                val cell = engine.board[r][c] ?: continue
                val px = WELL_X + c * CELL
                val py = WELL_Y + r * CELL
                if (isClearing) {
                    val flashColor = if (engine.lineClearTimer % 4 < 2) Color.White else Color(0xFFF8D800)
                    drawRect(flashColor, Offset(px, py), Size(CELL, CELL))
                } else {
                    drawBeveledBlock(px, py, CELL, cell)
                }
            }
        }

        // Active falling piece (no Ghost piece — 100% authentic 1989 Tengen)
        val active = engine.currentPiece
        if ((engine.phase == GamePhase.PLAYING || engine.phase == GamePhase.PAUSED) && active != null) {
            val cells = TengenShapes.shapes.getValue(active.type)[active.rot]
            for (cell in cells) {
                val cx = active.x + cell[0]
                val cy = active.y + cell[1]
                if (cy in 0 until TengenEngine.ROWS) {
                    drawBeveledBlock(WELL_X + cx * CELL, WELL_Y + cy * CELL, CELL, active.type)
                }
            }
        }

        // Game Over brick curtain
        if (engine.phase == GamePhase.GAMEOVER) {
            val curtainPal = Triple(Color(0xFF4C4C5C), Color(0xFF7C7C90), Color(0xFF242430))
            for (r in TengenEngine.ROWS - 1 downTo max(0, TengenEngine.ROWS - engine.gameOverCurtain)) {
                for (c in 0 until TengenEngine.COLS) {
                    drawMasonryTile(WELL_X + c * CELL, WELL_Y + r * CELL, CELL, curtainPal)
                }
            }
        }

        // --- RIGHT HUD ---
        val hudX = 134f
        val hudW = 114f

        fun drawHudBox(y: Float, h: Float, title: String, titleColor: Color) {
            drawRect(Color(0xFF08080E), Offset(hudX, y), Size(hudW, h))
            drawRect(borderPal.second, Offset(hudX + 0.5f, y + 0.5f), Size(hudW - 1f, h - 1f), style = Stroke(width = 1f))
            drawPixelText(title, hudX + 6f, y + 5f, titleColor, 1f, 0)
        }

        drawPixelText("TETRIS", hudX + hudW / 2f, 14f, Color(0xFFE40058), 2f, 1)
        drawPixelText("TETRIS", hudX + hudW / 2f - 1f, 13f, Color(0xFFF8D800), 2f, 1)

        drawHudBox(32f, 42f, "SCORE", Color(0xFFFF6B6B))
        drawPixelText(engine.score.toString().padStart(7, '0'), hudX + hudW - 6f, 44f, Color.White, 1f, 2)
        drawPixelText("HIGH", hudX + 6f, 56f, Color(0xFFF8D800), 1f, 0)
        drawPixelText(engine.highScore.toString().padStart(7, '0'), hudX + hudW - 6f, 64f, Color(0xFFF8D800), 1f, 2)

        drawHudBox(80f, 38f, "LEVEL", Color(0xFF00D8D8))
        drawPixelText(engine.level.toString().padStart(2, '0'), hudX + hudW - 6f, 85f, Color.White, 1f, 2)
        drawPixelText("LINES", hudX + 6f, 102f, Color(0xFF60E860), 1f, 0)
        drawPixelText(engine.lines.toString().padStart(4, '0'), hudX + hudW - 6f, 102f, Color.White, 1f, 2)

        drawHudBox(124f, 54f, "NEXT", Color(0xFFF8D800))
        if (engine.menu.showNext) {
            val shape = TengenShapes.shapes.getValue(engine.nextPieceType)[0]
            var minX = 4; var maxX = 0; var minY = 4; var maxY = 0
            for (c in shape) {
                if (c[0] < minX) minX = c[0]
                if (c[0] > maxX) maxX = c[0]
                if (c[1] < minY) minY = c[1]
                if (c[1] > maxY) maxY = c[1]
            }
            val pw = (maxX - minX + 1) * CELL
            val ph = (maxY - minY + 1) * CELL
            val ox = hudX + (hudW - pw) / 2f
            val oy = 140f + (34f - ph) / 2f
            for (c in shape) {
                drawBeveledBlock(ox + (c[0] - minX) * CELL, oy + (c[1] - minY) * CELL, CELL, engine.nextPieceType)
            }
        } else {
            drawPixelText("OFF", hudX + hudW / 2f, 152f, Color(0xFF78788C), 1f, 1)
            drawPixelText("(SELECT)", hudX + hudW / 2f, 164f, Color(0xFF505064), 1f, 1)
        }

        drawHudBox(184f, 42f, "MUSIC", Color(0xFFFFB860))
        drawPixelText(engine.menu.track.label, hudX + 6f, 198f, Color.White, 1f, 0)
        drawPixelText("TENGEN 1989", hudX + 6f, 213f, Color(0xFF8888A0), 1f, 0)

        // Floating popup
        if (engine.popupTimer > 0 && engine.popupText.isNotEmpty()) {
            val px = WELL_X + (TengenEngine.COLS * CELL) / 2f
            val py = WELL_Y + 86f
            drawRect(Color(0xD4000000), Offset(WELL_X + 8f, py - 5f), Size(TengenEngine.COLS * CELL - 16f, 17f))
            drawRect(Color(0xFFF8D800), Offset(WELL_X + 8.5f, py - 4.5f), Size(TengenEngine.COLS * CELL - 17f, 16f), style = Stroke(1f))
            drawPixelText(engine.popupText, px, py, Color(0xFFF8D800), 1f, 1)
        }

        // PAUSED overlay
        if (engine.phase == GamePhase.PAUSED) {
            drawRect(Color(0xD8000000), Offset(WELL_X, WELL_Y), Size(TengenEngine.COLS * CELL, TengenEngine.ROWS * CELL))
            drawPixelText("PAUSED", WELL_X + 50f, WELL_Y + 76f, Color(0xFFF8D800), 2f, 1)
            drawPixelText("START: RESUME", WELL_X + 50f, WELL_Y + 106f, Color.White, 1f, 1)
            drawPixelText("SELECT: MENU", WELL_X + 50f, WELL_Y + 122f, Color(0xFFA8A8C0), 1f, 1)
        }

        // GAME OVER overlay
        if (engine.phase == GamePhase.GAMEOVER && engine.gameOverCurtain >= TengenEngine.ROWS) {
            drawRect(Color(0xDC000000), Offset(WELL_X + 4f, WELL_Y + 56f), Size(TengenEngine.COLS * CELL - 8f, 86f))
            drawRect(Color(0xFFE40058), Offset(WELL_X + 5f, WELL_Y + 57f), Size(TengenEngine.COLS * CELL - 10f, 84f), style = Stroke(2f))
            drawPixelText("GAME OVER", WELL_X + 50f, WELL_Y + 68f, Color(0xFFFF4747), 1f, 1)
            drawPixelText("SCORE", WELL_X + 50f, WELL_Y + 84f, Color(0xFFF8D800), 1f, 1)
            drawPixelText(engine.score.toString(), WELL_X + 50f, WELL_Y + 96f, Color.White, 1f, 1)
            drawPixelText("START: RETRY", WELL_X + 50f, WELL_Y + 114f, Color(0xFF60E860), 1f, 1)
            drawPixelText("SELECT: MENU", WELL_X + 50f, WELL_Y + 127f, Color(0xFFB0B0C8), 1f, 1)
        }
    }
}
