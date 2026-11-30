package com.example.techcalc.cam.techniques

import com.example.techcalc.RoughnessCalc
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * Q4 — подача под требуемую Ra.
 *
 * Обратная задача решается численно поверх существующего RoughnessCalc:
 * бинарный поиск подачи, при которой Ra_реал не превышает целевое значение.
 * Физика НЕ дублируется — вызывается единственный модуль шероховатости.
 */
class FeedForRaTechnique : Technique<FeedForRaTechnique.Params> {
    override val id = "q4_feed_for_ra"
    override val group = TechniqueGroup.QUAL
    override val displayName = "Подача под Ra"
    override val parameterSpec = listOf(
        ParamSpec("targetRa", "Требуемая Ra", "мкм", default = 1.6, min = 0.1, max = 12.5),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.BAKED,
        "G71" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var targetRa: Double = 1.6) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        if (params.targetRa <= 0.0) return passes
        val feed = solveFeed(ctx, params.targetRa) ?: return passes
        var applied = false
        // Применяем к чистовому контуру (isProfile), иначе — к последнему резу.
        val result = passes.map { p ->
            if (p.isProfile && p.feed != null) {
                applied = true
                p.copy(
                    feed = feed,
                    techniqueId = id,
                    segmentReason = note(p, "Ra≤${params.targetRa} → f=$feed"),
                )
            } else p
        }
        if (applied) return result

        val lastIdx = result.indexOfLast { it.feed != null }
        if (lastIdx < 0) return passes
        return result.mapIndexed { i, p ->
            if (i == lastIdx) {
                p.copy(
                    feed = feed,
                    techniqueId = id,
                    segmentReason = note(p, "Ra≤${params.targetRa} → f=$feed"),
                )
            } else p
        }
    }

    private fun note(p: Pass, text: String): String =
        if (p.segmentReason.isBlank()) text else "${p.segmentReason}; $text"

    /** Бинарный поиск максимальной подачи, дающей Ra <= target. */
    private fun solveFeed(ctx: CamContext, targetRa: Double): Double? {
        var lo = 0.01
        var hi = 0.8
        var best: Double? = null
        repeat(24) {
            val mid = (lo + hi) / 2.0
            val ra = RoughnessCalc.calculate(
                cutting = ctx.cutting.copy(feed = mid),
                tool = ctx.tool,
                material = ctx.material,
                machine = ctx.machine,
            )
            if (!ra.valid || ra.raReal <= 0.0) return null
            if (ra.raReal <= targetRa) {
                best = mid
                lo = mid
            } else {
                hi = mid
            }
        }
        return best?.let { String.format(java.util.Locale.US, "%.3f", it).toDouble() }
    }
}
