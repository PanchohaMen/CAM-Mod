package com.example.techcalc.cam.sim

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Точка проекции C-движений на плоскость развёртки. */
data class ProjectedPoint(val u: Double, val v: Double)

/** Способ проекции: прямой C (поворот) или полярная развёртка G12.1. */
enum class CProjection {
    /** u = r·cosθ, v = r·sinθ (торцевая проекция поворота C). */
    Direct,

    /** u = r·θ (длина дуги), v = x (радиус) — развёртка полярной интерполяции. */
    Polar,
}

/**
 * 2D-проекция движений оси C для отрисовки.
 *
 * G-код и симуляция не меняются: проекция нужна только для визуализации
 * токарно-фрезерных ходов, где C-угол задан в [SimMove.cAngleDeg].
 */
object CAngleProjection {

    fun hasCAxisMoves(moves: List<SimMove>): Boolean = moves.any { it.cAngleDeg != null }

    /**
     * Полилинии проекции C-движений (по одной на перемещение с углом).
     * Direct: торцевая проекция; Polar: развёртка (длина дуги, радиус).
     */
    fun projectPaths(
        moves: List<SimMove>,
        mode: CProjection,
        radius: Double,
    ): List<List<ProjectedPoint>> = moves.mapNotNull { m ->
        val angle = m.cAngleDeg ?: return@mapNotNull null
        val theta = Math.toRadians(angle)
        val r0 = m.points.firstOrNull()?.x?.takeIf { it >= 0.0 } ?: radius
        val r1 = m.points.lastOrNull()?.x?.takeIf { it >= 0.0 } ?: radius
        when (mode) {
            CProjection.Direct -> listOf(
                ProjectedPoint(r0 * cos(theta), r0 * sin(theta)),
                ProjectedPoint(r1 * cos(theta), r1 * sin(theta)),
            )

            CProjection.Polar -> listOf(
                ProjectedPoint(r0 * theta, r0),
                ProjectedPoint(r1 * theta, r1),
            )
        }
    }

    /** Длина развёртки дуги (мм) для угла θ и радиуса r. */
    fun arcLength(angleDeg: Double, radius: Double): Double =
        radius.coerceAtLeast(0.0) * Math.toRadians(angleDeg)

    /** π-константа для тестов/подписей. */
    const val TWO_PI: Double = 2.0 * PI
}
