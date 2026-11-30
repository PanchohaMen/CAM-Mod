package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * C3 — выдержка G04 для надлома стружки.
 *
 * Вставляется после каждого N-го режущего прохода. Обороты → миллисекунды
 * пересчитываются в постпроцессоре по локальным n (при CSS — по диаметру).
 * В G75 паузы нет (только простые перемещения), в G83/G84 — нативно (P).
 */
class DwellChipTechnique : Technique<DwellChipTechnique.Params> {
    override val id = "c3_dwell"
    override val group = TechniqueGroup.CHIP
    override val displayName = "Выдержка G04 (надлом)"
    override val parameterSpec = listOf(
        ParamSpec("dwellRevolutions", "Выдержка", "об", default = 2.0, min = 0.5, max = 5.0),
        ParamSpec("everyNPasses", "Каждый N-й проход", "", default = 3.0, min = 1.0, max = 20.0),
    )
    override val cycleSupport = mapOf(
        "G83" to SupportLevel.NATIVE,
        "G84" to SupportLevel.NATIVE,
        "G75" to SupportLevel.EXPAND_ONLY,
        "G71" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var dwellRevolutions: Double = 2.0,
        var everyNPasses: Int = 3,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        if (params.everyNPasses <= 0 || params.dwellRevolutions <= 0.0) return passes
        val out = mutableListOf<Pass>()
        var cutIndex = 0
        for (p in passes) {
            out.add(p)
            if (p.type is PassType.Linear || p.type is PassType.Plunge) {
                cutIndex++
                if (cutIndex % params.everyNPasses == 0) {
                    out.add(
                        Pass(
                            type = PassType.Dwell,
                            point = p.point,
                            spindle = p.spindle,
                            dwellRevs = params.dwellRevolutions,
                            techniqueId = id,
                            segmentReason = "выдержка ${params.dwellRevolutions} об",
                        )
                    )
                }
            }
        }
        return out
    }
}
