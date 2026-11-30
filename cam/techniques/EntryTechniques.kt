package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup
import kotlin.math.abs
import kotlin.math.hypot

/**
 * E4 — синхро-разгон шпинделя: первый участок реза идёт с пониженной
 * подачей, чтобы кромка вошла при стабильной Vc, а не во время разгона.
 */
class SynchroAccelTechnique : Technique<SynchroAccelTechnique.Params> {
    override val id = "e4_synchro_accel"
    override val group = TechniqueGroup.ENTRY
    override val displayName = "Синхро-разгон (вход на стабильной Vc)"
    override val parameterSpec = listOf(
        ParamSpec("approachGap", "Участок входа", "мм", default = 0.5, min = 0.1, max = 2.0),
        ParamSpec("entryFeedFactor", "Коэф. подачи на входе", "", default = 0.3, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.BAKED,
    )

    data class Params(
        var approachGap: Double = 0.5,
        var entryFeedFactor: Double = 0.3,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val idx = passes.indexOfFirst { (it.type is PassType.Linear || it.type is PassType.Plunge) && it.feed != null }
        if (idx < 0) return passes

        var prev = Point(0.0, 0.0)
        for (i in 0 until idx) {
            val t = passes[i].type
            if (t is PassType.Rapid || t is PassType.Linear) prev = passes[i].point
        }

        val cut = passes[idx]
        val dx = cut.point.x - prev.x
        val dz = cut.point.z - prev.z
        val len = hypot(dx, dz)
        if (len <= params.approachGap + 1e-9) return passes

        val tGap = params.approachGap / len
        val splitPoint = Point(prev.x + dx * tGap, prev.z + dz * tGap)

        val head = cut.copy(
            point = splitPoint,
            feed = cut.feed!! * params.entryFeedFactor,
            techniqueId = id,
            segmentReason = join(cut.segmentReason, "синхро-разгон ${params.approachGap}"),
        )
        val tail = cut.copy(
            point = cut.point,
            feed = cut.feed,
            techniqueId = id,
            segmentReason = join(cut.segmentReason, "рабочая подача"),
        )
        return passes.subList(0, idx) + head + tail + passes.subList(idx + 1, passes.size)
    }

    private fun join(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"
}

/**
 * E5 — anti-bellmouth: на входе в отверстие подача снижается на длине
 * `mouthLength`, чтобы не разбить кромку отверстия (раструб).
 */
class AntiBellmouthTechnique : Technique<AntiBellmouthTechnique.Params> {
    override val id = "e5_anti_bellmouth"
    override val group = TechniqueGroup.ENTRY
    override val displayName = "Anti-bellmouth (вход в отверстие)"
    override val parameterSpec = listOf(
        ParamSpec("mouthLength", "Длина раструба", "мм", default = 2.5, min = 1.0, max = 10.0),
        ParamSpec("mouthFeedFactor", "Коэф. подачи на входе", "", default = 0.5, min = 0.1, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G71" to SupportLevel.BAKED,
        "G70" to SupportLevel.BAKED,
    )

    data class Params(
        var mouthLength: Double = 2.5,
        var mouthFeedFactor: Double = 0.5,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val faceZ = ctx.workpiece.length
        return passes.map { p ->
            val isCut = (p.type is PassType.Linear || p.type is PassType.Plunge) && p.feed != null
            val nearMouth = abs(p.point.z - faceZ) <= params.mouthLength ||
                    p.point.z >= faceZ - params.mouthLength
            if (isCut && nearMouth) {
                p.copy(
                    feed = p.feed!! * params.mouthFeedFactor,
                    techniqueId = id,
                    segmentReason = join(p.segmentReason, "раструб F×${params.mouthFeedFactor}"),
                )
            } else p
        }
    }

    private fun join(base: String, add: String): String =
        if (base.isBlank()) add else "$base; $add"
}
