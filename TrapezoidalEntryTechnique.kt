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
 * E1 — трапецеидальная подача на входе.
 * Снижает подачу первого касания (защита вершины/кромки).
 * В G71 не выражается (только через expansion), в G70 — baked.
 */
class TrapezoidalEntryTechnique : Technique<TrapezoidalEntryTechnique.Params> {
    override val id = "e1_trapezoidal_entry"
    override val group = TechniqueGroup.ENTRY
    override val displayName = "Трапецеидальная подача (вход)"
    override val parameterSpec = listOf(
        ParamSpec("entryFeedFactor", "Коэф. входа", "", default = 0.3, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.BAKED,
    )

    data class Params(var entryFeedFactor: Double = 0.3) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        var applied = false
        return passes.map { p ->
            if (!applied && (p.type is PassType.Linear || p.type is PassType.Plunge) && p.feed != null) {
                applied = true
                p.copy(
                    feed = p.feed!! * params.entryFeedFactor,
                    techniqueId = id,
                    segmentReason = "вход ${(params.entryFeedFactor * 100).toInt()}% F",
                )
            } else p
        }
    }
}
