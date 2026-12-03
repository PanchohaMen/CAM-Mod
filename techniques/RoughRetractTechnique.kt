package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.RetractSpec
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * RETRACT — отскок с высотой и углом.
 *
 * Угол отсчитывается от радиального направления наружу в сторону +Z.
 * Угол НЕ выражается ни в G71, ни в G75 — только простыми перемещениями.
 */
class RoughRetractTechnique : Technique<RoughRetractTechnique.Params> {
    override val id = "retract_angled"
    override val group = TechniqueGroup.RETRACT
    override val displayName = "Отскок с углом"
    override val parameterSpec = listOf(
        ParamSpec("height", "Высота отскока", "мм", default = 1.0, min = 0.05, max = 10.0),
        ParamSpec("angleDeg", "Угол отскока", "°", default = 45.0, min = 0.0, max = 90.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G75" to SupportLevel.NATIVE,
        "G83" to SupportLevel.NATIVE,
    )

    data class Params(
        var height: Double = 1.0,
        var angleDeg: Double = 45.0,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> =
        passes.map { p ->
            if (p.type is PassType.Linear || p.type is PassType.Plunge) {
                val note = "отскок ${params.height} мм @ ${params.angleDeg}°"
                val reason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note"
                p.copy(
                    retract = RetractSpec(height = params.height, angleDeg = params.angleDeg),
                    techniqueId = id,
                    segmentReason = reason,
                )
            } else p
        }
}
