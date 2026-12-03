package com.example.techcalc.cam.core

import com.example.techcalc.VibrationCalc
import com.example.techcalc.cam.CamContext

/**
 * Реальный per-D расчёт предела устойчивости для оценки потери
 * от одного консервативного bLim на сессию.
 *
 * Для каждого диаметра пересобирает контекст (заготовка/режимы) и вызывает
 * [VibrationCalc], беря `stabilityMap.globalMinWidth` (min по RPM для этого D).
 */
object VibrationBLim {

    fun globalMinWidths(ctx: CamContext, diameters: List<Double>): List<Double> {
        val distinct = diameters
            .filter { it > 0.0 }
            .distinct()
            .sortedDescending()
            .take(3)

        return distinct.map { d ->
            runCatching {
                val wp = ctx.workpiece.copy(outerDiameter = d)
                val cutting = ctx.cutting.copy(cutDiameter = d)
                val res = VibrationCalc.calculate(
                    machine = ctx.machine,
                    workpiece = wp,
                    jaw = ctx.jaw,
                    jawCount = ctx.chuck.jawCount,
                    cutting = cutting,
                    tool = ctx.tool,
                    material = ctx.material,
                    forceResult = ctx.forceResult,
                )
                res.stabilityMap?.globalMinWidth?.takeIf { it > 0.0 } ?: res.bLimit
            }.getOrDefault(0.0)
        }
    }
}
