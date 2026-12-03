package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ContourSegment
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.PathScheme
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SchemeParams
import com.example.techcalc.cam.core.SpindleMode
import com.example.techcalc.cam.core.SpindleParams
import com.example.techcalc.cam.core.ArcGeometry

/**
 * Схема «расточка изнутри-наружу».
 *
 * Черновые кольца идут от дна отверстия к торцу (обратное направление
 * подачи — стружка выходит наружу). Чистовой проход — по контуру расточки.
 * Припуск по X в цикле отрицательный (внутренняя обработка Fanuc).
 */
class BoreInsideOutScheme : PathScheme<BoreInsideOutScheme.Params> {
    override val id = "bore_inside_out"
    override val displayName = "Расточка изнутри-наружу"
    override val applicableTo = setOf(OperationType.InternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 200.0, min = 20.0, max = 500.0),
        ParamSpec("depthOfCut", "Глубина резания", "мм", default = 1.5, min = 0.1, max = 5.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.6),
        ParamSpec("finishAllowance", "Припуск на чистовую", "мм", default = 0.3, min = 0.0, max = 1.0),
    )

    data class Params(
        var cuttingSpeed: Double = 200.0,
        var depthOfCut: Double = 1.5,
        var feedPerRev: Double = 0.15,
        var finishAllowance: Double = 0.3,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val passes = mutableListOf<Pass>()
        val contour = ctx.contour
        val workpiece = ctx.workpiece

        val boreDia = workpiece.innerDiameter.takeIf { it > 0.0 } ?: (workpiece.outerDiameter * 0.5)
        val boreR = boreDia / 2.0
        val rpm = if (ctx.cutting.rpm > 0) ctx.cutting.rpm else {
            if (boreDia > 0) params.cuttingSpeed * 1000.0 / (Math.PI * boreDia) else 1000.0
        }
        val spindle = SpindleParams(rpm, SpindleMode.RPM)

        val zFace = workpiece.length
        val zBottom = contour?.segments?.minOfOrNull { minOf(it.start.z, it.end.z) } ?: 0.0
        val rOuter = contour?.maxRadius ?: (boreR + 5.0)
        val rTarget = (contour?.minRadius ?: boreR).coerceAtLeast(0.1)

        passes.add(Pass(PassType.Rapid, Point(boreR - 1.0, zFace + 2.0), spindle = spindle, notes = "Подвод в отверстие"))
        passes.add(Pass(PassType.SpindleOn, Point(boreR - 1.0, zFace + 2.0), spindle = spindle, notes = "Шпиндель"))
        passes.add(Pass(PassType.CoolantOn, Point(boreR - 1.0, zFace + 2.0), notes = "СОЖ"))

        val ap = if (params.depthOfCut > 0.0) params.depthOfCut else 1.5
        val rStart = (rTarget + params.finishAllowance).coerceAtLeast(0.1)
        var r = rStart
        var idx = 0
        while (r < rOuter - 0.01) {
            val nextR = (r + ap).coerceAtMost(rOuter)
            // От дна к торцу (обратная подача).
            passes.add(Pass(PassType.Rapid, Point(nextR, zBottom), spindle = spindle, notes = "Подвод к дну"))
            passes.add(
                Pass(
                    type = PassType.Linear,
                    point = Point(nextR, zFace),
                    feed = params.feedPerRev,
                    spindle = spindle,
                    notes = "Черновое кольцо ${++idx}: R${"%.2f".format(nextR)} изнутри-наружу",
                )
            )
            passes.add(Pass(PassType.Rapid, Point(boreR - 1.0, zFace + 2.0), spindle = spindle, notes = "Отвод"))
            r = nextR
        }

        // Чистовой проход по контуру расточки.
        contour?.segments?.forEach { seg ->
            when (seg) {
                is ContourSegment.Line -> passes.add(
                    Pass(
                        type = PassType.Linear,
                        point = Point(seg.end.x, seg.end.z),
                        feed = params.feedPerRev * 0.5,
                        spindle = spindle,
                        isProfile = true,
                        notes = "Чистовой контур расточки",
                    )
                )

                is ContourSegment.Arc -> passes.add(
                    Pass(
                        type = PassType.Arc,
                        point = Point(seg.end.x, seg.end.z),
                        feed = params.feedPerRev * 0.5,
                        spindle = spindle,
                        arc = ArcGeometry(seg.center.x, seg.center.z, seg.radius, seg.clockwise, seg.start.x, seg.start.z),
                        isProfile = true,
                        notes = "Чистовая дуга расточки",
                    )
                )
            }
        }

        passes.add(Pass(PassType.SpindleOff, Point(boreR - 1.0, zFace + 2.0), notes = "Стоп"))
        passes.add(Pass(PassType.CoolantOff, Point(boreR - 1.0, zFace + 2.0), notes = "СОЖ off"))
        return passes
    }

    override fun preferredCycles(): List<String> = listOf("G71", "G70")

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            retract = 0.5,
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}
