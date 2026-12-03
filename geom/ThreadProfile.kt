package com.example.techcalc.cam.geom

import com.example.techcalc.cam.core.ContourPoint
import kotlin.math.tan

/**
 * Стандарты резьбы: угол профиля, высота H и рабочая глубина h.
 *
 *   ISO metric / UNC — 60°, h ≈ 0.613·P;
 *   Whitworth (BSW) — 55°, h ≈ 0.640·P;
 *   NPT — 60°, усечённый профиль (~0.8·P) + конусность 1:16.
 */
enum class ThreadStandard(
    val angleDeg: Double,
    val heightCoeff: Double,
    val depthCoeff: Double,
) {
    ISO_METRIC(60.0, 0.86602540378, 0.61343),
    UNIFIED_UNC(60.0, 0.86602540378, 0.61343),
    WHITWORTH_BSW(55.0, 0.960491, 0.640327),
    NPT(60.0, 0.86602540378, 0.8),
}

/**
 * Профиль резьбы в радиусах XZ.
 */
object ThreadProfile {

    /** Коэффициент полной высоты профиля H/P для метрики/UNC. */
    const val HEIGHT_COEFF = 0.86602540378

    /** Коэффициент рабочей глубины наружной метрической резьбы h/P. */
    const val DEPTH_COEFF = 0.61343

    /** Конусность NPT 1:16 по диаметру → по радиусу 1:32 на мм. */
    const val NPT_RADIUS_TAPER_PER_MM = 1.0 / 32.0

    fun threadHeight(pitch: Double, standard: ThreadStandard = ThreadStandard.ISO_METRIC): Double =
        standard.heightCoeff * pitch

    fun threadDepth(pitch: Double, standard: ThreadStandard = ThreadStandard.ISO_METRIC): Double =
        standard.depthCoeff * pitch

    fun minorRadius(
        majorRadius: Double,
        pitch: Double,
        standard: ThreadStandard = ThreadStandard.ISO_METRIC,
    ): Double = (majorRadius - threadDepth(pitch, standard)).coerceAtLeast(0.0)

    /**
     * Профиль одной впадины (один шаг).
     *
     * @param taperRadiusPerMm конусность по радиусу (для NPT ≈ 1/32).
     *   Для метрики/UNC/BSW = 0.
     */
    fun oneTooth(
        majorRadius: Double,
        pitch: Double,
        standard: ThreadStandard = ThreadStandard.ISO_METRIC,
        taperRadiusPerMm: Double = 0.0,
    ): List<ContourPoint> {
        require(pitch > 0.0) { "pitch must be > 0" }
        val h = threadDepth(pitch, standard)
        val halfPitch = pitch / 2.0
        val flankZ = h * tan(Math.toRadians(standard.angleDeg / 2.0))

        fun majorAt(z: Double): Double = majorRadius + taperRadiusPerMm * z
        fun minorAt(z: Double): Double = (majorAt(z) - h).coerceAtLeast(0.0)

        val z0 = -halfPitch
        val z1 = -halfPitch + flankZ
        val z2 = halfPitch - flankZ
        val z3 = halfPitch
        return listOf(
            ContourPoint(majorAt(z0), z0),
            ContourPoint(minorAt(z1), z1),
            ContourPoint(minorAt(z2), z2),
            ContourPoint(majorAt(z3), z3),
        )
    }
}
