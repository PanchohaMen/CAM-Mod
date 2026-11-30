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

/**
 * X3 — выход по радиусу вместо прямого отвода.
 * Снижает след на обработанной поверхности; в циклах не выражается.
 */
class RadialExitTechnique : Technique<RadialExitTechnique.Params> {
    override val id = "x3_radial_exit"
    override val group = TechniqueGroup.EXIT
    override val displayName = "Выход по радиусу"
    override val parameterSpec = listOf(
        ParamSpec("exitRadius", "Радиус выхода", "мм", default = 0.5, min = 0.1, max = 5.0),
    )
    override val cycleSupport = mapOf(
        "G70" to SupportLevel.EXPAND_ONLY,
        "G71" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(var exitRadius: Double = 0.5) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val lastCut = passes.indexOfLast { (it.type is PassType.Linear || it.type is PassType.Plunge) && it.feed != null }
        if (lastCut < 0) return passes

        val out = mutableListOf<Pass>()
        for ((i, p) in passes.withIndex()) {
            out.add(p)
            if (i == lastCut) {
                // Дуга отвода радиусом в плоскости XZ.
                val r = params.exitRadius
                val start = Point(p.point.x, p.point.z)
                val end = Point(p.point.x + r, p.point.z + r)
                out.add(
                    Pass(
                        type = PassType.Arc,
                        point = end,
                        feed = p.feed,
                        spindle = p.spindle,
                        arc = com.example.techcalc.cam.core.ArcGeometry(
                            centerX = start.x + r,
                            centerZ = start.z,
                            radius = r,
                            clockwise = true,
                            startX = start.x,
                            startZ = start.z,
                        ),
                        techniqueId = id,
                        segmentReason = "выход по радиусу R$r",
                    )
                )
            }
        }
        return out
    }
}
