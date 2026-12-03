package com.example.techcalc.cam.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Точка контура в CAM-системе: x — РАДИУС, z — осевая координата.
 *
 * Внутренняя конвенция CAM: X всегда в радиусе (совпадает с Pass.point).
 * Конверсия в диаметр выполняется постпроцессором (NCGenerator.xOut).
 */
data class ContourPoint(val x: Double, val z: Double)

/**
 * Сегмент контура — прямая или дуга.
 * Все координаты в радиусах по X.
 */
sealed class ContourSegment {
    abstract val start: ContourPoint
    abstract val end: ContourPoint

    /** Прямолинейный сегмент. */
    data class Line(
        override val start: ContourPoint,
        override val end: ContourPoint,
    ) : ContourSegment()

    /**
     * Дуговой сегмент.
     * @param center центр дуги
     * @param radius радиус дуги (мм, в плоскости XZ)
     * @param clockwise направление обхода (true = G02, false = G03)
     */
    data class Arc(
        override val start: ContourPoint,
        override val end: ContourPoint,
        val center: ContourPoint,
        val radius: Double,
        val clockwise: Boolean,
    ) : ContourSegment() {
        val startAngle: Double get() = atan2(start.z - center.z, start.x - center.x)
        val sweep: Double
            get() {
                var delta = atan2(end.z - center.z, end.x - center.x) - startAngle
                if (clockwise) {
                    while (delta > 0.0) delta -= 2.0 * Math.PI
                    while (delta < -2.0 * Math.PI) delta += 2.0 * Math.PI
                } else {
                    while (delta < 0.0) delta += 2.0 * Math.PI
                    while (delta > 2.0 * Math.PI) delta -= 2.0 * Math.PI
                }
                return delta
            }

        /** Лежит ли точка дуги на угле. */
        fun containsAngle(angle: Double): Boolean {
            var a = angle - startAngle
            val sw = sweep
            if (sw >= 0.0) {
                while (a < 0.0) a += 2.0 * Math.PI
                while (a > 2.0 * Math.PI) a -= 2.0 * Math.PI
                return a <= sw + 1e-9
            } else {
                while (a > 0.0) a -= 2.0 * Math.PI
                while (a < -2.0 * Math.PI) a += 2.0 * Math.PI
                return a >= sw - 1e-9
            }
        }
    }

    val minX: Double get() = minOf(start.x, end.x)
    val maxX: Double get() = maxOf(start.x, end.x)
    val minZ: Double get() = minOf(start.z, end.z)
    val maxZ: Double get() = maxOf(start.z, end.z)
}

/**
 * Нейтральный контур детали (упорядоченные сегменты).
 */
class CamContour(
    val segments: List<ContourSegment>,
    val isClosed: Boolean = false,
) {
    val minRadius: Double
        get() = segments.minOfOrNull { seg ->
            if (seg is ContourSegment.Arc) minOf(seg.minX, seg.center.x - seg.radius)
            else seg.minX
        } ?: 0.0

    val maxRadius: Double
        get() = segments.maxOfOrNull { seg ->
            if (seg is ContourSegment.Arc) maxOf(seg.maxX, seg.center.x + seg.radius)
            else seg.maxX
        } ?: 0.0

    companion object {
        /** Построить контур из ломаной (прямые сегменты). */
        fun fromPolyline(points: List<ContourPoint>, closed: Boolean = false): CamContour {
            val segs = mutableListOf<ContourSegment>()
            for (i in 0 until points.size - 1) {
                segs.add(ContourSegment.Line(points[i], points[i + 1]))
            }
            if (closed && points.size > 2) {
                segs.add(ContourSegment.Line(points.last(), points.first()))
            }
            return CamContour(segs, closed)
        }
    }

    /**
     * Эквидистанта контура (CAM-сторонняя компенсация радиуса rε).
     *
     * @param distance смещение перпендикулярно наружу (в радиусах X).
     *        Для типового точения (движение в сторону −Z) «наружу» = +X.
     *                Дуги сохраняются дугами: центр тот же, радиус сдвигается.
     */
    fun offset(distance: Double): CamContour {
        if (kotlin.math.abs(distance) < 1e-12) return this
        val out = mutableListOf<ContourSegment>()
        for (seg in segments) {
            when (seg) {
                is ContourSegment.Line -> {
                    val dx = seg.end.x - seg.start.x
                    val dz = seg.end.z - seg.start.z
                    val len = kotlin.math.hypot(dx, dz)
                    if (len < 1e-12) continue
                    val nx = -dz / len
                    val nz = dx / len
                    out.add(
                        ContourSegment.Line(
                            ContourPoint(seg.start.x + nx * distance, seg.start.z + nz * distance),
                            ContourPoint(seg.end.x + nx * distance, seg.end.z + nz * distance),
                        )
                    )
                }

                is ContourSegment.Arc -> {
                    // Центр дуги не смещается, меняется радиус.
                    // Определяем направление через вектор от центра к старту и направление обхода.
                    // Вертикальная дуга (dx=0) корректно обрабатывается через dz.
                    val dx = seg.start.x - seg.center.x
                    val dz = seg.start.z - seg.center.z
                    val outward = if (seg.clockwise) {
                        if (dz >= 0) -1.0 else 1.0
                    } else {
                        if (dz >= 0) 1.0 else -1.0
                    }
                    val newRadius = (seg.radius + distance * outward).coerceAtLeast(1e-6)
                    val scale = newRadius / seg.radius
                    val s = ContourPoint(
                        seg.center.x + (seg.start.x - seg.center.x) * scale,
                        seg.center.z + (seg.start.z - seg.center.z) * scale,
                    )
                    val e = ContourPoint(
                        seg.center.x + (seg.end.x - seg.center.x) * scale,
                        seg.center.z + (seg.end.z - seg.center.z) * scale,
                    )
                    out.add(
                        ContourSegment.Arc(
                            start = s,
                            end = e,
                            center = seg.center,
                            radius = newRadius,
                            clockwise = seg.clockwise,
                        )
                    )
                }
            }
        }
        return CamContour(out, isClosed)
    }
}

