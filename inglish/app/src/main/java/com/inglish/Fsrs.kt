package com.inglish

import java.time.Instant
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

enum class Rating(val value: Int) { AGAIN(1), HARD(2), GOOD(3), EASY(4) }

/** Estado FSRS de una tarjeta. `state` usa la numeración de ts-fsrs: 0 = New, 2 = Review. */
data class Memory(
    val due: Long,
    val stability: Double = 0.0,
    val difficulty: Double = 0.0,
    val scheduledDays: Int = 0,
    val learningSteps: Int = 0,
    val reps: Int = 0,
    val lapses: Int = 0,
    val state: Int = NEW,
    val lastReview: Long? = null,
) {
    companion object {
        const val NEW = 0
        const val REVIEW = 2
    }
}

/**
 * Port de FSRS-6 (ts-fsrs 5.4.2) con parámetros por defecto y sin pasos de aprendizaje en minutos:
 * hay una sola sesión corta por día, así que el intervalo mínimo es de un día.
 * FsrsTest lo compara contra la salida de ts-fsrs.
 */
class Fsrs(retention: Double = 0.9, private val zone: ZoneId = ZoneId.systemDefault()) {
    private val decay = -W[20]
    private val factor = r8(exp(1 / decay * ln(0.9)) - 1)
    private val intervalModifier = r8((retention.pow(1 / decay) - 1) / factor)

    fun review(card: Memory, rating: Rating, now: Long): Memory {
        val isNew = card.state == Memory.NEW
        val elapsed = card.lastReview?.takeIf { !isNew }?.let { daysBetween(it, now) } ?: 0
        val next = Rating.entries.associateWith { step(card, it, elapsed, isNew) }

        val days = if (isNew || rating == Rating.AGAIN) {
            interval(next.getValue(rating).first)
        } else {
            val good0 = interval(next.getValue(Rating.GOOD).first)
            val hard = min(interval(next.getValue(Rating.HARD).first), good0)
            val good = max(good0, hard + 1)
            when (rating) {
                Rating.HARD -> hard
                Rating.GOOD -> good
                else -> max(interval(next.getValue(Rating.EASY).first), good + 1)
            }
        }
        val (stability, difficulty) = next.getValue(rating)
        return Memory(
            due = now + days * DAY_MS,
            stability = stability,
            difficulty = difficulty,
            scheduledDays = days,
            reps = card.reps + 1,
            lapses = card.lapses + if (!isNew && rating == Rating.AGAIN) 1 else 0,
            state = Memory.REVIEW,
            lastReview = now,
        )
    }

    private fun step(card: Memory, rating: Rating, elapsed: Int, isNew: Boolean): Pair<Double, Double> {
        val g = rating.value
        if (isNew) return max(W[g - 1], 0.1) to initDifficulty(g).coerceIn(1.0, 10.0)

        val s = card.stability
        val d = card.difficulty
        val r = r8((1 + factor * elapsed / s).pow(decay))
        val stability = when {
            elapsed == 0 -> {
                val inc = s.pow(-W[19]) * exp(W[17] * (g - 3 + W[18]))
                r8((s * if (g >= 2) max(inc, 1.0) else inc).coerceIn(S_MIN, S_MAX))
            }
            rating == Rating.AGAIN -> {
                val afterFail = r8(
                    (W[11] * d.pow(-W[12]) * ((s + 1).pow(W[13]) - 1) * exp((1 - r) * W[14]))
                        .coerceIn(S_MIN, S_MAX),
                )
                min(max(r8(s / exp(W[17] * W[18])), S_MIN), afterFail)
            }
            else -> {
                val hard = if (rating == Rating.HARD) W[15] else 1.0
                val easy = if (rating == Rating.EASY) W[16] else 1.0
                r8(
                    (s * (1 + exp(W[8]) * (11 - d) * s.pow(-W[9]) * (exp((1 - r) * W[10]) - 1) * hard * easy))
                        .coerceIn(S_MIN, S_MAX),
                )
            }
        }
        val damped = d + r8(-W[6] * (g - 3) * (10 - d) / 9)
        val difficulty = r8(W[7] * initDifficulty(4) + (1 - W[7]) * damped).coerceIn(1.0, 10.0)
        return stability to difficulty
    }

    private fun initDifficulty(g: Int) = r8(W[4] - exp((g - 1) * W[5]) + 1)

    private fun interval(stability: Double): Int =
        Math.round(stability * intervalModifier).coerceIn(1, 36_500).toInt()

    private fun daysBetween(from: Long, to: Long): Int = ChronoUnit.DAYS.between(
        Instant.ofEpochMilli(from).atZone(zone).toLocalDate(),
        Instant.ofEpochMilli(to).atZone(zone).toLocalDate(),
    ).toInt().coerceAtLeast(0)

    private fun r8(x: Double) = Math.round(x * 1e8) / 1e8

    companion object {
        const val DAY_MS = 86_400_000L
        private const val S_MIN = 0.001
        private const val S_MAX = 36_500.0
        private val W = doubleArrayOf(
            0.212, 1.2931, 2.3065, 8.2956, 6.4133, 0.8334, 3.0194, 0.001, 1.8722, 0.1666, 0.796,
            1.4835, 0.0614, 0.2629, 1.6483, 0.6014, 1.8729, 0.5425, 0.0912, 0.0658, 0.1542,
        )
    }
}
