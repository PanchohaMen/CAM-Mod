package com.example.techcalc.cam.geom

import com.example.techcalc.cam.core.CamContour
import com.example.techcalc.cam.core.ContourSegment
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** Радиус контура детали при данном Z (максимальное пересечение), если есть. */
fun contourRadiusAtZ(contour: CamContour, z: Double): Double? {
    var best: Double? = null
    for (seg in contour.segments) {
        val r: Double? = when (seg) {
            is ContourSegment.Line -> {
                val dz = seg.end.z - seg.start.z
                if (abs(dz) < 1e-12) null
                else {
                    val t = (z - seg.start.z) / dz
                    if (t < -1e-9 || t > 1.0 + 1e-9) null
                    else seg.start.x + t * (seg.end.x - seg.start.x)
                }
            }

            is ContourSegment.Arc -> {
                val dz = z - seg.center.z
                if (abs(dz) > seg.radius + 1e-9) null
                else {
                    val dx = sqrt((seg.radius * seg.radius - dz * dz).coerceAtLeast(0.0))
                    listOf(seg.center.x + dx, seg.center.x - dx)
                        .filter { c ->
                            val ang = atan2(z - seg.center.z, c - seg.center.x)
                            seg.containsAngle(ang)
                        }
                        .maxOfOrNull { it }
                }
            }
        }
        if (r != null) best = best?.let { maxOf(it, r) } ?: r
    }
    return best
}

/**
 * Детектор зарезания (gouge): режущий ход не должен уходить под контур
 * детали по радиусу X. Для наружного точения проверяются Linear/Plunge/Arc.
 *
 * Для внутреннего точения логика обратная (дно отверстия) — здесь пропускается.
 */
object GougeDetect {

    data class Violation(
        val z: Double,
        val cutRadius: Double,
        val contourRadius: Double,
        val depth: Double,
    )

    fun check(
        passes: List<Pass>,
        contour: CamContour,
        operation: OperationType,
        tol: Double = 1e-3,
    ): List<Violation> {
        if (operation is OperationType.InternalTurning) return emptyList()
        val out = mutableListOf<Violation>()

        var prev: com.example.techcalc.cam.core.Point? = null
        for (p in passes) {
            val cutting = p.type is PassType.Linear ||
                    p.type is PassType.Plunge ||
                    p.type is PassType.Arc
            if (!cutting) {
                prev = null
                continue
            }
            val samples = buildList {
                add(p.point)
                prev?.let { add(it) }
                if (prev != null && p.cycleSpec == null) {
                    add(com.example.techcalc.cam.core.Point((prev.x + p.point.x) / 2.0, (prev.z + p.point.z) / 2.0))
                }
            }
            for (pt in samples) {
                val cr = contourRadiusAtZ(contour, pt.z) ?: continue
                if (pt.x < cr - tol) {
                    out.add(Violation(pt.z, pt.x, cr, cr - pt.x))
                }
            }
            prev = p.point
        }
        return out
    }
}
