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
import kotlin.math.hypot

/**
 * C4 — переменный (затухающий) пек.
 *
 * Первый пек `firstPeck`, каждый следующий уменьшается на `decayFactor`
 * с полом `minPeck`. Дробит длинный ход; в циклах не выражается —
 * только простые перемещения (G83 требует постоянный Q).
 */
class VariablePeckTechnique : Technique<VariablePeckTechnique.Params> {
    override val id = "c4_variable_peck"
    override val group = TechniqueGroup.CHIP
    override val displayName = "Переменный пек (затухающий)"
    override val parameterSpec = listOf(
        ParamSpec("firstPeck", "Первый пек", "мм", default = 5.0, min = 0.5, max = 30.0),
        ParamSpec("decayFactor", "Коэффициент затухания", "", default = 0.8, min = 0.5, max = 0.95),
        ParamSpec("minPeck", "Мин. пек", "мм", default = 1.5, min = 0.2, max = 10.0),
        ParamSpec("retractHeight", "Высота отскока", "мм", default = 1.0, min = 0.05, max = 10.0),
    )
    override val cycleSupport = mapOf(
        "G83" to SupportLevel.EXPAND_ONLY,
        "G75" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var firstPeck: Double = 5.0,
        var decayFactor: Double = 0.8,
        var minPeck: Double = 1.5,
        var retractHeight: Double = 1.0,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val out = mutableListOf<Pass>()
        var cur = Point(0.0, 0.0)
        for (p in passes) {
            val isCut = p.type is PassType.Linear || p.type is PassType.Plunge
            if (isCut) {
                out.addAll(split(cur, p, params))
            } else {
                out.add(p)
            }
            if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge) {
                cur = p.point
            }
        }
        return out
    }

    private fun split(from: Point, p: Pass, params: Params): List<Pass> {
        val dx = p.point.x - from.x
        val dz = p.point.z - from.z
        val total = hypot(dx, dz)
        if (total <= params.minPeck + 1e-9) return listOf(p)

        val out = mutableListOf<Pass>()
        var travelled = 0.0
        var peck = params.firstPeck.coerceAtLeast(params.minPeck)
        var index = 0

        while (travelled < total - 1e-9) {
            val step = peck.coerceAtMost(total - travelled)
            travelled += step
            index++
            val t = travelled / total
            val pt = Point(from.x + dx * t, from.z + dz * t)
            out.add(
                p.copy(
                    point = pt,
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) "пек $index ($step мм)"
                    else "${p.segmentReason}; пек $index ($step мм)",
                )
            )
            if (travelled < total - 1e-9) {
                out.add(
                    Pass(
                        type = PassType.Retract,
                        point = Point(pt.x + params.retractHeight, pt.z),
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "отскок после пека $index",
                    )
                )
                out.add(
                    Pass(
                        type = PassType.Rapid,
                        point = pt,
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "возврат к забою",
                    )
                )
            }
            peck = (peck * params.decayFactor).coerceAtLeast(params.minPeck)
        }
        return out
    }
}

/**
 * C6 — микрореверс Z в конце черновых проходов (подлом стружки без отвода).
 */
class MicroReverseTechnique : Technique<MicroReverseTechnique.Params> {
    override val id = "c6_micro_reverse"
    override val group = TechniqueGroup.CHIP
    override val displayName = "Микрореверс Z (подлом стружки)"
    override val parameterSpec = listOf(
        ParamSpec("microReverseZmm", "Ход реверса", "мм", default = 0.1, min = 0.02, max = 0.5),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G75" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var microReverseZmm: Double = 0.1) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val out = mutableListOf<Pass>()
        for ((i, p) in passes.withIndex()) {
            out.add(p)
            val isRoughCut = p.type is PassType.Linear && p.feed != null && !p.isProfile
            val nextIsRapid = passes.getOrNull(i + 1)?.type is PassType.Rapid
            if (isRoughCut && nextIsRapid) {
                out.add(
                    Pass(
                        type = PassType.Linear,
                        point = Point(p.point.x, p.point.z + params.microReverseZmm),
                        feed = p.feed,
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "микрореверс Z +${params.microReverseZmm}",
                    )
                )
            }
        }
        return out
    }
}
