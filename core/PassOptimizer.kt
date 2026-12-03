package com.example.techcalc.cam.core

import kotlin.math.abs
import kotlin.math.hypot

/** Настройки сокращения перемещений. */
data class OptimizeOptions(
    /** Убирать перемещения короче minStep. */
    val dropTinyMoves: Boolean = true,
    /** Склеивать подряд идущие быстрые ходы. */
    val mergeRapids: Boolean = true,
    /** Склеивать коллинеарные резы с одинаковой подачей. */
    val mergeCollinearCuts: Boolean = true,
    /** Ограничить отскок разумными пределами. */
    val clampRetracts: Boolean = true,
    val minStep: Double = 0.01,
)

/**
 * Сокращение (оптимизация) нейтральных проходов.
 *
 * Ничего не меняет в геометрии обработки: только убирает «мусорные»
 * микроперемещения, склеивает подряд идущие одинаковые ходы и ограничивает
 * завышенные отскоки. Включается кнопкой в панели CAM.
 */
object PassOptimizer {

    fun optimize(passes: List<Pass>, options: OptimizeOptions = OptimizeOptions()): List<Pass> {
        if (passes.isEmpty()) return passes

        // 1. Ограничение отскоков.
        var work = if (options.clampRetracts) {
            passes.map { p ->
                val r = p.retract
                if (r == null) p else p.copy(
                    retract = r.copy(
                        height = r.height.coerceIn(0.05, 10.0),  // расширен до 10 мм
                        angleDeg = r.angleDeg.coerceIn(0.0, 90.0),
                        feedFactor = r.feedFactor.coerceIn(0.05, 1.0),
                    ),
                    returnClearance = p.returnClearance?.coerceIn(0.05, 1.0),
                )
            }
        } else passes

        // 2. Удаление микроперемещений и склейка подряд идущих.
        val out = mutableListOf<Pass>()
        var prevPrevPoint: Point? = null
        var prevPoint: Point? = null

        for (p in work) {
            val isMove = p.type is PassType.Rapid ||
                    p.type is PassType.Linear ||
                    p.type is PassType.Plunge ||
                    p.type is PassType.Retract

            if (isMove && options.dropTinyMoves && p.cycleSpec == null) {
                val from = prevPoint
                if (from != null) {
                    val len = hypot(p.point.x - from.x, p.point.z - from.z)
                    if (len < options.minStep) {
                        // Микроперемещение — пропускаем (маркеры циклов не трогаем).
                        continue
                    }
                }
            }

            val prev = out.lastOrNull()
            val merged = when {
                prev == null -> null
                // Склеиваем только ходы с одинаковой маской осей — иначе
                // теряется порядок одноосевых Z→X подъезда/отвода.
                options.mergeRapids && prev.type is PassType.Rapid && p.type is PassType.Rapid &&
                        prev.axis == p.axis ->
                    prev.copy(point = p.point)

                options.mergeCollinearCuts &&
                        prev.type is PassType.Linear && p.type is PassType.Linear &&
                        prev.cycleSpec == null && p.cycleSpec == null &&
                        prev.axis == p.axis &&
                        sameFeed(prev, p) && isCollinear(prevPrevPoint, prev.point, p.point) ->
                    prev.copy(point = p.point, notes = if (p.notes.isBlank()) prev.notes else p.notes)

                else -> null
            }

            if (merged != null) {
                out[out.lastIndex] = merged
            } else {
                out.add(p)
            }
            if (isMove) {
                prevPrevPoint = prevPoint
                prevPoint = p.point
            }
        }
        return out
    }

    private fun sameFeed(a: Pass, b: Pass): Boolean {
        val fa = a.feed ?: return false
        val fb = b.feed ?: return false
        return abs(fa - fb) < 1e-9 && a.feedMode === b.feedMode
    }

    private fun isCollinear(from: Point?, mid: Point, to: Point): Boolean {
        if (from == null) return false
        val ax = mid.x - from.x
        val az = mid.z - from.z
        val bx = to.x - mid.x
        val bz = to.z - mid.z
        val cross = abs(ax * bz - az * bx)
        val scale = hypot(ax, az) * hypot(bx, bz)
        if (scale <= 1e-12) return true
        // Синус угла < 0.5° — считаем коллинеарными.
        return cross / scale < 0.0087
    }
}
