package com.example.techcalc.cam.geom

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Простой 2D-полигон в плоскости (x, z) для геометрических проверок CAM.
 * Точки задаются по порядку обхода; замыкание — неявное.
 */
class Polygon2D(val points: List<Pt>) {

    data class Pt(val x: Double, val z: Double)

    /** Ориентированная площадь (знак = направление обхода: >0 — CCW). */
    val signedArea: Double
        get() {
            var s = 0.0
            for (i in points.indices) {
                val a = points[i]
                val b = points[(i + 1) % points.size]
                s += a.x * b.z - b.x * a.z
            }
            return s / 2.0
        }

    val area: Double get() = abs(signedArea)

    val isClockwise: Boolean get() = signedArea < 0.0

    val minX: Double get() = points.minOf { it.x }
    val maxX: Double get() = points.maxOf { it.x }
    val minZ: Double get() = points.minOf { it.z }
    val maxZ: Double get() = points.maxOf { it.z }

    fun contains(p: Pt): Boolean {
        if (points.size < 3) return false
        var inside = false
        var j = points.size - 1
        for (i in points.indices) {
            val a = points[i]
            val b = points[j]
            if (((a.z > p.z) != (b.z > p.z)) &&
                (p.x < (b.x - a.x) * (p.z - a.z) / (b.z - a.z) + a.x)
            ) {
                inside = !inside
            }
            j = i
        }
        return inside
    }

    fun bounds(): DoubleArray = doubleArrayOf(minX, maxX, minZ, maxZ)

    fun translated(dx: Double, dz: Double): Polygon2D =
        Polygon2D(points.map { Pt(it.x + dx, it.z + dz) })

    /** Пересечение ограничивающих рамок (быстрая грубая проверка). */
    fun boundsIntersect(other: Polygon2D): Boolean =
        max(minX, other.minX) <= min(maxX, other.maxX) &&
                max(minZ, other.minZ) <= min(maxZ, other.maxZ)

    companion object {
        fun rectangle(x0: Double, z0: Double, x1: Double, z1: Double): Polygon2D =
            Polygon2D(listOf(Pt(x0, z0), Pt(x1, z0), Pt(x1, z1), Pt(x0, z1)))
    }
}
