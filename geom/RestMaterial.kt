package com.example.techcalc.cam.geom

import kotlin.math.max

/**
 * Остаточный материал между черновой и целевым профилем (rest machining).
 *
 * Для точения достаточно одномерной модели: на каждом Z сравниваем остаточный
 * радиус заготовки с радиусом целевого контура. Участки, где остаток больше
 * цели на [tolerance], — недорез, который нужно снять дополнительно.
 */
object RestMaterial {

    data class Range(
        val zStart: Double,
        val zEnd: Double,
        val maxExcess: Double,
    )

    fun ranges(
        stock: StockProfile,
        targetRadius: (Double) -> Double?,
        tolerance: Double = 0.05,
    ): List<Range> {
        val out = mutableListOf<Range>()
        var start: Double? = null
        var maxExcess = 0.0

        for (p in stock.profilePoints()) {
            val target = targetRadius(p.z)
            val excess = if (target == null) 0.0 else p.x - target
            if (target != null && excess > tolerance) {
                if (start == null) start = p.z
                maxExcess = max(maxExcess, excess)
            } else if (start != null) {
                out.add(Range(start!!, p.z, maxExcess))
                start = null
                maxExcess = 0.0
            }
        }
        start?.let { out.add(Range(it, stock.length, maxExcess)) }
        return out
    }

    /**
     * Остаточный материал относительно контура детали (с учётом припуска [allowance]).
     * Целевой профиль строится точным смещением контура ([ContourOffset]).
     */
    fun rangesForContour(
        stock: StockProfile,
        contour: com.example.techcalc.cam.core.CamContour,
        allowance: Double = 0.0,
        tolerance: Double = 0.05,
    ): List<Range> {
        val target = ContourOffset.rightOffset(contour, allowance)
        return ranges(stock, { z -> contourRadiusAtZ(target, z) }, tolerance)
    }

    /** Радиус целевого контура (с припуском) в сечении z. */
    fun targetRadiusAt(
        contour: com.example.techcalc.cam.core.CamContour,
        z: Double,
        allowance: Double = 0.0,
    ): Double? {
        val target = ContourOffset.rightOffset(contour, allowance)
        return contourRadiusAtZ(target, z)
    }
}
