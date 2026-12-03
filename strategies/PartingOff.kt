package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.PI

/**
 * Отрезка (parting off) — first-class операция.
 *
 * Врезание канавочным/отрезным резцом по X от поверхности до центра
 * с шагом пека и отводом, выдержка на дне, затем безопасный отвод.
 * В режиме Cycles сворачивается в G75.
 */
class PartingOff : CamStrategy<PartingOff.Params> {
    override val key = "parting_off"
    override val displayName = "Отрезка"
    override val operationType = OperationType.Parting
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers = setOf(ModifierType.SSV, ModifierType.LFV)
    override val requiredToolKinds = setOf(HolderType.Parting, HolderType.Grooving)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 80.0, min = 20.0, max = 200.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.08, min = 0.02, max = 0.2),
        ParamSpec("zPos", "Позиция отреза", "мм", default = 0.0, min = -1000.0, max = 1000.0),
        ParamSpec("toolWidth", "Ширина резца", "мм", default = 3.0, min = 0.5, max = 10.0),
        ParamSpec("peckDepth", "Шаг врезания", "мм", default = 1.0, min = 0.2, max = 10.0),
        ParamSpec("retract", "Отвод", "мм", default = 0.5, min = 0.05, max = 5.0),
        ParamSpec("dwellRevs", "Выдержка на дне", "об", default = 0.5, min = 0.0, max = 5.0),
        ParamSpec("rpm", "Обороты", "об/мин", default = 0.0, min = 0.0, max = 5000.0),
    )

    data class Params(
        var cuttingSpeed: Double = 80.0,
        var feedPerRev: Double = 0.08,
        var zPos: Double = 0.0,
        var toolWidth: Double = 3.0,
        var peckDepth: Double = 1.0,
        var retract: Double = 0.5,
        var dwellRevs: Double = 0.5,
        var rpm: Double = 0.0,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (ctx.material.E <= 0.0) return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        if (params.toolWidth <= 0.0) return ApplicabilityResult.NotApplicable("Ширина резца должна быть > 0")
        if (params.peckDepth <= 0.0) return ApplicabilityResult.NotApplicable("Шаг врезания должен быть > 0")
        return ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val stockR = ctx.workpiece.outerDiameter / 2.0
        val rpm = if (p.rpm > 0.0) p.rpm
        else if (ctx.cutting.rpm > 0.0) ctx.cutting.rpm
        else if (ctx.workpiece.outerDiameter > 0.0) p.cuttingSpeed * 1000.0 / (PI * ctx.workpiece.outerDiameter)
        else 800.0
        val spindle = SpindleParams(rpm, SpindleMode.RPM)
        val z = p.zPos

        val passes = mutableListOf<Pass>()
        passes.add(Pass(PassType.Rapid, Point(stockR + 2.0, z), spindle = spindle, notes = "Подвод к отрезке"))
        passes.add(Pass(PassType.SpindleOn, Point(stockR + 2.0, z), spindle = spindle, notes = "Шпиндель"))
        passes.add(Pass(PassType.CoolantOn, Point(stockR + 2.0, z), notes = "СОЖ"))

        var r = stockR + 2.0
        var peck = 0
        while (r > 0.2 + 1e-9) {
            val next = (r - p.peckDepth).coerceAtLeast(0.2)
            passes.add(
                Pass(
                    type = PassType.Plunge,
                    point = Point(next, z),
                    feed = p.feedPerRev,
                    spindle = spindle,
                    notes = "Врезание ${++peck}: R${"%.2f".format(next)}",
                )
            )
            passes.add(Pass(PassType.Rapid, Point(next + p.retract, z), notes = "Отвод стружки"))
            r = next
        }
        passes.add(Pass(PassType.Dwell, Point(0.2, z), dwellRevs = p.dwellRevs, spindle = spindle, notes = "Выдержка на дне"))
        passes.add(Pass(PassType.Rapid, Point(stockR + 5.0, z + 5.0), spindle = spindle, notes = "Отвод"))
        passes.add(Pass(PassType.SpindleOff, Point(stockR + 5.0, z + 5.0), notes = "Стоп шпинделя"))
        passes.add(Pass(PassType.CoolantOff, Point(stockR + 5.0, z + 5.0), notes = "СОЖ off"))
        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate {
        val stockR = ctx.workpiece.outerDiameter / 2.0
        val pecks = ((stockR + 2.0) / params.peckDepth.coerceAtLeast(0.1)).toInt().coerceAtLeast(1)
        return PassEstimate(pecks, pecks * 1.2, 0.0)
    }

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        if (params.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))
        if (params.peckDepth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Шаг врезания должен быть > 0"))
        if (params.toolWidth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Ширина резца должна быть > 0"))
        return issues
    }

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.G71Params(
        roughingDepth = params.peckDepth,
        retract = params.retract,
        finishAllowance = 0.0,
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            zPos = overrides["zPos"] ?: d.zPos,
            toolWidth = overrides["toolWidth"] ?: d.toolWidth,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            retract = overrides["retract"] ?: d.retract,
            dwellRevs = overrides["dwellRevs"] ?: d.dwellRevs,
            rpm = overrides["rpm"] ?: d.rpm,
        )
    }
}
