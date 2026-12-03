package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.SpindleMode
import com.example.techcalc.cam.core.SpindleParams
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * S6 — выбор безопасных оборотов по зонам устойчивости.
 *
 * Не модуляция, а смена рабочей точки: если текущие обороты вне
 * (`VibrationResult.safeRpmRanges`), выбирается `bestRpm` из расчёта
 * вибраций. Если данных нет — техника ничего не меняет.
 */
class SafeRpmTechnique : Technique<SafeRpmTechnique.Params> {
    override val id = "s6_safe_rpm"
    override val group = TechniqueGroup.STAB
    override val displayName = "Безопасные обороты (зоны устойчивости)"
    override val parameterSpec = listOf(
        ParamSpec("marginPct", "Запас по зоне", "%", default = 5.0, min = 0.0, max = 20.0),
    )

    data class Params(var marginPct: Double = 5.0) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val vib = ctx.vibrationResult ?: return passes
        val ranges = vib.safeRpmRanges
        if (ranges.isEmpty()) return passes

        return passes.map { p ->
            val spindle = p.spindle ?: return@map p
            if (spindle.mode != SpindleMode.RPM) return@map p
            val rpm = spindle.speed
            val isSafe = ranges.any { rpm in it }
            if (isSafe) return@map p

            val target = pickNearest(rpm, ranges, params.marginPct)
            if (target <= 0.0 || target == rpm) return@map p
            p.copy(
                spindle = spindle.copy(speed = target),
                techniqueId = id,
                segmentReason = joinNote(p.segmentReason, "n ${rpm.toInt()} → ${target.toInt()} (зона устойчивости)"),
            )
        }
    }

    companion object {
        /** Выбрать ближайшие безопасные обороты (середина зоны с запасом). */
        fun chooseNearestRpm(
            rpm: Double,
            ranges: List<ClosedFloatingPointRange<Double>>,
            marginPct: Double,
        ): Double {
            val margin = marginPct / 100.0
            val candidates = ranges.mapNotNull { r ->
                val span = (r.endInclusive - r.start) * margin
                val mid = ((r.start + span) + (r.endInclusive - span)) / 2.0
                if (mid > 0.0) mid else null
            }
            return candidates.minByOrNull { kotlin.math.abs(it - rpm) } ?: 0.0
        }
    }

    private fun pickNearest(rpm: Double, ranges: List<ClosedFloatingPointRange<Double>>, marginPct: Double): Double {
        val margin = marginPct / 100.0
        val candidates = ranges.mapNotNull { r ->
            val span = (r.endInclusive - r.start) * margin
            val lo = r.start + span
            val hi = r.endInclusive - span
            val mid = (lo + hi) / 2.0
            if (mid > 0.0) mid else null
        }
        if (candidates.isEmpty()) return 0.0
        return candidates.minByOrNull { kotlin.math.abs(it - rpm) } ?: 0.0
    }

    private fun joinNote(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"

    override fun statusHint(ctx: CamContext): String? =
        if (ctx.vibrationResult?.safeRpmRanges.isNullOrEmpty()) "нет зон устойчивости (нужен расчёт вибраций)" else null
}
