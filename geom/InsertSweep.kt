package com.example.techcalc.cam.geom

import com.example.techcalc.cam.core.InsertSpec
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Геометрия канавочной пластины и swept-профиль съёма.
 *
 * Пластина: ширина W, радиусы углов R1 (левый) и R2 (правый), глубина CDX.
 * Swept-профиль — область, которую пластина выметает вдоль Z на заданной
 * глубине. Точный 2D-boolean в ядре не реализован, поэтому профиль строится
 * как ограничивающий полигон с фасками по R1/R2 (допуск ~0.05 мм).
 *
 * Ось X — радиус (как в Pass.point.x), Z — осевая координата.
 */
data class GrooveInsertGeometry(
    val width: Double,
    val r1: Double,
    val r2: Double,
    val cdx: Double,
) {
    init {
        require(width > 0.0) { "ширина пластины должна быть > 0" }
    }

    /** Коэффициент запаса на аппроксимацию дуг, мм. */
    companion object {
        const val TOLERANCE_MM = 0.05
    }
}

/** Преобразовать спецификацию пластины в геометрию канавки (null — не канавочная). */
fun InsertSpec.toGrooveGeometry(fallbackWidth: Double = 2.0): GrooveInsertGeometry? {
    val w = grooveWidthW?.takeIf { it > 0.0 } ?: fallbackWidth.takeIf { it > 0.0 } ?: return null
    return GrooveInsertGeometry(
        width = w,
        r1 = (grooveR1 ?: 0.0).coerceAtLeast(0.0).coerceAtMost(w / 2.0),
        r2 = (grooveR2 ?: 0.0).coerceAtLeast(0.0).coerceAtMost(w / 2.0),
        cdx = (grooveCdx ?: 0.0).coerceAtLeast(0.0),
    )
}

/**
 * Полигон пластины в сечении (x — радиус, z — ось).
 * Верх пластины — на `surfaceRadius`, низ — на `surfaceRadius - depth`.
 */
fun groovingInsertPolygon(
    g: GrooveInsertGeometry,
    surfaceRadius: Double,
    depth: Double,
    zCenter: Double = 0.0,
): Polygon2D {
    val d = depth.coerceIn(0.0, max(g.cdx, depth))
    val half = g.width / 2.0
    val r1 = g.r1.coerceAtMost(d).coerceAtMost(half)
    val r2 = g.r2.coerceAtMost(d).coerceAtMost(half)
    val top = surfaceRadius
    val bottom = surfaceRadius - d
    val left = zCenter - half
    val right = zCenter + half
    val pts = listOf(
        Polygon2D.Pt(top, left),
        Polygon2D.Pt(top, right),
        Polygon2D.Pt(top - (d - r2), right),
        Polygon2D.Pt(bottom, right - r2),
        Polygon2D.Pt(bottom, left + r1),
        Polygon2D.Pt(top - (d - r1), left),
    )
    return Polygon2D(pts)
}

/**
 * Swept-профиль: пластина, перемещённая по Z от [zFrom] до [zTo].
 * Углы на входе/выходе скруглены R1/R2. Площадь — оценка съёма.
 */
fun sweepGroove(
    g: GrooveInsertGeometry,
    zFrom: Double,
    zTo: Double,
    surfaceRadius: Double,
    depth: Double,
): Polygon2D {
    val lo = min(zFrom, zTo)
    val hi = max(zFrom, zTo)
    val left = lo - g.width / 2.0
    val right = hi + g.width / 2.0
    val d = depth.coerceIn(0.0, max(g.cdx, depth))
    val r1 = g.r1.coerceAtMost(d).coerceAtMost(max(g.width, 1e-6))
    val r2 = g.r2.coerceAtMost(d)
    val top = surfaceRadius
    val bottom = surfaceRadius - d
    val pts = listOf(
        Polygon2D.Pt(top, left),
        Polygon2D.Pt(top, right),
        Polygon2D.Pt(top - (d - r2), right),
        Polygon2D.Pt(bottom, right - r2),
        Polygon2D.Pt(bottom, left + r1),
        Polygon2D.Pt(top - (d - r1), left),
    )
    return Polygon2D(pts)
}

/** Площадь съёма swept-профиля (мм² в сечении). */
fun sweepArea(
    g: GrooveInsertGeometry,
    zFrom: Double,
    zTo: Double,
    surfaceRadius: Double,
    depth: Double,
): Double = sweepGroove(g, zFrom, zTo, surfaceRadius, depth).area

/**
 * Проверка, что swept-профиль не выходит за стенки/дно канавки.
 * Возвращает список замечаний (пусто — всё в допуске).
 */
fun checkGrooveBounds(
    sweep: Polygon2D,
    zStart: Double,
    zEnd: Double,
    targetRadius: Double,
    tolerance: Double = GrooveInsertGeometry.TOLERANCE_MM,
): List<String> {
    val issues = mutableListOf<String>()
    if (sweep.minZ < zStart - tolerance || sweep.maxZ > zEnd + tolerance) {
        issues.add(
            "sweep выходит за стенки канавки: Z ${"%.2f".format(sweep.minZ)}..${"%.2f".format(sweep.maxZ)} " +
                    "при канавке ${"%.2f".format(zStart)}..${"%.2f".format(zEnd)}"
        )
    }
    if (sweep.minX < targetRadius - tolerance) {
        issues.add(
            "sweep глубже дна канавки: X ${"%.2f".format(sweep.minX)} < ${"%.2f".format(targetRadius)}"
        )
    }
    return issues
}

/** Площадь ограничивающего прямоугольника (для сравнения с swept). */
fun boundingArea(g: GrooveInsertGeometry, zFrom: Double, zTo: Double, depth: Double): Double {
    val width = abs(zTo - zFrom) + g.width
    return width * depth
}
