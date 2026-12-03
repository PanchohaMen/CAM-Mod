package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * Q1 — spring pass: повтор чистового контура без съёма (улучшение Ra).
 * В G70 — baked (второй G70); в G71 — только expansion.
 */
class SpringPassTechnique : Technique<SpringPassTechnique.Params> {
    override val id = "q1_spring_pass"
    override val group = TechniqueGroup.QUAL
    override val displayName = "Spring pass (повтор без съёма)"
    override val parameterSpec = listOf(
        ParamSpec("springPassCount", "Число повторов", "", default = 1.0, min = 1.0, max = 3.0),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.BAKED,
        "G71" to SupportLevel.EXPAND_ONLY,
    )
    override val conflictsWith = setOf("s1_ssv", "q3_polish")

    data class Params(var springPassCount: Int = 1) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(map: Map<String, Double>): Params = Params(
        springPassCount = (map["springPassCount"] ?: defaultParams().springPassCount).toInt(),
    )

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val profile = passes.filter { it.isProfile }
        if (profile.isEmpty() || params.springPassCount <= 0) return passes

        val out = passes.toMutableList()
        repeat(params.springPassCount) {
            profile.forEach { p ->
                val reason = if (p.segmentReason.isBlank()) "spring pass" else "${p.segmentReason}; spring pass"
                out.add(p.copy(techniqueId = id, segmentReason = reason))
            }
        }
        return out
    }
}
