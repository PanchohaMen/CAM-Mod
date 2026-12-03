package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.max

/**
 * Чистовое точение (G70 / проход по контуру).
 *
 * Применяется после любой черновой стратегии, если задан припуск на чистовую.
 * Использует RoughnessCalc для проверки Ra.
 * Запрещённые модификаторы: SSV (чистовая).
 *
 * Источники:
 *   • FANUC 0i-TF Plus Programming Manual — цикл G70
 *   • Sandvik Coromant — Metal Cutting Technology
 */
class OuterFinish : CamStrategy<OuterFinish.Params> {
    override val key = "outer_finish"
    override val displayName = "Чистовое точение (G70 / контур)"
    override val operationType = OperationType.ExternalTurning
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers = setOf(ModifierType.SSV)
    override val requiredToolKinds = setOf(HolderType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 220.0, min = 20.0, max = 600.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.12, min = 0.02, max = 0.5),
    )

    /** Параметры стратегии */
    data class Params(
        var cuttingSpeed: Double = 220.0,    // скорость резания, м/мин
        var feedPerRev: Double = 0.12,       // подача на оборот (меньше для чистовой)
        var stockRemoval: Double = 0.0,      // припуск от черновой (U), мм
        var finishAllowance: Double = 0.0,   // дополнительный припуск на чистовую
        var retractAmount: Double = 0.2,     // отвод (меньше для чистовой)
        var leadInDistance: Double = 3.0,    // подвод
        var leadOutDistance: Double = 1.0,   // отвод после контура
        var springPass: Boolean = false,     // пружинный проход для Ra
    ) : StrategyParameters()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (ctx.material.E <= 0.0) {
            return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        }

        // Проверка Ra: если есть расчёт шероховатости и задано требование — предупредить.
        val requiredRa = ctx.cutting.requiredRa
        val rr = ctx.roughnessResult
        if (rr != null && requiredRa > 0.0 && rr.raReal > requiredRa + 1e-9) {
            return ApplicabilityResult.ApplicableWithWarning(
                "Расчётная Ra=${"%.2f".format(rr.raReal)} мкм превышает требуемую ${"%.2f".format(requiredRa)} — уменьшите подачу"
            )
        }

        return ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val passes = mutableListOf<Pass>()
        val workpiece = ctx.workpiece
        val cutting = ctx.cutting

        val stockDia = workpiece.outerDiameter
        val targetDia = if (cutting.cutDiameter > 0) cutting.cutDiameter else stockDia
        val length = workpiece.length

        val rpm = if (cutting.rpm > 0) cutting.rpm else {
            val Vc = p.cuttingSpeed
            if (targetDia > 0) Vc * 1000.0 / (Math.PI * targetDia) else 1000.0
        }

        // В CSS speed — это Vc (м/мин), в RPM — обороты.
        val useCss = cutting.speedMode && cutting.cutDiameter > 0
        val spindle = SpindleParams(
            speed = if (useCss) p.cuttingSpeed else rpm,
            mode = if (useCss) SpindleMode.CSS else SpindleMode.RPM,
        )

        // ─── Подвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 1.0, z = length + 3.0),
            spindle = spindle,
            notes = "Подвод к заготовке"
        ))

        // ─── Включение шпинделя и СОЖ ───
        passes.add(Pass(
            type = PassType.SpindleOn,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 1.0, z = length + 3.0),
            spindle = spindle,
            notes = "Включение шпинделя ${"%.0f".format(rpm)} об/мин"
        ))
        passes.add(Pass(
            type = PassType.CoolantOn,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 1.0, z = length + 3.0),
            notes = "Включение СОЖ"
        ))

        // ─── Чистовой проход по контуру ───
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = targetDia / 2.0, z = length),
            feed = p.feedPerRev,
            spindle = spindle,
            isProfile = true,
            notes = "Чистовой проход: Ø${"%.1f".format(targetDia)} Z${"%.1f".format(length)}"
        ))

        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = targetDia / 2.0, z = 0.0),
            feed = p.feedPerRev,
            spindle = spindle,
            isProfile = true,
            notes = "Чистовой проход по контуру до торца"
        ))

        // ─── Выход ───
        passes.add(Pass(
            type = PassType.ExitRamp,
            point = Point(x = targetDia / 2.0 + p.retractAmount, z = 0.0),
            feed = p.feedPerRev * 0.5,
            spindle = spindle,
            notes = "Выход"
        ))

        // ─── Пружинный проход ───
        if (p.springPass) {
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = targetDia / 2.0, z = 0.0),
                feed = p.feedPerRev,
                spindle = spindle,
                notes = "Пружинный проход (улучшение Ra)"
            ))
        }

        // ─── Выключение ───
        passes.add(Pass(
            type = PassType.SpindleOff,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 1.0, z = length + 3.0),
            notes = "Выключение шпинделя"
        ))
        passes.add(Pass(
            type = PassType.CoolantOff,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 1.0, z = length + 3.0),
            notes = "Выключение СОЖ"
        ))

        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate {
        val p = params
        val count = if (p.springPass) 2 else 1
        return PassEstimate(
            passCount = count,
            estimatedCycleTimeSeconds = 2.0,
            materialRemovalCm3 = 0.0 // чистовая — минимальный съём
        )
    }

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val p = params

        if (p.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))
        if (p.feedPerRev > 0.5) issues.add(ValidationIssue(Severity.WARNING, "Подача ${"%.3f".format(p.feedPerRev)} мм/об велика для чистовой (рекомендуется ≤ 0.25)"))
        if (p.stockRemoval < 0.0) issues.add(ValidationIssue(Severity.DANGER, "Припуск не может быть отрицательным"))

        return issues
    }

    override fun defaultParams(): Params = Params()

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.GeneralParams(
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
        finishFeedFactor = 0.7,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            stockRemoval = overrides["stockRemoval"] ?: d.stockRemoval,
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
            retractAmount = overrides["retractAmount"] ?: d.retractAmount,
            leadInDistance = overrides["leadInDistance"] ?: d.leadInDistance,
            leadOutDistance = overrides["leadOutDistance"] ?: d.leadOutDistance,
            springPass = (overrides["springPass"] ?: if (d.springPass) 1.0 else 0.0) > 0.5,
        )
    }
}
