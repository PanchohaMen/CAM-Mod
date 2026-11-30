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
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * C1 — пеший отскок (полный вывод стружки).
 *
 * Длинный режущий ход дробится на пеки по `peckDepth`. После каждого пека —
 * отскок под углом `retractAngleDeg` и быстрый возврат к забою.
 * В G71 не выражается; в G75/G83 — нативно (Q/R).
 */
class PeckRetractTechnique : Technique<PeckRetractTechnique.Params> {
    override val id = "c1_peck_full"
    override val group = TechniqueGroup.CHIP
    override val displayName = "Пеший отскок (полный)"
    override val parameterSpec = listOf(
        ParamSpec("peckDepth", "Глубина пека", "мм", default = 2.0, min = 0.1, max = 30.0),
        ParamSpec("retractHeight", "Высота отскока", "мм", default = 1.0, min = 0.05, max = 10.0),
        ParamSpec("retractAngleDeg", "Угол отскока", "°", default = 45.0, min = 0.0, max = 90.0),
        ParamSpec("returnClearance", "Зазор возврата", "мм", default = 0.2, min = 0.05, max = 2.0),
    )
    override val cycleSupport = mapOf(
        "G75" to SupportLevel.NATIVE,
        "G83" to SupportLevel.NATIVE,
        "G71" to SupportLevel.EXPAND_ONLY,
        "G70" to SupportLevel.EXPAND_ONLY,
    )

    data class Params(
        var peckDepth: Double = 2.0,
        var retractHeight: Double = 1.0,
        var retractAngleDeg: Double = 45.0,
        var returnClearance: Double = 0.2,
    ) : TechParams()

    override fun defaultParams(): Params = Params()

    override fun apply(passes: List<Pass>, ctx: CamContext, params: Params): List<Pass> {
        val out = mutableListOf<Pass>()
        var cur = Point(0.0, 0.0)
        for (p in passes) {
            val isCut = p.type is PassType.Linear || p.type is PassType.Plunge
            if (isCut) {
                out.addAll(split(cur, p, params))
            } else {
                out.add(p)
            }
            if (p.type is PassType.Rapid || p.type is PassType.Linear || p.type is PassType.Plunge ||
                p.type is PassType.Retract || p.type is PassType.Arc || p.type is PassType.ThreadSync
            ) {
                cur = p.point
            }
        }
        return out
    }

    private fun split(from: Point, p: Pass, params: Params): List<Pass> {
        val dx = p.point.x - from.x
        val dz = p.point.z - from.z
        val len = hypot(dx, dz)
        if (params.peckDepth <= 0.0 || len <= params.peckDepth + 1e-9) return listOf(p)

        val n = ceil(len / params.peckDepth).toInt().coerceAtLeast(1)
        val a = Math.toRadians(params.retractAngleDeg)
        val dr = params.retractHeight * cos(a)
        val dzr = params.retractHeight * sin(a)

        val out = mutableListOf<Pass>()
        for (i in 1..n) {
            val t = (i * params.peckDepth / len).coerceAtMost(1.0)
            val pt = Point(from.x + dx * t, from.z + dz * t)
            out.add(
                p.copy(
                    point = pt,
                    techniqueId = id,
                    segmentReason = if (p.segmentReason.isBlank()) "пек $i/$n" else "${p.segmentReason}; пек $i/$n",
                )
            )
            if (i < n) {
                out.add(
                    Pass(
                        type = PassType.Retract,
                        point = Point(pt.x + dr, pt.z + dzr),
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "отскок после пека $i/$n",
                    )
                )
                out.add(
                    Pass(
                        type = PassType.Rapid,
                        point = pt,
                        spindle = p.spindle,
                        techniqueId = id,
                        segmentReason = "возврат к забою (зазор ${params.returnClearance})",
                    )
                )
            }
        }
        return out
    }
}
