package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup
import kotlin.math.abs

/**
 * S2 — чередование направления проходов (serpentine).
 *
 * Каждый второй черновой рез меняет направление: резание идёт от торца
 * к патрону вместо «патрон → торец». Распределяет износ по обеим кромкам
 * и частично компенсирует отжим.
 *
 * Безопасность: направление меняется ТОЛЬКО если после реза идёт быстрый
 * ход (отвод). Иначе последующая геометрия была бы нарушена. Абсолютные
 * координаты быстрых ходов сохраняются, поэтому позиция после реверса
 * остаётся корректной.
 *
 * В циклах не выражается (G71 задаёт направление сам) — EXPAND_ONLY.
 */
class AlternateDirectionTechnique : Technique<AlternateDirectionTechnique.Params> {
    override val id = "s2_alternate_direction"
    override val group = TechniqueGroup.STAB
    override val displayName = "Чередование направления проходов"
    override val parameterSpec = listOf(
        ParamSpec("alternateEvery", "Менять каждый N-й проход", "", default = 2.0, min = 1.0, max = 4.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G72" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var alternateEvery: Int = 2) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        if (params.alternateEvery <= 0) return passes
        val out = mutableListOf<Pass>()
        var prev = Point(0.0, 0.0)
        var cutIndex = 0

        for ((i, p) in passes.withIndex()) {
            val isCut = p.type is PassType.Linear && p.feed != null && !p.isProfile
            val followedByRapid = passes.getOrNull(i + 1)?.type is PassType.Rapid

            if (isCut && followedByRapid) {
                cutIndex++
                if (cutIndex % params.alternateEvery == 0) {
                    // Реверс: сначала быстрый ход к концу реза, затем рез обратно.
                    val end = p.point
                    out.add(
                        Pass(
                            type = PassType.Rapid,
                            point = end,
                            spindle = p.spindle,
                            techniqueId = id,
                            segmentReason = "реверс: подвод к торцу",
                        )
                    )
                    out.add(
                        p.copy(
                            point = prev,
                            techniqueId = id,
                            segmentReason = join(p.segmentReason, "реверс направления"),
                        )
                    )
                    prev = prev
                    continue
                }
            }

            out.add(p)
            if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge) {
                prev = p.point
            }
        }
        return out
    }

    private fun join(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"
}

/**
 * C7 — вытеснение стружки направлением резания.
 *
 * Меняет направление продольных (фланговых) ходов так, чтобы стружка
 * уходила в сторону свежего металла, а не в прорезанную канавку.
 * Применяется к канавочным стратегиям; в G75 не выражается.
 */
class ChipFlowTechnique : Technique<ChipFlowTechnique.Params> {
    override val id = "c7_chip_flow"
    override val group = TechniqueGroup.CHIP
    override val displayName = "Направление схода стружки"
    override val parameterSpec = listOf(
        ParamSpec("towardFreshMetal", "1 = к свежему металлу", "", default = 1.0, min = 0.0, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G75" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var towardFreshMetal: Boolean = true) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        if (!params.towardFreshMetal) return passes
        val out = mutableListOf<Pass>()
        var prev = Point(0.0, 0.0)

        for ((i, p) in passes.withIndex()) {
            val isFlank = p.type is PassType.Linear && p.feed != null &&
                    abs(p.point.z - prev.z) > abs(p.point.x - prev.x)
            val followedByRapid = passes.getOrNull(i + 1)?.type is PassType.Rapid

            if (isFlank && followedByRapid) {
                val end = p.point
                out.add(
                    Pass(
                        type = PassType.Rapid,
                        point = end,
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "стружка: подвод к флангу",
                    )
                )
                out.add(
                    p.copy(
                        point = prev,
                        techniqueId = id,
                        segmentReason = join(p.segmentReason, "стружка к свежему металлу"),
                    )
                )
                continue
            }

            out.add(p)
            if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge) {
                prev = p.point
            }
        }
        return out
    }

    private fun join(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"
}
