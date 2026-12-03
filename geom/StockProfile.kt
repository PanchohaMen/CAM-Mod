package com.example.techcalc.cam.geom

import kotlin.math.PI
import kotlin.math.abs

/**
 * Остаточный профиль заготовки для точения: радиус как функция Z.
 *
 * Поворотная симметрия позволяет заменить полноценный 2D-boolean
 * одномерной моделью r(z): каждый режущий ход «опускает» радиус в
 * точках вдоль своего следа. Этого достаточно для остаточного
 * материала, объёма съёма и контроля зарезания по оси X.
 */
class StockProfile(
    val length: Double,
    val stockRadius: Double,
    val samples: Int = 200,
) {
    init {
        require(length > 0.0) { "length must be > 0" }
        require(samples >= 2) { "samples must be >= 2" }
    }

    private val dz: Double = length / (samples - 1)
    private val radius = DoubleArray(samples) { stockRadius }

    private fun indexOf(z: Double): Int =
        ((z.coerceIn(0.0, length) / length) * (samples - 1)).toInt().coerceIn(0, samples - 1)

    fun radiusAt(z: Double): Double = radius[indexOf(z)]

    /** Снять материал вдоль режущего хода (x0,z0)→(x1,z1): радиус не ниже реза. */
    fun removeSegment(x0: Double, z0: Double, x1: Double, z1: Double) {
        val n = kotlin.math.max(1, (abs(z1 - z0) / dz).toInt() + 1)
        for (k in 0..n) {
            val t = k.toDouble() / n
            val z = z0 + (z1 - z0) * t
            val x = x0 + (x1 - x0) * t
            val i = indexOf(z)
            if (x < radius[i]) radius[i] = x
        }
    }

    /** Снять материал в точке (радиус). */
    fun removeAt(x: Double, z: Double) {
        val i = indexOf(z)
        if (x < radius[i]) radius[i] = x
    }

    /** Площадь осевого сечения остатка (мм²). */
    fun restArea(): Double {
        var a = 0.0
        for (i in 0 until samples - 1) {
            a += (radius[i] + radius[i + 1]) / 2.0 * dz
        }
        return a
    }

    /** Площадь снятого материала в сечении (мм²). */
    fun removedArea(): Double = stockRadius * length - restArea()

    /** Объём снятого материала (см³) для тела вращения. */
    fun removedVolumeCm3(): Double {
        var v = 0.0
        for (i in 0 until samples - 1) {
            val r0 = radius[i]
            val r1 = radius[i + 1]
            // ∫ π(R² − r²) dz на шаге (среднее по трапеции).
            v += PI * (stockRadius * stockRadius - (r0 * r0 + r1 * r1) / 2.0) * dz
        }
        return v / 1000.0
    }

    fun profilePoints(): List<Polygon2D.Pt> =
        (0 until samples).map { i -> Polygon2D.Pt(radius[i], i * dz) }
}
