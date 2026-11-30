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
 * E2 — рамповое врезание под углом.
 * Снижает радиальную силу на нежёстких деталях за счёт угла входа.
 * В G71 (тип I) не выражается; в G70 — baked (угол A в кадре).
 */
class RampEntryTechnique : Technique<RampEntryTechnique.Params> {
    override val id = "e2_ramp_entry"
    override val group = TechniqueGroup.ENTRY
    override val displayName = "Рамповое врезание"
    override val parameterSpec = listOf(
        ParamSpec("rampAngleDeg", "Угол рампы", "°", default = 5.0, min = 2.0, max = 15.0),
        ParamSpec("rampFeedFactor", "Коэф. подачи", "", default = 0.5, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.BAKED,
    )

    data class Params(
        var rampAngleDeg: Double = 5.0,
        var rampFeedFactor: Double = 0.5,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        var applied = false
        return passes.map { p ->
            if (!applied && (p.type is PassType.Linear || p.type is PassType.Plunge) && p.feed != null) {
                applied = true
                val note = "рампа ${params.rampAngleDeg}° (F×${params.rampFeedFactor})"
                p.copy(
                    feed = p.feed!! * params.rampFeedFactor,
                    angleDeg = params.rampAngleDeg,
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                )
            } else p
        }
    }
}
