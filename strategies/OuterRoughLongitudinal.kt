package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.max
import kotlin.math.min

/**
 * Черновое продольное точение (G71 тип I).
 *
 * Применяется для цилиндрических деталей с монотонным контуром по X и Z.
 * Первый кадр контура — только по X (обязательное требование G71).
 *
 * Поддерживаемые режимы: CYCLES (G71), SIMPLE_MOVES (лестница G90).
 * Запрещённые модификаторы: ControlledExit.
 *
 * Источники:
 *   • FANUC 0i-TF Plus Programming Manual (B-63947) — цикл G71
 *   • Sandvik Coromant — Metal Cutting Technology
 */
class OuterRoughLongitudinal : CamStrategy<OuterRoughLongitudinal.Params> {
    override val key = "outer_rough_longitudinal"
    override val displayName = "Черновое продольное точение (G71)"
    override val operationType = OperationType.ExternalTurning
    override val supportedOutputModes = setOf(OutputMode.Cycles, OutputMode.Expanded)
    override val forbiddenModifiers = setOf(ModifierType.ControlledExit)
    override val requiredToolKinds = setOf(HolderType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 250.0, min = 20.0, max = 600.0),
        ParamSpec("depthOfCut", "Глубина резания", "мм", default = 2.0, min = 0.1, max = 6.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.25, min = 0.02, max = 1.0),
    )

    /** Параметры стратегии */
    data class Params(
        var cuttingSpeed: Double = 250.0,    // скорость резания, м/мин
        var depthOfCut: Double = 2.0,       // глубина резания, мм (по радиусу)
        var feedPerRev: Double = 0.25,       // подача на оборот, мм/об
        var stockRemoval: Double = 0.0,      // общий припуск на чистовую, мм
        var finishAllowance: Double = 0.3,   // припуск на чистовую (U), мм
        var retractAmount: Double = 0.5,     // отвод (e), мм
        var leadInDistance: Double = 5.0,    // подвод, мм
        var leadOutDistance: Double = 2.0,   // отвод после контура, мм
        var springPass: Boolean = false,     // пружинный проход для Ra
    ) : StrategyParameters()

    override fun isApplicable(ctx: CamContext, params: Params): ApplicabilityResult {
        // Проверка: заготовка полнотелая или труба — оба подходят
        // Проверка: материал задан
        if (ctx.material.E <= 0.0) {
            return ApplicabilityResult.NotApplicable("Модуль упругости материала не задан")
        }

        // Проверка: есть ли результат деформации для предупреждения
        val deformWarning = ctx.deformResult?.let { d ->
            if (!d.isElastic) "Обнаружена пластическая деформация заготовки — снизьте давление зажима или глубину резания"
            else null
        }

        return if (deformWarning != null) {
            ApplicabilityResult.ApplicableWithWarning(deformWarning)
        } else {
            ApplicabilityResult.Applicable
        }
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val contour = ctx.contour
        if (contour != null && contour.segments.isNotEmpty()) {
            return generateFromContour(ctx, p, contour)
        }
        val passes = mutableListOf<Pass>()
        val workpiece = ctx.workpiece
        val tool = ctx.tool
        val cutting = ctx.cutting

        val stockDia = workpiece.outerDiameter
        val targetDia = if (cutting.cutDiameter > 0) cutting.cutDiameter else stockDia
        val length = workpiece.length
        val eMPa = ctx.material.E * 1000.0

        // RPM из контекста или расчёт из Vc
        val rpm = if (cutting.rpm > 0) cutting.rpm else {
            val Vc = p.cuttingSpeed
            if (targetDia > 0) Vc * 1000.0 / (Math.PI * targetDia) else 1000.0
        }

        // Шпиндель: в CSS speed — это Vc (м/мин), в RPM — обороты.
        val useCss = cutting.speedMode && cutting.cutDiameter > 0
        val spindle = SpindleParams(
            speed = if (useCss) p.cuttingSpeed else rpm,
            mode = if (useCss) SpindleMode.CSS else SpindleMode.RPM,
        )

        // ─── Подвод ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 2.0, z = length + 5.0),
            spindle = spindle,
            notes = "Подвод к заготовке"
        ))

        // ─── Включение шпинделя и СОЖ ───
        passes.add(Pass(
            type = PassType.SpindleOn,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 2.0, z = length + 5.0),
            spindle = spindle,
            notes = "Включение шпинделя ${"%.0f".format(rpm)} об/мин"
        ))
        passes.add(Pass(
            type = PassType.CoolantOn,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 2.0, z = length + 5.0),
            notes = "Включение СОЖ"
        ))

        // ─── Трапецеидальное врезание (если модификатор) ───
        if (p.feedPerRev > 0) {
            passes.add(Pass(
                type = PassType.EntryRamp,
                point = Point(x = stockDia / 2.0, z = length),
                feed = p.feedPerRev * 0.25,
                spindle = spindle,
                notes = "Трапецеидальное врезание (снижение подачи ×0.25)"
            ))
        }

        // ─── Черновые проходы (продольная лестница) ───
        var currentDia = stockDia
        val targetWithStock = targetDia + p.stockRemoval
        val ap = p.depthOfCut // по радиусу
        val zStart = length

        var passIndex = 0
        while (currentDia > targetWithStock + 0.01 && ap > 0.001) {
            val nextDia = (currentDia - ap * 2.0).coerceAtLeast(targetWithStock)
            val nextR = nextDia / 2.0

            // Подход к началу прохода на рабочем радиусе (у торца).
            passes.add(Pass(
                type = PassType.Rapid,
                point = Point(x = nextR, z = zStart),
                spindle = spindle,
                notes = "Подход к проходу ${passIndex + 1}"
            ))

            // Продольный рез на постоянном X до торца Z=0.
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = nextR, z = 0.0),
                feed = p.feedPerRev,
                spindle = spindle,
                notes = "Черновой проход ${++passIndex}: Ø${"%.1f".format(nextDia)}"
            ))

            // Отвод по X и возврат к началу следующего прохода.
            passes.add(Pass(
                type = PassType.Rapid,
                point = Point(x = nextR + p.retractAmount, z = 0.0),
                notes = "Отвод"
            ))
            passes.add(Pass(
                type = PassType.Rapid,
                point = Point(x = nextR + p.retractAmount, z = zStart),
                notes = "Возврат"
            ))

            currentDia = nextDia
        }

        // ─── Чистовой выход по контуру на постоянном X ───
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = targetDia / 2.0, z = length),
            spindle = spindle,
            notes = "Подход к чистовому выходу"
        ))
        passes.add(Pass(
            type = PassType.ExitRamp,
            point = Point(x = targetDia / 2.0, z = 0.0),
            feed = p.feedPerRev * 0.3,
            spindle = spindle,
            notes = "Выход с понижением подачи"
        ))

        // ─── Пружинный проход (если модификатор) ───
        if (p.springPass) {
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = targetDia / 2.0, z = 0.0),
                feed = p.feedPerRev,
                spindle = spindle,
                notes = "Пружинный проход (без съёма)"
            ))
        }

        // ─── Выключение шпинделя ───
        passes.add(Pass(
            type = PassType.SpindleOff,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 2.0, z = length + 5.0),
            notes = "Выключение шпинделя"
        ))

        // ─── Выключение СОЖ ───
        passes.add(Pass(
            type = PassType.CoolantOff,
            point = Point(x = stockDia / 2.0 + p.leadInDistance + 2.0, z = length + 5.0),
            notes = "Выключение СОЖ"
        ))

        return passes
    }

    /**
     * Точение по контуру CAD: черновые горизонтали до контура + чистовой
     * проход по сегментам (прямые → Linear, дуги → Arc).
     */
    private fun generateFromContour(ctx: CamContext, p: Params, contour: CamContour): List<Pass> {
        val passes = mutableListOf<Pass>()
        val workpiece = ctx.workpiece
        val cutting = ctx.cutting

        val stockR = workpiece.outerDiameter / 2.0
        val rpm = if (cutting.rpm > 0) cutting.rpm else {
            if (workpiece.outerDiameter > 0) p.cuttingSpeed * 1000.0 / (Math.PI * workpiece.outerDiameter) else 1000.0
        }
        val useCss = cutting.speedMode && cutting.cutDiameter > 0
        val spindle = SpindleParams(
            speed = if (useCss) p.cuttingSpeed else rpm,
            mode = if (useCss) SpindleMode.CSS else SpindleMode.RPM,
        )

        val clearance = stockR + p.leadInDistance + 2.0
        val zStart = workpiece.length + p.leadOutDistance

        passes.add(Pass(PassType.Rapid, Point(clearance, zStart), spindle = spindle, notes = "Подвод"))
        passes.add(Pass(PassType.SpindleOn, Point(clearance, zStart), spindle = spindle, notes = "Шпиндель"))
        passes.add(Pass(PassType.CoolantOn, Point(clearance, zStart), notes = "СОЖ"))

        // ─── Черновые проходы: горизонтали на уменьшающихся радиусах ───
        val ap = if (p.depthOfCut > 0) p.depthOfCut else 2.0
        val rMin = contour.minRadius + p.finishAllowance + p.stockRemoval
        var r = stockR
        var idx = 0
        while (r > rMin + 0.01) {
            val nextR = (r - ap).coerceAtLeast(rMin)
            val zCut = ContourIntersection.rightmostZ(nextR, contour)
            if (zCut != null) {
                passes.add(Pass(PassType.Rapid, Point(nextR, zStart), spindle = spindle, notes = "Подвод по Z"))
                passes.add(
                    Pass(
                        type = PassType.Linear,
                        point = Point(nextR, zCut),
                        feed = p.feedPerRev,
                        spindle = spindle,
                        notes = "Черновой ${++idx}: Ø${"%.1f".format(nextR * 2.0)} Z${"%.1f".format(zCut)}",
                    )
                )
                passes.add(Pass(PassType.Rapid, Point(clearance, zCut), spindle = spindle, notes = "Отвод"))
            }
            r = nextR
        }

        // ─── Чистовой проход по контуру ───
        for (seg in contour.segments) {
            when (seg) {
                is ContourSegment.Line -> passes.add(
                    Pass(
                        type = PassType.Linear,
                        point = Point(seg.end.x, seg.end.z),
                        feed = p.feedPerRev * 0.5,
                        spindle = spindle,
                        isProfile = true,
                        notes = "Чистовой по контуру",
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
                        notes = "Чистовая дуга",
                    )
                )
            }
        }

        passes.add(Pass(PassType.SpindleOff, Point(clearance, zStart), notes = "Стоп шпинделя"))
        passes.add(Pass(PassType.CoolantOff, Point(clearance, zStart), notes = "СОЖ off"))
        return passes
    }

    override fun estimatePasses(ctx: CamContext, params: Params): PassEstimate {
        val p = params
        val workpiece = ctx.workpiece
        val stockDia = workpiece.outerDiameter
        val targetDia = if (ctx.cutting.cutDiameter > 0) ctx.cutting.cutDiameter else stockDia
        val length = workpiece.length

        val totalDepth = (stockDia - targetDia) / 2.0
        val numPasses = if (p.depthOfCut > 0) (totalDepth / p.depthOfCut).toInt().coerceAtLeast(1) else 1

        // Оценка времени: каждый проход ~0.5-2 сек (зависит от длин��)
        val cycleTimeSeconds = numPasses * 1.5

        // Объём съёма (приблизительно)
        val materialRemovalCm3 = Math.PI * (stockDia * stockDia - targetDia * targetDia) / 4.0 * length / 1000.0

        return PassEstimate(
            passCount = numPasses,
            estimatedCycleTimeSeconds = cycleTimeSeconds,
            materialRemovalCm3 = materialRemovalCm3
        )
    }

    override fun validateParams(params: Params): List<ValidationIssue> {
        val issues = mutableListOf<ValidationIssue>()
        val p = params

        if (p.depthOfCut <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Глубина резания должна быть > 0"))
        if (p.feedPerRev <= 0.0) issues.add(ValidationIssue(Severity.DANGER, "Подача должна быть > 0"))
        if (p.stockRemoval < 0.0) issues.add(ValidationIssue(Severity.DANGER, "Припуск не может быть отрицательным"))
        if (p.retractAmount < 0.0) issues.add(ValidationIssue(Severity.DANGER, "Отвод не может быть отрицательным"))

        return issues
    }

    override fun defaultParams(): Params = Params()

    override fun machiningParams(params: Params): MachiningParams = MachiningParams.G71Params(
        roughingDepth = params.depthOfCut,
        retract = params.retractAmount,
        finishAllowance = params.finishAllowance,
        feedPerRev = params.feedPerRev,
        cuttingSpeed = params.cuttingSpeed,
    )

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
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
