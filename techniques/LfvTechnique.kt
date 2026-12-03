package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.Modulation
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * C5 — LFV: модуляция подачи (приближённая реализация).
 *
 * Настоящее LFV требует опции стойки с синхронизацией по энкодеру.
 * Здесь — периодическое снижение подачи; дробление не гарантируется.
 * Техника обязана предупреждать об этом (см. segmentReason).
 */
class LfvTechnique : Technique<LfvTechnique.Params> {
    override val id = "c5_lfv"
    override val group = TechniqueGroup.CHIP
    override val displayName = "LFV (модуляция подачи, прибл.)"
    override val parameterSpec = listOf(
        ParamSpec("amplitudeMm", "Амплитуда подачи", "мм", default = 0.02, min = 0.005, max = 0.1),
        ParamSpec("cyclesPerRev", "Циклов на оборот", "", default = 4.0, min = 2.0, max = 12.0),
    )
    override val conflictsWith = setOf("s1_ssv")
    override val modulationSegmentsPerRev = 4

    data class Params(
        var amplitudeMm: Double = 0.02,
        var cyclesPerRev: Double = 4.0,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(map: Map<String, Double>): Params = Params(
        amplitudeMm = map["amplitudeMm"] ?: defaultParams().amplitudeMm,
        cyclesPerRev = map["cyclesPerRev"] ?: defaultParams().cyclesPerRev,
    )

    override fun statusHint(ctx: CamContext): String? =
        "приближённая LFV (без опции стойки гарантированного дробления нет)"

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val note = "LFV ${params.amplitudeMm} мм × ${params.cyclesPerRev}/об (приближённо)"
        return passes.map { p ->
            val isCut = (p.type is PassType.Linear || p.type is PassType.Plunge) && !p.isProfile
            if (isCut) {
                p.copy(
                    feedModulation = Modulation(
                        amplitude = params.amplitudeMm,
                        cyclesPerRev = params.cyclesPerRev,
                    ),
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                )
            } else p
        }
    }
}
