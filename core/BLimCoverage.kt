package com.example.techcalc.cam.core

/**
 * Оценка потери производительности из-за консервативного bLim
 * (`globalMinWidth` по всем RPM) против per-pass пределов.
 *
 * @param perPass предельный bLim для каждого прохода (из VibrationCalc/StabilityMap).
 */
data class BLimLoss(
    val conservative: Double,
    val perPass: List<Double>,
    val avgRequired: Double,
    val lossPercent: Double,
)

object BLimCoverage {

    /**
     * Per-D анализ: для каждого диаметра прохода получить bLim (из VibrationCalc)
     * и оценить потерю от conservative.
     */
    fun perDiameter(diameters: List<Double>, bLimAt: (Double) -> Double): BLimLoss =
        analyze(diameters.map { bLimAt(it) })

    fun analyze(perPass: List<Double>): BLimLoss {
        val valid = perPass.filter { it > 0.0 }
        if (valid.isEmpty()) return BLimLoss(0.0, perPass, 0.0, 0.0)

        val conservative = valid.min()
        val avg = valid.average()
        val loss = if (avg > 0.0) {
            ((avg - conservative) / avg * 100.0).coerceIn(0.0, 100.0)
        } else 0.0
        return BLimLoss(conservative, perPass, avg, loss)
    }
}
