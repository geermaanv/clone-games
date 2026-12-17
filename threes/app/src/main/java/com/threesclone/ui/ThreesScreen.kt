package com.threesclone.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.threesclone.audio.ThreesAudioEngine
import com.threesclone.game.Direction
import com.threesclone.game.MovePlan
import com.threesclone.game.NextCard
import com.threesclone.game.ThreesEngine
import com.threesclone.game.Tile
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ThreesHaptic { SLIDE, MERGE, NEW_BEST, BUMP, GAME_OVER }

private data class CardStyle(
    val face: Color,
    val lip: Color,
    val text: Color,
    val accentEye: Color? = null,
)

private fun cardStyleFor(value: Int): CardStyle = when (value) {
    1 -> CardStyle(face = Color(0xFF66CCFF), lip = Color(0xFF449FD4), text = Color.White)
    2 -> CardStyle(face = Color(0xFFFF6680), lip = Color(0xFFD64560), text = Color.White)
    3 -> CardStyle(face = Color(0xFFFFFFFF), lip = Color(0xFFD2CCC2), text = Color(0xFF2B2B33))
    6, 12, 24 -> CardStyle(
        face = Color(0xFFFFFFFF),
        lip = Color(0xFFD2CCC2),
        text = Color(0xFF2B2B33),
        accentEye = Color(0xFF9E988E),
    )
    48, 96, 192 -> CardStyle(
        face = Color(0xFFFFFCF2),
        lip = Color(0xFFE3C878),
        text = Color(0xFFD95B72),
        accentEye = Color(0xFFD95B72),
    )
    else -> CardStyle(
        face = Color(0xFFFFF8DF),
        lip = Color(0xFFD8A838),
        text = Color(0xFFB87800),
        accentEye = Color(0xFFB87800),
    )
}

