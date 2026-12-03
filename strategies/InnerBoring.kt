package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.PI

/**
 * Расточка (internal turning) — first-class операция.
 *
 * Кольца изнутри-наружу от существующего отверстия к контуру расточки,
 * затем чистовой проход по контуру. В Cycles сворачивается в G71 (internal,
 * припуск по X отрицательный — см. NCGenerator).
 */
class InnerBoring : CamStrategy<InnerBoring.Params> {
    override val key = "inner_boring"
    override val displayName = "Расточка"
    override val operationType = OperationType.InternalTurning
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers = setOf(ModifierType.SSV, ModifierType.LFV)
    override val requiredToolKinds = setOf(HolderType.InternalTurning, HolderType.Boring)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 200.0, min = 20.0, max = 500.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.12, min = 0.02, max = 0.5),
        ParamSpec("depthOfCut", "Глубина за проход", "мм", default = 1.5, min = 0.1, max = 5.0),
        ParamSpec("finishAllowance", "Припуск на чистовую", "мм", default = 0.3, min = 0.0, max = 1.0),
        ParamSpec("retract", "Отвод", "мм", default = 1.0, min = 0.1, max = 5.0),
    )

    data class Params(
        var cuttingSpeed: Double = 200.0,
        var feedPerRev: Double = 0.12,
        var depthOfCut: Double = 1.5,
        var finishAllowance: Double = 0.3,
        var retract: Double = 1.0,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (ctx.material.E <= 0.0) return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        val hasBore = ctx.workpiece.innerDiameter > 0.0 || ctx.contour != null
        if (!hasBore) return ApplicabilityResult.NotApplicable("Нет внутреннего отверстия или контура расточки")
        return ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val contour = ctx.contour
        val boreR = ctx.workpiece.innerDiameter.takeIf { it > 0.0 }?.div(2.0)
            ?: (ctx.workpiece.outerDiameter * 0.25)
        val targetR = (contour?.minRadius ?: (boreR + 5.0)).coerceAtLeast(boreR + 0.5)
        val zFace = ctx.workpiece.length
        val zBottom = contour?.segments?.minOfOrNull { minOf(it.start.z, it.end.z) } ?: 0.0

        val rpm = if (ctx.cutting.rpm > 0.0) ctx.cutting.rpm
        else if (boreR > 0.0) p.cuttingSpeed * 1000.0 / (PI * boreR * 2.0) else 800.0
        val spindle = SpindleParams(rpm, SpindleMode.RPM)

        val passes = mutableListOf<Pass>()
        passes.add(Pass(PassType.Rapid, Point(boreR, zFace + 2.0), spindle = spindle, notes = "Подвод в отверстие"))
        passes.add(Pass(PassType.SpindleOn, Point(boreR, zFace + 2.0), spindle = spindle, notes = "Шпиндель"))
        passes.add(Pass(PassType.CoolantOn, Point(boreR, zFace + 2.0), notes = "СОЖ"))

        val ap = p.depthOfCut.coerceAtLeast(0.1)
        var r = (boreR + p.finishAllowance).coerceAtLeast(boreR + 0.01)
        var ring = 0
        while (r < targetR - 0.01) {
            val next = (r + ap).coerceAtMost(targetR)
            passes.add(Pass(PassType.Rapid, Point(next, zBottom), spindle = spindle, notes = "Подвод к дну"))
            passes.add(
                Pass(
                    type = PassType.Linear,
                    point = Point(next, zFace),
                    feed = p.feedPerRev,
                    spindle = spindle,
                    notes = "Расточка ${++ring}: R${"%.2f".format(next)} изнутри-наружу",
                )
            )
            passes.add(Pass(PassType.Rapid, Point(boreR, zFace + 2.0), spindle = spindle, notes = "Отвод"))
            r = next
        }

        contour?.segments?.forEach { seg ->
            when (seg) {
                is ContourSegment.Line -> passes.add(
                    Pass(
                        type = PassType.Linear,
                        point = Point(seg.end.x, seg.end.z),
                        feed = p.feedPerRev * 0.5,
                        spindle = spindle,
                        isProfile = true,
                        notes = "Чистовой контур расточки",
                    )
                )

                is ContourSegment.Arc -> passes.add(
                    Pass(
                        type = PassType.Arc,
                        point = Point(seg.end.x, seg.end.z),
                        feed = p.feedPerRev * 0.5,
                        spindle = spindle,
                        arc = ArcGeometry(seg.center.x, seg.center.z, seg.radius, seg.clockwise, seg.start.x, seg.start.z),
                        isProfile = true,
                        notes = "Чистовая дуга расточки",
                    )
                )
            }
        }

        passes.add(Pass(PassType.SpindleOff, Point(boreR, zFace + 2.0), notes = "Стоп"))
        passes.add(Pass(PassType.CoolantOff, Point(boreR, zFace + 2.0), notes = "СОЖ off"))
        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate =
        PassEstimate(1, 3.0, 0.0)

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        if (params.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))
        if (params.depthOfCut <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Глубина резания должна быть > 0"))
        return issues
    }

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.G71Params(
        roughingDepth = params.depthOfCut,
        retract = params.retract,
        finishAllowance = params.finishAllowance,
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
            retract = overrides["retract"] ?: d.retract,
        )
    }
}
