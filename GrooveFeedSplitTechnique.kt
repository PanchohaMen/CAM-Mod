package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup
import kotlin.math.abs

/**
 * Q5 — разные подачи на флангах и дне канавки.
 *
 * Дно — это врезание (Plunge), фланги — продольные ходы (Linear).
 * В G75 цикле раздельные подачи не выражаются (только expansion).
 */
class GrooveFeedSplitTechnique : Technique<GrooveFeedSplitTechnique.Params> {
    override val id = "q5_groove_feed_split"
    override val group = TechniqueGroup.QUAL
    override val displayName = "Разные подачи фланг/дно"
    override val parameterSpec = listOf(
        ParamSpec("flankFeedFactor", "Подача флангов", "", default = 0.7, min = 0.1, max = 1.0),
        ParamSpec("bottomFeedFactor", "Подача дна", "", default = 0.5, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G75" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var flankFeedFactor: Double = 0.7,
        var bottomFeedFactor: Double = 0.5,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        var prevX = 0.0
        var prevZ = 0.0
        return passes.map { p ->
            val out = when {
                p.type is PassType.Plunge && p.feed != null -> {
                    val note = "дно F×${params.bottomFeedFactor}"
                    p.copy(
                        feed = p.feed!! * params.bottomFeedFactor,
                        techniqueId = id,
                        segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                    )
                }

                p.type is PassType.Linear && p.feed != null &&
                        abs(p.point.z - prevZ) > abs(p.point.x - prevX) -> {
                    val note = "фланг F×${params.flankFeedFactor}"
                    p.copy(
                        feed = p.feed!! * params.flankFeedFactor,
                        techniqueId = id,
                        segmentReason = if (p.segmentReason.isBlank()) note else "${p.segmentReason}; $note",
                    )
                }

                else -> p
            }
            prevX = p.point.x
            prevZ = p.point.z
            out
        }
    }
}
