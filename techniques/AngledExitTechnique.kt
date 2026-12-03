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
 * X2 — контролируемый отрыв под углом 5–10°.
 * Защищает кромку при выходе из материала. В G70 — baked, в G71 — только expansion.
 */
class AngledExitTechnique : Technique<AngledExitTechnique.Params> {
    override val id = "x2_angled_exit"
    override val group = TechniqueGroup.EXIT
    override val displayName = "Контролируемый отрыв под углом"
    override val parameterSpec = listOf(
        ParamSpec("exitAngleDeg", "Угол отрыва", "°", default = 7.0, min = 5.0, max = 10.0),
        ParamSpec("exitFeedFactor", "Коэф. подачи на выходе", "", default = 0.3, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.BAKED,
        "G71" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var exitAngleDeg: Double = 7.0,
        var exitFeedFactor: Double = 0.3,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val lastCut = passes.indexOfLast { (it.type is PassType.Linear || it.type is PassType.Plunge) && it.feed != null }
        if (lastCut < 0) return passes
        return passes.mapIndexed { i, p ->
            if (i == lastCut) {
                val note = "отрыв ${params.exitAngleDeg}° (F×${params.exitFeedFactor})"
                p.copy(
                    feed = p.feed!! * params.exitFeedFactor,
                    angleDeg = params.exitAngleDeg,
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                )
            } else p
        }
    }
}
