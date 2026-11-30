package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.Modulation
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * S1 — SSV: модуляция оборотов для подавления дребезга.
 *
 * Только черновая (не трогаем isProfile). Запрещена на резьбе.
 * Требует G97 на модулируемом участке; при CSS — отказ (см. TechniqueChecks).
 */
class SsvTechnique : Technique<SsvTechnique.Params> {
    override val id = "s1_ssv"
    override val group = TechniqueGroup.STAB
    override val displayName = "SSV (модуляция оборотов)"
    override val parameterSpec = listOf(
        ParamSpec("amplitudePct", "Амплитуда", "%", default = 10.0, min = 5.0, max = 15.0),
        ParamSpec("frequencyHz", "Частота", "Гц", default = 0.5, min = 0.3, max = 1.5),
    )
    override val forbiddenOn = setOf(OperationType.Threading)

    override fun applicability(ctx: CamContext, params: Params): com.example.techcalc.cam.core.ApplicabilityResult =
        if (ctx.cutting.speedMode) {
            com.example.techcalc.cam.core.ApplicabilityResult.NotApplicable(
                "SSV требует G97 (постоянные обороты); при CSS (V=const) недоступна",
            )
        } else com.example.techcalc.cam.core.ApplicabilityResult.Applicable

    data class Params(
        var amplitudePct: Double = 10.0,
        var frequencyHz: Double = 0.5,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val note = "SSV ±${params.amplitudePct}% ${params.frequencyHz} Гц"
        return passes.map { p ->
            val isRoughCut = (p.type is PassType.Linear || p.type is PassType.Plunge) &&
                    !p.isProfile && p.spindle != null
            if (isRoughCut) {
                p.copy(
                    spindleModulation = Modulation(
                        amplitude = params.amplitudePct,
                        frequencyHz = params.frequencyHz,
                    ),
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                )
            } else p
        }
    }
}
