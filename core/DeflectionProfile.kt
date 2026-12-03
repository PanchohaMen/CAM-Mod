package com.example.techcalc.cam.core

import kotlin.math.PI
import kotlin.math.pow

/**
 * Профиль прогиба заготовки δ(z) вдоль оси.
 *
 * Форма — консольная балка: δ(z) ∝ z²·(3L − z)/(6EI).
 * Абсолютная величина нормируется по максимальному прогибу из DeformCalc
 * ([anchorUm]), поэтому профиль согласован с расчётом деформации,
 * а не выдуман.
 *
 * Координата z отсчитывается от патрона (0) к свободному концу (L).
 */
class DeflectionProfile(
    private val length: Double,
    val maxUm: Double,
) {
    private val shapeMax: Double = shape(length)

    /**
     * Прогиб в точке z (мкм).
     * @param z осевая координата от патрона
     */
    fun umAt(z: Double): Double {
        if (length <= 0.0 || shapeMax <= 0.0) return 0.0
        val zc = z.coerceIn(0.0, length)
        return maxUm * (shape(zc) / shapeMax)
    }

    /** Нормированный прогиб 0..1. */
    fun ratioAt(z: Double): Double {
        if (maxUm <= 0.0) return 0.0
        return umAt(z) / maxUm
    }

    private fun shape(z: Double): Double = z * z * (3.0 * length - z)
}

/** Построить профиль прогиба из результата деформации (мкм). */
fun deflectionProfileFor(ctx: com.example.techcalc.cam.CamContext): DeflectionProfile? {
    val maxUm = ctx.deformResult?.workpieceDeflectionUm?.takeIf { it > 0.0 } ?: return null
    val length = ctx.workpiece.overhang.takeIf { it > 0.0 } ?: ctx.workpiece.length
    if (length <= 0.0) return null
    return DeflectionProfile(length, maxUm)
}

/** Объём кольца, см³ — вспомогательное для оценок. */
internal fun ringVolumeCm3(rOuter: Double, rInner: Double, length: Double): Double =
    PI * (rOuter * rOuter - rInner * rInner) * length / 1000.0

internal fun Double.cubed(): Double = this.pow(3.0)