/**
 * Пересечение горизонтальной линии x = const с контуром.
 *
 * Используется для черновых проходов: на каждом радиусе X_i находим
 * точку контура, до которой нужно вести резец.
 *
 * Математика зеркалит IntersectionEngine редактора контура
 * (line-line / line-arc), но работает на нейтральном CamContour.
 */
object ContourIntersection {

    /** Все пересечения линии x = radius со всеми сегментами контура. */
    fun withHorizontal(radius: Double, contour: CamContour): List<ContourPoint> {
        val result = mutableListOf<ContourPoint>()
        for (seg in contour.segments) {
            when (seg) {
                is ContourSegment.Line -> {
                    val dx = seg.end.x - seg.start.x
                    if (abs(dx) < 1e-12) {
                        // Вертикальный сегмент совпадает с линией x=radius целиком:
                        // добавляем оба конца, чтобы rightmostZ и leftmostZ были верны.
                        if (abs(radius - seg.start.x) < 1e-9) {
                            result.add(ContourPoint(radius, seg.start.z))
                            result.add(ContourPoint(radius, seg.end.z))
                        }
                    } else {
                        lineAtX(seg, radius)?.let { result.add(it) }
                    }
                }

                is ContourSegment.Arc -> arcAtX(seg, radius).forEach { result.add(it) }
            }
        }
        return result
    }

    /**
     * Для наружного точения: максимальная Z среди пересечений на радиусе.
     * Это правый (ближний к оператору) край материала при данном X.
     */
    fun rightmostZ(radius: Double, contour: CamContour): Double? =
        withHorizontal(radius, contour).maxOfOrNull { it.z }

    /**
     * Для внутреннего точения (расточка): минимальная Z среди пересечений на радиусе.
     * Это левый (дальний от оператора) край детали при данном X.
     */
    fun leftmostZ(radius: Double, contour: CamContour): Double? =
        withHorizontal(radius, contour).minOfOrNull { it.z }

    private fun lineAtX(seg: ContourSegment.Line, x: Double): ContourPoint? {
        val dx = seg.end.x - seg.start.x
        val dz = seg.end.z - seg.start.z
        if (abs(dx) < 1e-12) {
            // Сегмент лежит на вертикали x = const: пересечение с горизонталью
            // существует только при совпадении x, крайняя точка — с максимальным Z.
            return if (abs(x - seg.start.x) < 1e-9) {
                ContourPoint(x, maxOf(seg.start.z, seg.end.z))
            } else null
        }
        val t = (x - seg.start.x) / dx
        if (t < -1e-9 || t > 1.0 + 1e-9) return null
        return ContourPoint(x, seg.start.z + t * dz)
    }

    private fun arcAtX(seg: ContourSegment.Arc, x: Double): List<ContourPoint> {
        val dx = x - seg.center.x
        val r = seg.radius
        if (abs(dx) > r + 1e-9) return emptyList()
        val dz = sqrt((r * r - dx * dx).coerceAtLeast(0.0))
        val candidates = listOf(
            ContourPoint(x, seg.center.z + dz),
            ContourPoint(x, seg.center.z - dz),
        )
        return candidates.filter { p ->
            val ang = atan2(p.z - seg.center.z, p.x - seg.center.x)
            seg.containsAngle(ang)
        }
    }
}
