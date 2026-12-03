package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.max

/**
 * Сверление с циклическим отводом (G83).
 *
 * Применяется для глубоких отверстий (L/D > 3) и вязких материалов.
 * Полный вывод до R-плоскости для вывода стружки.
 *
 * Источники:
 *   • FANUC 0i-TF Plus Programming Manual — цикл G83
 *   • Sandvik Coromant — Metal Cutting Technology
 */
class DrillPeck : CamStrategy<DrillPeck.Params> {
    override val key = "drill_peck"
    override val displayName = "Сверление с отводом (G83)"
    override val operationType = OperationType.Drilling
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers: Set<ModifierType> = emptySet()
    override val requiredToolKinds = setOf(HolderType.Drilling)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.4),
        ParamSpec("holeDiameter", "Диаметр отверстия", "мм", default = 10.0, min = 0.5, max = 50.0),
        ParamSpec("holeDepth", "Глубина отверстия", "мм", default = 20.0, min = 0.5, max = 300.0),
        ParamSpec("peckDepth", "Шаг сверления", "мм", default = 5.0, min = 0.5, max = 30.0),
    )

    /** Параметры стратегии */
    data class Params(
        var cuttingSpeed: Double = 120.0,   // скорость резания, м/мин
        var holeDiameter: Double = 10.0,   // диаметр отверстия, мм
        var holeDepth: Double = 20.0,      // глубина отверстия, мм
        var peckDepth: Double = 5.0,       // шаг циклического сверления, мм
        var retractDistance: Double = 2.0, // отвод для выхода стружки, мм
        var feedPerRev: Double = 0.15,     // подача на оборот, мм/об
        var retractToR: Boolean = true,    // полный вывод до R-плоскости
    ) : StrategyParameters()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        if (ctx.material.E <= 0.0) {
            return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        }

        if (params.holeDiameter <= 0.0) {
            return ApplicabilityResult.NotApplicable("Диаметр отверстия должен быть > 0")
        }

        // Проверка: требуется ли HPC
        val ldRatio = params.holeDepth / params.holeDiameter

        if (ldRatio > 8.0) {
            return ApplicabilityResult.ApplicableWithWarning(
                "L/D = ${"%.1f".format(ldRatio)} > 8 — требуется HPC для охлаждения и вывода стружки"
            )
        }

        return ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val passes = mutableListOf<Pass>()
        val workpiece = ctx.workpiece
        val cutting = ctx.cutting

        // Осевое отверстие сверлится по оси шпинделя: радиус X = 0.
        val holeCenterX = 0.0
        // Торед детали — на Z = length (материал занимает 0..length).
        val holeFaceZ = workpiece.length

        // RPM
        val rpm = if (cutting.rpm > 0) cutting.rpm else {
            val Vc = p.cuttingSpeed
            if (p.holeDiameter > 0) Vc * 1000.0 / (Math.PI * p.holeDiameter) else 1000.0
        }

        val spindle = SpindleParams(speed = rpm, mode = SpindleMode.RPM)

        // ─── Подвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = holeCenterX, z = holeFaceZ + 5.0),
            spindle = spindle,
            notes = "Подвод к отверстию"
        ))

        // ─── Включение шпинделя и СОЖ ───
        passes.add(Pass(
            type = PassType.SpindleOn,
            point = Point(x = holeCenterX, z = holeFaceZ + 5.0),
            spindle = spindle,
            notes = "Включение шпинделя ${"%.0f".format(rpm)} об/мин"
        ))
        passes.add(Pass(
            type = PassType.CoolantOn,
            point = Point(x = holeCenterX, z = holeFaceZ + 5.0),
            notes = "Включение СОЖ"
        ))

        // ─── Быстрый подход к R-плоскости ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = holeCenterX, z = holeFaceZ + 2.0),
            spindle = spindle,
            notes = "Быстрый подход к R-плоскости"
        ))

        // ─── Циклическое сверление G83 ───
        var currentZ = holeFaceZ + 2.0
        val targetZ = holeFaceZ - p.holeDepth
        var peckIndex = 0

        while (currentZ > targetZ) {
            val nextZ = (currentZ - p.peckDepth).coerceAtLeast(targetZ)

            passes.add(Pass(
                type = PassType.Plunge,
                point = Point(x = holeCenterX, z = nextZ),
                feed = p.feedPerRev,
                spindle = spindle,
                notes = "Сверление ${++peckIndex}: Z${"%.1f".format(nextZ)} (глубина ${"%.1f".format(p.peckDepth)} мм)"
            ))

            // Отвод до R-плоскости (или на retractDistance)
            val retractZ = if (p.retractToR) holeFaceZ + 2.0 else nextZ + p.retractDistance
            passes.add(Pass(
                type = PassType.Rapid,
                point = Point(x = holeCenterX, z = retractZ),
                notes = "Отвод до R-плоскости"
            ))

            currentZ = nextZ
        }

        // ─── Отвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = holeCenterX + 5.0, z = holeFaceZ + 5.0),
            spindle = spindle,
            notes = "Отвод после сверления"
        ))

        // ─── Выключение ───
        passes.add(Pass(
            type = PassType.SpindleOff,
            point = Point(x = holeCenterX + 5.0, z = holeFaceZ + 5.0),
            notes = "Выключение шпинделя"
        ))
        passes.add(Pass(
            type = PassType.CoolantOff,
            point = Point(x = holeCenterX + 5.0, z = holeFaceZ + 5.0),
            notes = "Выключение СОЖ"
        ))

        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate {
        val p = params
        val numPecks = if (p.peckDepth > 0) (p.holeDepth / p.peckDepth).toInt().coerceAtLeast(1) else 1

        return PassEstimate(
            passCount = numPecks,
            estimatedCycleTimeSeconds = numPecks * 2.0,
            materialRemovalCm3 = Math.PI * p.holeDiameter * p.holeDiameter / 4.0 * p.holeDepth / 1000.0
        )
    }

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val p = params

        if (p.holeDiameter <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Диаметр отверстия должен быть > 0"))
        if (p.holeDepth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Глубина отверстия должна быть > 0"))
        if (p.peckDepth <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Шаг сверления должен быть > 0"))
        if (p.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))

        val ldRatio = if (p.holeDiameter > 0) p.holeDepth / p.holeDiameter else 0.0
        if (ldRatio > 10.0) issues.add(ValidationIssue(Severity.WARNING, "L/D = ${"%.1f".format(ldRatio)} > 10 — критически глубокое отверстие, рассмотрите DrillDeepHPC"))

        return issues
    }

    override fun defaultParams(): Params = Params()

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.G8xParams(
        cycleCode = "G83",
        roughingDepth = params.peckDepth,
        rPlane = params.retractDistance,
        zEnd = params.holeDepth,
        dwellSec = null,
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            holeDiameter = overrides["holeDiameter"] ?: d.holeDiameter,
            holeDepth = overrides["holeDepth"] ?: d.holeDepth,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            retractDistance = overrides["retractDistance"] ?: d.retractDistance,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            retractToR = (overrides["retractToR"] ?: if (d.retractToR) 1.0 else 0.0) > 0.5,
        )
    }
}
