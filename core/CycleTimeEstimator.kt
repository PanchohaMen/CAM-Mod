package com.example.techcalc.cam.core

import com.example.techcalc.cam.nc.CycleExpander
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Физическая оценка времени цикла по нейтральным проходам.
 *
 * Для резания: t = 60 · L / (f · n), где L — длина хода (мм),
 * f — мм/об, n — об/мин. Для CSS n пересчитывается из Vc и диаметра.
 * Для быстрых ходов используется maxRapid профиля станка.
 */
data class CycleTimeBreakdown(
    val cuttingSeconds: Double,
    val rapidSeconds: Double,
    val dwellSeconds: Double,
    val toolChangeSeconds: Double,
) {
    val totalSeconds: Double get() = cuttingSeconds + rapidSeconds + dwellSeconds + toolChangeSeconds
}

object CycleTimeEstimator {

    fun estimate(passes: List<Pass>, profile: MachineProfile): CycleTimeBreakdown {
        var cutting = 0.0
        var rapid = 0.0
        var dwell = 0.0
        var toolChange = 0.0

        var prevX = 0.0
        var prevZ = 0.0

        // Консервативная оценка CSS: обороты берём на НАИБОЛЬШЕМ диаметре
        // программы (там n минимально → время максимально).
        val cssDiameter = passes.mapNotNull { (2.0 * it.point.x).takeIf { d -> d > 0.0 } }.maxOrNull()

        for (p in passes) {
            // Нативный цикл G94 — разложить на 4 хода (Z→X→Z→X), иначе
            // время занижено (один «линейный» ход вместо прямоугольника).
            if (p.cycleSpec is CycleSpec.FaceG94) {
                val moves = CycleExpander.expandFaceG94(prevX, prevZ, p.point.x, p.point.z, p.feed ?: 0.2)
                var lx = prevX
                var lz = prevZ
                for (mv in moves) {
                    val d = hypot(mv.x - lx, mv.z - lz)
                    if (mv.rapid) rapid += rapidSeconds(d, profile)
                    else cutting += cuttingSeconds(d, p, cssDiameter, profile)
                    lx = mv.x
                    lz = mv.z
                }
                prevX = lx
                prevZ = lz
                continue
            }

            val dist = moveDistance(p, prevX, prevZ)
            when (p.type) {
                is PassType.Rapid -> rapid += rapidSeconds(dist, profile)

                is PassType.Linear,
                is PassType.Plunge,
                is PassType.Retract,
                is PassType.EntryRamp,
                is PassType.ExitRamp -> cutting += cuttingSeconds(dist, p, cssDiameter, profile)

                is PassType.Arc -> {
                    val arcLen = p.arc?.let { abs(it.radius) * PI } ?: dist
                    cutting += cuttingSeconds(arcLen, p, cssDiameter, profile)
                }

                is PassType.Dwell -> {
                    val revs = p.dwellRevs ?: 0.0
                    val rpm = spindleRpm(passes.firstNotNullOfOrNull { it.spindle }, 2.0 * p.point.x, profile)
                    if (rpm > 0 && revs > 0) dwell += revs * 60.0 / rpm
                }

                is PassType.ToolChange -> toolChange += 5.0
                else -> Unit
            }
            prevX = p.point.x
            prevZ = p.point.z
        }

        return CycleTimeBreakdown(cutting, rapid, dwell, toolChange)
    }

    /** Длина хода с учётом маски осей (одноосевые подъезд/отвод — не гипотенуза). */
    private fun moveDistance(p: Pass, prevX: Double, prevZ: Double): Double {
        val dx = if (p.axis != AxisMask.Z_ONLY) p.point.x - prevX else 0.0
        val dz = if (p.axis != AxisMask.X_ONLY) p.point.z - prevZ else 0.0
        return hypot(dx, dz)
    }

    private fun rapidSeconds(distanceMm: Double, profile: MachineProfile): Double =
        if (profile.capabilities.maxRapid > 0.0) distanceMm * 60.0 / profile.capabilities.maxRapid else 0.0

    private fun cuttingSeconds(distanceMm: Double, p: Pass, cssDiameter: Double?, profile: MachineProfile): Double {
        val feed = p.feed ?: return 0.0
        if (feed <= 0.0 || distanceMm <= 0.0) return 0.0
        val rpm = spindleRpm(p.spindle, cssDiameter ?: (2.0 * p.point.x), profile)
        if (rpm <= 0.0) return 0.0
        return distanceMm * 60.0 / (feed * rpm)
    }

    private fun spindleRpm(spindle: SpindleParams?, diameterMm: Double, profile: MachineProfile): Double {
        if (spindle == null) return 1000.0
        return when (spindle.mode) {
            SpindleMode.RPM -> spindle.speed
            SpindleMode.CSS -> {
                val nRaw = if (diameterMm > 0.0) spindle.speed * 1000.0 / (PI * diameterMm) else 0.0
                val clamp = profile.capabilities.maxRPM
                if (clamp > 0 && nRaw > clamp) clamp.toDouble() else nRaw
            }
        }
    }
}
