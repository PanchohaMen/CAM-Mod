package com.example.techcalc.cam.techniques

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ArcGeometry
import com.example.techcalc.cam.core.ContourSegment
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SupportLevel
import com.example.techcalc.cam.core.TechParams
import com.example.techcalc.cam.core.Technique
import com.example.techcalc.cam.core.TechniqueGroup

/**
 * Компенсация радиуса вершины инструмента на CAM-стороне.
 *
 * Строит эквидистанту контура (offset на rε) и заменяет ею чистовые
 * проходы. Альтернатива управляемой компенсации G41/G42 — применяется,
 * когда постпроцессор не выводит коррекцию, а размер надо удержать.
 *
 * Знак: для наружной обработки смещение наружу (+X); для расточки — inward.
 */
class OffsetCompTechnique : Technique<OffsetCompTechnique.Params> {
    override val id = "offset_comp_re"
    override val group = TechniqueGroup.QUAL
    override val displayName = "Компенсация rε (offset контура)"
    override val parameterSpec = listOf(
        ParamSpec("sign", "Направление 1=наружу, -1=внутрь", "", default = 1.0, min = -1.0, max = 1.0),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.EXPAND_ONLY,
        "G71" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var sign: Double = 1.0) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val contour = ctx.contour ?: return passes
        val r = ctx.toolAssembly?.insert?.cornerRadius ?: 0.0
        if (r <= 0.0) return passes

        val direction = if (params.sign >= 0.0) 1.0 else -1.0
        val offset = contour.offset(r * direction)
        if (offset.segments.isEmpty()) return passes

        // Заменяем профильные проходы эквидистантой, остальное сохраняем.
        val withoutProfile = passes.filterNot { it.isProfile }
        val firstSpindle = passes.firstOrNull { it.isProfile }?.spindle
        val firstFeed = passes.firstOrNull { it.isProfile }?.feed

        val rebuilt = offset.segments.map { seg ->
            when (seg) {
                is ContourSegment.Line -> Pass(
                    type = PassType.Linear,
                    point = Point(seg.end.x, seg.end.z),
                    feed = firstFeed,
                    spindle = firstSpindle,
                    isProfile = true,
                    techniqueId = id,
                    segmentReason = "эквидистанта rε=$r",
                )

                is ContourSegment.Arc -> Pass(
                    type = PassType.Arc,
                    point = Point(seg.end.x, seg.end.z),
                    feed = firstFeed,
                    spindle = firstSpindle,
                    arc = ArcGeometry(seg.center.x, seg.center.z, seg.radius, seg.clockwise, seg.start.x, seg.start.z),
                    isProfile = true,
                    techniqueId = id,
                    segmentReason = "эквидистанта дуги rε=$r",
                )
            }
        }
        return withoutProfile + rebuilt
    }
}
