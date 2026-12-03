package com.example.techcalc.cam.core

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.geom.RestMaterial
import com.example.techcalc.cam.geom.StockProfile

/**
 * Rest machining: недорез черновой операции → дополнительные проходы.
 *
 * Модель одномерная (по Z): [RestMaterial] сравнивает остаточный радиус
 * заготовки с целевым контуром. Участки с избытком > [TOLERANCE] получают
 * дополнительный продольный проход (segmentReason = "rest"), который
 * постпроцессор печатает после `G70`.
 */
object RestPlanner {

    const val TOLERANCE = 0.05
    const val REST_REASON = "rest"

    /** Остаточный материал для текущих проходов и контура контекста. */
    fun residualOf(ctx: CamContext, passes: List<Pass>): List<RestMaterial.Range> {
        val contour = ctx.contour ?: return emptyList()
        if (ctx.workpiece.length <= 0.0) return emptyList()
        val stock = StockProfile(
            ctx.workpiece.length,
            (ctx.workpiece.outerDiameter / 2.0).coerceAtLeast(1.0),
            200,
        )
        for (p in passes) {
            if (p.type === PassType.Linear || p.type === PassType.Plunge || p.type === PassType.Arc) {
                stock.removeAt(p.point.x, p.point.z)
            }
        }
        return RestMaterial.rangesForContour(stock, contour)
    }

    /**
     * Дополнительные проходы по диапазонам недореза: вход в зону на `zStart`
     * и выход на `zEnd` по целевому радиусу контура.
     */
    fun planPasses(
        contour: CamContour,
        ranges: List<RestMaterial.Range>,
        feed: Double,
        tolerance: Double = TOLERANCE,
    ): List<Pass> {
        val out = mutableListOf<Pass>()
        for (r in ranges) {
            if (r.maxExcess <= tolerance) continue
            val rStart = RestMaterial.targetRadiusAt(contour, r.zStart) ?: continue
            val rEnd = RestMaterial.targetRadiusAt(contour, r.zEnd) ?: continue
            out.add(
                Pass(
                    type = PassType.Linear,
                    point = Point(x = rStart, z = r.zStart),
                    feed = feed,
                    segmentReason = REST_REASON,
                    notes = "Дорез rest: Z${"%.1f".format(r.zStart)} (избыток ${"%.2f".format(r.maxExcess)} мм)",
                )
            )
            out.add(
                Pass(
                    type = PassType.Linear,
                    point = Point(x = rEnd, z = r.zEnd),
                    feed = feed,
                    segmentReason = REST_REASON,
                    notes = "Дорез rest: Z${"%.1f".format(r.zEnd)}",
                )
            )
        }
        return out
    }

    /** Применимо ли планирование дорезов к операции. */
    fun applies(strategy: Strategy): Boolean = when (strategy.operationType) {
        OperationType.ExternalTurning, OperationType.InternalTurning -> true
        else -> false
    }

    /**
     * Дорезы для стратегии. Идемпотентно: если проходы с `segmentReason="rest"`
     * уже есть — ничего не добавляем.
     */
    fun planFor(ctx: CamContext, strategy: Strategy): List<Pass> {
        if (!applies(strategy)) return emptyList()
        if (strategy.passes.any { it.segmentReason == REST_REASON }) return emptyList()
        val contour = ctx.contour ?: return emptyList()
        val ranges = residualOf(ctx, strategy.passes)
        if (ranges.isEmpty()) return emptyList()
        val feed = strategy.machining?.feedPerRev
            ?: strategy.passes.firstNotNullOfOrNull { it.feed }
            ?: 0.2
        return planPasses(contour, ranges, feed)
    }
}
