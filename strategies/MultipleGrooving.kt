package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import com.example.techcalc.cam.geom.toGrooveGeometry
import kotlin.math.max

/**
 * Множественная канавка (G75 развёртка).
 *
 * Применяется когда канавка шире пластины.
 * Шаг по Z = W·0.6…0.8, число шагов под размер.
 *
 * Использует параметры GroovingInsert: W, R1/R2, CDX, edgeLeadAngle.
 *
 * Источники:
 *   • FANUC 0i-TF Plus Programming Manual — цикл G75
 *   • Sandvik Coromant — Grooving and Parting
 */
class MultipleGrooving : CamStrategy<MultipleGrooving.Params> {
    override val key = "multiple_grooving"
    override val displayName = "Множественная канавка (G75)"
    override val operationType = OperationType.Grooving
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers: Set<ModifierType> = emptySet()
    override val requiredToolKinds = setOf(HolderType.Grooving)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 100.0, min = 20.0, max = 300.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.08, min = 0.02, max = 0.3),
        ParamSpec("grooveWidth", "Ширина канавки", "мм", default = 3.0, min = 0.5, max = 50.0),
        ParamSpec("grooveDepth", "Глубина канавки", "мм", default = 2.0, min = 0.5, max = 20.0),
        ParamSpec("peckDepth", "Шаг врезания", "мм", default = 1.0, min = 0.2, max = 10.0),
    )

    /** Параметры стратегии */
    data class Params(
        var cuttingSpeed: Double = 100.0,   // скорость резания, м/мин
        var grooveWidth: Double = 3.0,       // ширина канавки, мм
        var grooveDepth: Double = 2.0,       // глубина канавки (по радиусу), мм
        var groovePosition: Double = 50.0,   // позиция Z, мм
        var peckDepth: Double = 1.0,         // шаг врезания, мм
        var retractAmount: Double = 0.5,     // отвод, мм
        var toolWidth: Double = 2.0,         // ширина пластины, мм
        var feedPerRev: Double = 0.08,       // подача на оборот
    ) : StrategyParameters()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (ctx.material.E <= 0.0) {
            return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        }

        if (params.grooveWidth <= 0.0) {
            return ApplicabilityResult.NotApplicable("Ширина канавки должна быть > 0")
        }

        val cdx = ctx.toolAssembly?.insert?.grooveCdx
        if (cdx != null && params.grooveDepth > cdx + 1e-9) {
            return ApplicabilityResult.NotApplicable(
                "Глубина канавки ${params.grooveDepth} мм превышает CDX пластины $cdx мм"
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
        val targetDia = stockDia - p.grooveDepth * 2.0
        val positionZ = p.groovePosition

        // RPM
        val rpm = if (cutting.rpm > 0) cutting.rpm else {
            val Vc = p.cuttingSpeed
            if (stockDia > 0) Vc * 1000.0 / (Math.PI * stockDia) else 800.0
        }

        val spindle = SpindleParams(speed = rpm, mode = SpindleMode.RPM)

        // ─── Подвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = stockDia / 2.0 + 2.0, z = positionZ),
            spindle = spindle,
            notes = "Подвод к канавке"
        ))

        // ─── Включение шпинделя и СОЖ ───
        passes.add(Pass(
            type = PassType.SpindleOn,
            point = Point(x = stockDia / 2.0 + 2.0, z = positionZ),
            spindle = spindle,
            notes = "Включение шпинделя ${"%.0f".format(rpm)} об/мин"
        ))
        passes.add(Pass(
            type = PassType.CoolantOn,
            point = Point(x = stockDia / 2.0 + 2.0, z = positionZ),
            notes = "Включение СОЖ"
        ))

        // ─── Ширина пластины (W) и число Z-позиций ───
        val insertW = ctx.toolAssembly?.insert?.grooveWidthW ?: p.toolWidth
        val stepZ = (insertW * 0.7).coerceAtLeast(0.1)
        val lastZ = (positionZ + (p.grooveWidth - insertW)).coerceAtLeast(positionZ)
        val zPositions = buildList {
            var z = positionZ
            while (z < lastZ) { add(z); z += stepZ }
            add(lastZ)
        }

        // ─── Врезание и канавка (лестница по Z × X) ───
        var peckIndex = 0
        for (zPos in zPositions) {
            passes.add(Pass(
                type = PassType.Rapid,
                point = Point(x = stockDia / 2.0 + 2.0, z = zPos),
                spindle = spindle,
                notes = "Быстрый подход к канавке Z=${"%.1f".format(zPos)} (W=${"%.1f".format(insertW)})"
            ))

            var currentDepth = 0.0
            while (currentDepth < p.grooveDepth) {
                val nextDepth = (currentDepth + p.peckDepth).coerceAtMost(p.grooveDepth)

                // Пек: врезаемся только на текущую глубину, а не на всю сразу.
                val plungeRadius = (stockDia / 2.0 - nextDepth).coerceAtLeast(targetDia / 2.0)
                passes.add(Pass(
                    type = PassType.Plunge,
                    point = Point(x = plungeRadius, z = zPos),
                    feed = p.feedPerRev,
                    spindle = spindle,
                    notes = "Врезание ${++peckIndex}: глубина ${"%.2f".format(nextDepth)} мм @ Z${"%.1f".format(zPos)}"
                ))

                // Отвод
                passes.add(Pass(
                    type = PassType.Rapid,
                    point = Point(x = stockDia / 2.0 + p.retractAmount, z = zPos),
                    notes = "Отвод"
                ))

                currentDepth = nextDepth
            }
        }

        // ─── Углы канавки по геометрии пластины (R1/R2) ───
        val geo = ctx.toolAssembly?.insert?.toGrooveGeometry(p.toolWidth)
        if (geo != null && (geo.r1 > 0.0 || geo.r2 > 0.0)) {
            if (geo.r1 > 0.0) {
                passes.add(Pass(
                    type = PassType.Linear,
                    point = Point(x = targetDia / 2.0, z = positionZ + geo.r1),
                    feed = p.feedPerRev * 0.5,
                    spindle = spindle,
                    notes = "Угол R1 = ${"%.2f".format(geo.r1)} мм (левый)"
                ))
            }
            if (geo.r2 > 0.0) {
                passes.add(Pass(
                    type = PassType.Linear,
                    point = Point(x = targetDia / 2.0, z = positionZ + p.grooveWidth - geo.r2),
                    feed = p.feedPerRev * 0.5,
                    spindle = spindle,
                    notes = "Угол R2 = ${"%.2f".format(geo.r2)} мм (правый)"
                ))
            }
        }

        // ─── Подчистка флангов ───
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = targetDia / 2.0, z = positionZ + p.grooveWidth),
            feed = p.feedPerRev * 0.5,
            spindle = spindle,
            notes = "Подчистка фланга канавки"
        ))

        // ─── Отвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = stockDia / 2.0 + 5.0, z = positionZ + 5.0),
            spindle = spindle,
            notes = "Отвод после канавки"
        ))

        // ─── Выключение ───
        passes.add(Pass(
            type = PassType.SpindleOff,
            point = Point(x = stockDia / 2.0 + 5.0, z = positionZ + 5.0),
            notes = "Выключение шпинделя"
        ))
        passes.add(Pass(
            type = PassType.CoolantOff,
            point = Point(x = stockDia / 2.0 + 5.0, z = positionZ + 5.0),
            notes = "Выключение СОЖ"
        ))

        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate {
        val p = params
        val numPecks = if (p.peckDepth > 0) (p.grooveDepth / p.peckDepth).toInt().coerceAtLeast(1) else 1

        return PassEstimate(
            passCount = numPecks + 1, // врезания + подчистка
            estimatedCycleTimeSeconds = numPecks * 1.5,
            materialRemovalCm3 = Math.PI * (p.grooveWidth) * p.grooveDepth * p.grooveDepth / 4.0 / 1000.0
        )
    }

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val p = params

        if (p.grooveWidth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Ширина канавки должна быть > 0"))
        if (p.grooveDepth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Глубина канавки должна быть > 0"))
        if (p.peckDepth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Шаг врезания должен быть > 0"))
        if (p.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))
        if (p.toolWidth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Ширина пластины должна быть > 0"))

        return issues
    }

    override fun defaultParams(): Params = Params()

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.G71Params(
        roughingDepth = if (params.peckDepth > 0) params.peckDepth else 1.0,
        retract = params.retractAmount,
        finishAllowance = 0.0,
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            grooveWidth = overrides["grooveWidth"] ?: d.grooveWidth,
            grooveDepth = overrides["grooveDepth"] ?: d.grooveDepth,
            groovePosition = overrides["groovePosition"] ?: d.groovePosition,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            retractAmount = overrides["retractAmount"] ?: d.retractAmount,
            toolWidth = overrides["toolWidth"] ?: d.toolWidth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
        )
    }
}