@Composable
fun ThreesScreen(
    engine: ThreesEngine,
    audio: ThreesAudioEngine,
    onSaveState: () -> Unit,
    onHaptic: (ThreesHaptic) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var boardVersion by remember { mutableIntStateOf(0) }
    var musicOn by remember { mutableStateOf(true) }
    var sfxOn by remember { mutableStateOf(true) }
    var showRestartDialog by remember { mutableStateOf(false) }

    // Interactive peek-and-slide drag state
    var activeDir by remember { mutableStateOf<Direction?>(null) }
    var activePlan by remember { mutableStateOf<MovePlan?>(null) }
    var dragFraction by remember { mutableFloatStateOf(0f) } // 0f..1f of 1 cell
    var blockedNudge by remember { mutableFloatStateOf(0f) }

    // Post-move spawn & merge pop animations
    var lastSpawnedId by remember { mutableLongStateOf(-1L) }
    var lastSpawnDir by remember { mutableStateOf<Direction?>(null) }
    var lastMergedIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    val spawnAnim = remember { Animatable(1f) }
    val mergePopAnim = remember { Animatable(1f) }

    // Force recomposition dependency
    @Suppress("UNUSED_VARIABLE")
    val v = boardVersion

    fun commitMove(dir: Direction) {
        val outcome = engine.applyMove(dir)
        activeDir = null
        activePlan = null
        dragFraction = 0f
        blockedNudge = 0f

        if (!outcome.moved) {
            audio.sfxBump()
            onHaptic(ThreesHaptic.BUMP)
            return
        }

        lastSpawnedId = outcome.spawnedTileId
        lastSpawnDir = dir
        lastMergedIds = outcome.mergedTileIds
        boardVersion++
        onSaveState()

        if (outcome.isGameOver) {
            audio.sfxGameOver()
            onHaptic(ThreesHaptic.GAME_OVER)
        } else if (outcome.unlockedNewBestTile) {
            audio.sfxNewHighTile()
            onHaptic(ThreesHaptic.NEW_BEST)
        } else if (outcome.maxMergedValue > 0) {
            audio.sfxMerge(outcome.maxMergedValue)
            onHaptic(ThreesHaptic.MERGE)
        } else {
            audio.sfxSlide()
            onHaptic(ThreesHaptic.SLIDE)
        }

        scope.launch {
            spawnAnim.snapTo(0f)
            spawnAnim.animateTo(1f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
        }
        if (outcome.mergedTileIds.isNotEmpty()) {
            scope.launch {
                mergePopAnim.snapTo(1.16f)
                mergePopAnim.animateTo(1f, tween(durationMillis = 170, easing = FastOutSlowInEasing))
            }
        }
    }

    if (showRestartDialog) {
        AlertDialog(
            onDismissRequest = { showRestartDialog = false },
            containerColor = Color(0xFFFAF8F5),
            title = {
                Text(
                    text = "¿Empezar de nuevo?",
                    color = Color(0xFF2B2B33),
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = "Se reiniciará el tablero actual (tu récord se mantiene).",
                    color = Color(0xFF5D5D68),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRestartDialog = false
                        engine.newGame()
                        lastSpawnedId = -1L
                        lastMergedIds = emptySet()
                        boardVersion++
                        onSaveState()
                        audio.sfxSlide()
                    },
                ) {
                    Text("Reiniciar", color = Color(0xFFD64560), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestartDialog = false }) {
                    Text("Cancelar", color = Color(0xFF6B7775))
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAF8F5))
            .safeDrawingPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Top HUD: Controls + Iconic NEXT Card Preview
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Threes!",
                    color = Color(0xFF2B2B33),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    HeaderPill(
                        label = if (musicOn) "♪" else "♪✕",
                        active = musicOn,
                        onClick = {
                            musicOn = !musicOn
                            audio.setMusicEnabled(musicOn)
                        },
                    )
                    HeaderPill(
                        label = if (sfxOn) "SFX" else "MUTE",
                        active = sfxOn,
                        onClick = {
                            sfxOn = !sfxOn
                            audio.setSfxMuted(!sfxOn)
                        },
                    )
                    HeaderPill(
                        label = "NEW",
                        active = false,
                        onClick = { showRestartDialog = true },
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Iconic NEXT Card Box
            NextCardPreview(nextCard = engine.nextCard)
        }

        // Main 4x4 Interactive Peek-and-Slide Board
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.84f), // Classic slightly-tall Threes! playing card proportions
            contentAlignment = Alignment.Center,
        ) {
            val boardPadding = 10.dp
            val gap = 9.dp
            val cellWidthDp = (maxWidth - boardPadding * 2 - gap * 3) / 4f
            val cellHeightDp = (maxHeight - boardPadding * 2 - gap * 3) / 4f

            val pitchXPx = with(density) { (cellWidthDp + gap).toPx() }
            val pitchYPx = with(density) { (cellHeightDp + gap).toPx() }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color(0xFFCBD8D6))
                    .pointerInput(boardVersion, engine.isGameOver) {
                        if (engine.isGameOver) return@pointerInput
                        var totalDx = 0f
                        var totalDy = 0f
                        var lockedAxis: Int = 0 // 0 none, 1 horiz, 2 vert

                        detectDragGestures(
                            onDragStart = {
                                totalDx = 0f
                                totalDy = 0f
                                lockedAxis = 0
                                activeDir = null
                                activePlan = null
                                dragFraction = 0f
                                blockedNudge = 0f
                            },
                            onDragEnd = {
                                val dir = activeDir
                                val plan = activePlan
                                if (dir != null && plan != null && plan.canMove && dragFraction >= 0.30f) {
                                    commitMove(dir)
                                } else {
                                    if (dir != null && (plan == null || !plan.canMove) && abs(blockedNudge) > 4f) {
                                        audio.sfxBump()
                                        onHaptic(ThreesHaptic.BUMP)
                                    }
                                    activeDir = null
                                    activePlan = null
                                    dragFraction = 0f
                                    blockedNudge = 0f
                                }
                            },
                            onDragCancel = {
                                activeDir = null
                                activePlan = null
                                dragFraction = 0f
                                blockedNudge = 0f
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                totalDx += dragAmount.x
                                totalDy += dragAmount.y

                                if (lockedAxis == 0) {
                                    if (abs(totalDx) > 10f || abs(totalDy) > 10f) {
                                        lockedAxis = if (abs(totalDx) >= abs(totalDy)) 1 else 2
                                    } else {
                                        return@detectDragGestures
                                    }
                                }

                                val dir = if (lockedAxis == 1) {
                                    if (totalDx >= 0f) Direction.RIGHT else Direction.LEFT
                                } else {
                                    if (totalDy >= 0f) Direction.DOWN else Direction.UP
                                }

                                if (dir != activeDir) {
                                    activeDir = dir
                                    activePlan = engine.computeMovePlan(dir)
                                }

                                val plan = activePlan
                                val rawProgress = if (lockedAxis == 1) {
                                    abs(totalDx) / pitchXPx
                                } else {
                                    abs(totalDy) / pitchYPx
                                }

                                if (plan != null && plan.canMove) {
                                    dragFraction = rawProgress.coerceIn(0f, 1f)
                                    blockedNudge = 0f
                                } else {
                                    dragFraction = 0f
                                    blockedNudge = (rawProgress * 18f).coerceIn(0f, 10f)
                                }
                            },
                        )
                    }
                    .padding(boardPadding),
            ) {
                // Empty recessed card slots
                for (r in 0 until ThreesEngine.SIZE) {
                    for (c in 0 until ThreesEngine.SIZE) {
                        val x = (cellWidthDp + gap) * c
                        val y = (cellHeightDp + gap) * r
                        Box(
                            modifier = Modifier
                                .offset(x = x, y = y)
                                .size(width = cellWidthDp, height = cellHeightDp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color(0xFFB8C7C4)),
                        )
                    }
                }

                // Active cards on the board
                val currentPlan = activePlan
                val currentDir = activeDir

                for (r in 0 until ThreesEngine.SIZE) {
                    for (c in 0 until ThreesEngine.SIZE) {
                        val tile = engine.grid[r][c] ?: continue
                        val baseXPx = with(density) { ((cellWidthDp + gap) * c).toPx() }
                        val baseYPx = with(density) { ((cellHeightDp + gap) * r).toPx() }

                        var shiftXPx = 0f
                        var shiftYPx = 0f

                        // Live 1:1 finger-tracking peek shift
                        if (currentDir != null && currentPlan != null) {
                            if (tile.id in currentPlan.movingTileIds) {
                                shiftXPx = currentDir.dx * dragFraction * pitchXPx
                                shiftYPx = currentDir.dy * dragFraction * pitchYPx
                            } else if (!currentPlan.canMove) {
                                shiftXPx = currentDir.dx * blockedNudge
                                shiftYPx = currentDir.dy * blockedNudge
                            }
                        }

                        // Spawn slide-in animation from the edge
                        if (tile.id == lastSpawnedId && lastSpawnDir != null && spawnAnim.value < 1f) {
                            val remain = 1f - spawnAnim.value
                            shiftXPx -= lastSpawnDir!!.dx * remain * pitchXPx * 0.9f
                            shiftYPx -= lastSpawnDir!!.dy * remain * pitchYPx * 0.9f
                        }

                        val scale = if (tile.id in lastMergedIds) mergePopAnim.value else 1f

                        ThreesTileCard(
                            tile = tile,
                            width = cellWidthDp,
                            height = cellHeightDp,
                            showScoreBadge = engine.isGameOver,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (baseXPx + shiftXPx).roundToInt(),
                                        (baseYPx + shiftYPx).roundToInt(),
                                    )
                                }
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale
                                },
                        )
                    }
                }

                // Game Over Summary Overlay
                if (engine.isGameOver) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(0xDCFAF8F5)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(20.dp),
                        ) {
                            Text(
                                text = "Out of moves!",
                                color = Color(0xFF2B2B33),
                                fontSize = 24.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text(
                                text = "SCORE",
                                color = Color(0xFF7D8987),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 2.sp,
                            )
                            Text(
                                text = engine.currentScore().toString(),
                                color = Color(0xFFD64560),
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Black,
                            )
                            Text(
                                text = "BEST: ${engine.highScore}  •  MAX TILE: ${engine.maxTileOnBoard()}",
                                color = Color(0xFF5D6664),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(Modifier.height(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color(0xFF66CCFF))
                                    .border(2.dp, Color(0xFF449FD4), RoundedCornerShape(12.dp))
                                    .clickable {
                                        engine.newGame()
                                        lastSpawnedId = -1L
                                        lastMergedIds = emptySet()
                                        boardVersion++
                                        onSaveState()
                                        audio.sfxSlide()
                                    }
                                    .padding(horizontal = 28.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = "PLAY AGAIN",
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 1.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Bottom subtle stats footer
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatBadge(label = "BEST SCORE", value = engine.highScore.toString())
            StatBadge(label = "BEST TILE", value = engine.bestTileEver.toString())
            StatBadge(label = "MOVES", value = engine.moveCount.toString())
        }
    }
}

@Composable
private fun HeaderPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) Color(0xFFE7EEEC) else Color(0xFFF0EDE8))
            .border(
                1.dp,
                if (active) Color(0xFF9EB5B1) else Color(0xFFDAD5CD),
                RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            color = if (active) Color(0xFF2B2B33) else Color(0xFF7D7872),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun NextCardPreview(nextCard: NextCard) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (nextCard.isBonus) {
            // Classic Threes! "+" multi-hint bonus preview
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                nextCard.hintValues.forEach { v ->
                    MiniCard(value = v, label = v.toString())
                }
            }
        } else {
            MiniCard(
                value = nextCard.actualValue,
                label = if (nextCard.actualValue <= 2) "" else nextCard.actualValue.toString(),
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "NEXT",
            color = Color(0xFF8C9694),
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 2.sp,
        )
    }
}

