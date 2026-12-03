package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamKind
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueChecks
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * Q3 — полировочный проход (низкий съём).
 *
 * ap 0.005–0.01 мм почти всегда ниже h_min → это выглаживание, а не резание.
 * Техника ОТКАЗЫВАЕТ без явного флага `burnishingIntent` (защита кромки).
 */
class PolishPassTechnique : Technique<PolishPassTechnique.Params> {
    override val id = "q3_polish"
    override val group = TechniqueGroup.QUAL
    override val displayName = "Полировочный проход (выглаживание)"
    override val parameterSpec = listOf(
        ParamSpec("polishAp", "Съём полировки", "мм", default = 0.01, min = 0.005, max = 0.05),
        ParamSpec("polishFeedFactor", "Коэф. подачи", "", default = 0.5, min = 0.2, max = 1.0),
        ParamSpec(
            "burnishingIntent", "Намеренное выглаживание", "",
            default = 0.0, min = 0.0, max = 1.0, kind = ParamKind.Boolean,
        ),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.EXPAND_ONLY,
        "G71" to SupportLevel.EXPAND_ONLY,
    )
    override val conflictsWith = setOf("s1_ssv", "q1_spring_pass")

    data class Params(
        var polishAp: Double = 0.01,
        var polishFeedFactor: Double = 0.5,
        var burnishingIntent: Boolean = false,
        var hMin: Double = 0.02,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(map: Map<String, Double>): Params = Params(
        polishAp = map["polishAp"] ?: defaultParams().polishAp,
        polishFeedFactor = map["polishFeedFactor"] ?: defaultParams().polishFeedFactor,
        burnishingIntent = map["burnishingIntent"]?.toInt() == 1,
        hMin = map["hMin"] ?: defaultParams().hMin,
    )

    override fun statusHint(ctx: CamContext): String? =
        if (!defaultParams().burnishingIntent) "без флага «намеренное выглаживание» не применяется" else null

    override fun applicability(ctx: CamContext, params: Params): com.example.techcalc.cam.core.ApplicabilityResult =
        if (!params.burnishingIntent) {
            com.example.techcalc.cam.core.ApplicabilityResult.NotApplicable(
                "нужен флаг «намеренное выглаживание» (ap ниже h_min = выглаживание, а не резание)",
            )
        } else com.example.techcalc.cam.core.ApplicabilityResult.Applicable

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        // Обязательная защита: ниже h_min без флага — не генерируем.
        if (TechniqueChecks.polishingRequiresIntent(params.polishAp, params.hMin, params.burnishingIntent) != null) {
            return passes
        }
        val last = passes.lastOrNull { it.isProfile } ?: return passes
        val note = "полировка ap=${params.polishAp} (выглаживание)"
        val reason = if (last.segmentReason.isBlank()) note else "${last.segmentReason}; $note"
        return passes + last.copy(
            feed = (last.feed ?: 0.1) * params.polishFeedFactor,
            techniqueId = id,
            segmentReason = reason,
        )
    }
}