@Composable
private fun MiniCard(value: Int, label: String) {
    val style = cardStyleFor(value)
    Box(
        modifier = Modifier
            .size(width = 36.dp, height = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(style.lip)
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(7.dp))
                .background(style.face),
            contentAlignment = Alignment.Center,
        ) {
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    color = style.text,
                    fontSize = if (label.length >= 3) 11.sp else 14.sp,
                    fontWeight = FontWeight.ExtraBold,
                )
            }
        }
    }
}

@Composable
private fun ThreesTileCard(
    tile: Tile,
    width: Dp,
    height: Dp,
    showScoreBadge: Boolean,
    modifier: Modifier = Modifier,
) {
    val style = cardStyleFor(tile.value)
    val label = tile.value.toString()
    val fontSize = when {
        label.length >= 4 -> 22.sp
        label.length == 3 -> 28.sp
        label.length == 2 -> 34.sp
        else -> 38.sp
    }

    Box(
        modifier = modifier
            .size(width = width, height = height)
            .clip(RoundedCornerShape(11.dp))
            .background(style.lip)
            .padding(bottom = 6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(10.dp))
                .background(style.face),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = style.text,
                fontSize = fontSize,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = (-1).sp,
            )

            // Charming minimalist Threes! eyes on 6+ tiles
            if (style.accentEye != null && !showScoreBadge) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(style.accentEye),
                    )
                    Box(
                        modifier = Modifier
                            .size(4.dp)
                            .clip(CircleShape)
                            .background(style.accentEye),
                    )
                }
            }

            if (showScoreBadge && tile.value >= 3) {
                Text(
                    text = "+${ThreesEngine.tileScore(tile.value)}",
                    color = Color(0xFFD64560),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun StatBadge(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = Color(0xFF8C9694),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        Text(
            text = value,
            color = Color(0xFF2B2B33),
            fontSize = 16.sp,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}
