package com.example.techcalc.cam.strategies

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.*
import kotlin.math.PI

/**
 * База токарно-фрезерных стратегий (ось C + приводной инструмент).
 *
 * Геометрия задаётся в нейтральных Pass (X — радиус, Z — ось, C — угол),
 * а способ вывода (прямой C или полярная интерполяция G12.1) определяется
 * постпроцессором по [CycleSettings.cAxisMode]. Поэтому стратегии всегда
 * работают только в режиме Expanded.
 */
abstract class CAxisStrategy<P : StrategyParameters> : CamStrategy<P> {
    override val supportedOutputModes: Set<OutputMode> = setOf(OutputMode.Expanded)
    override val forbiddenModifiers: Set<ModifierType> =
        setOf(ModifierType.SSV, ModifierType.LFV, ModifierType.ControlledExit)
    override val requiredCapabilities: Set<CapabilityRequirement> =
        setOf(CapabilityRequirement.CAxis, CapabilityRequirement.LiveTooling)

    /** Слоты M-кодов, обязательные для C-операций (пусто → NotApplicable). */
    protected open val requiredMCodeGroups: Set<MCodeGroup> = setOf(
        MCodeGroup.SpindleOrient,
        MCodeGroup.CAxisConnect1,
        MCodeGroup.CAxisDisconnect,
        MCodeGroup.LiveToolForward,
        MCodeGroup.LiveToolOff,
    )

    override fun isApplicable(ctx: CamContext, params: P): ApplicabilityResult {
        val caps = ctx.camProfile.capabilities
        if (!caps.cAxis) return ApplicabilityResult.NotApplicable("Операция требует ось C")
        if (!caps.liveTooling) {
            return ApplicabilityResult.NotApplicable("Операция требует приводной инструмент")
        }
        val missing = requiredMCodeGroups.filter { g ->
            ctx.camProfile.mCodes.none { it.group == g && it.code.isNotBlank() }
        }
        if (missing.isNotEmpty()) {
            return ApplicabilityResult.NotApplicable(
                "Профиль станка: не заданы M-коды для " + missing.joinToString(", ") { it.displayName }
            )
        }
        return ApplicabilityResult.Applicable
    }

    override fun estimatePasses(ctx: CamContext, params: P): PassEstimate =
        PassEstimate(passCount = 1, estimatedCycleTimeSeconds = 5.0, materialRemovalCm3 = 0.0)

    override fun validateParams(params: P): List<ValidationIssue> = emptyList()

    override fun machiningParams(params: P): MachiningParams =
        MachiningParams.GeneralParams(feedPerRev = 0.05, cuttingSpeed = 100.0)

    protected fun liveRpm(cuttingSpeed: Double, diameter: Double): Double =
        if (diameter > 0.0) (cuttingSpeed * 1000.0 / (PI * diameter)).coerceAtLeast(50.0) else 1000.0
}

/** Осевое сверление отверстия на торце со смещением от оси (C-позиция). */
class AxialDrillC : CAxisStrategy<AxialDrillC.Params>() {
    override val key = "axial_drill_c"
    override val displayName = "Осевое сверление на C"
    override val operationType = OperationType.AxialDrillingC
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("holeDiameter", "Диаметр отверстия", "мм", default = 8.0, min = 0.5, max = 50.0),
        ParamSpec("holeDepth", "Глубина отверстия", "мм", default = 20.0, min = 0.5, max = 200.0),
        ParamSpec("offsetDia", "Смещение от оси (диаметр)", "мм", default = 20.0, min = 0.0, max = 300.0),
        ParamSpec("angleDeg", "Угол C", "°", default = 0.0, min = 0.0, max = 360.0),
        ParamSpec("peckDepth", "Шаг сверления", "мм", default = 5.0, min = 0.5, max = 30.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.1, min = 0.02, max = 0.4),
    )

    data class Params(
        var cuttingSpeed: Double = 120.0,
        var holeDiameter: Double = 8.0,
        var holeDepth: Double = 20.0,
        var offsetDia: Double = 20.0,
        var angleDeg: Double = 0.0,
        var peckDepth: Double = 5.0,
        var feedPerRev: Double = 0.1,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            holeDiameter = overrides["holeDiameter"] ?: d.holeDiameter,
            holeDepth = overrides["holeDepth"] ?: d.holeDepth,
            offsetDia = overrides["offsetDia"] ?: d.offsetDia,
            angleDeg = overrides["angleDeg"] ?: d.angleDeg,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
        )
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val r = (params.offsetDia / 2.0).coerceAtLeast(0.0)
        val zFace = ctx.workpiece.length
        val safe = Point(r, zFace + 5.0)
        val c = params.angleDeg
        val live = SpindleParams(liveRpm(params.cuttingSpeed, params.holeDiameter), SpindleMode.RPM)
        val passes = mutableListOf<Pass>()

        passes.add(Pass(PassType.SpindleOrient, safe, cAngleDeg = c, notes = "Ориентация C=$c"))
        passes.add(Pass(PassType.CAxisConnect, safe, cAngleDeg = c, notes = "Подключить ось C"))
        passes.add(Pass(PassType.LiveToolOn, safe, spindle = live, cAngleDeg = c, notes = "Приводной инструмент"))
        passes.add(Pass(PassType.Rapid, Point(r, zFace + 2.0), cAngleDeg = c, notes = "Подход к R-плоскости"))

        var z = zFace + 2.0
        val target = zFace - params.holeDepth
        var peck = 0
        while (z > target + 1e-9) {
            val next = (z - params.peckDepth).coerceAtLeast(target)
            passes.add(Pass(
                type = PassType.Plunge,
                point = Point(r, next),
                feed = params.feedPerRev,
                cAngleDeg = c,
                notes = "Сверление ${++peck}: Z${"%.1f".format(next)}",
            ))
            passes.add(Pass(PassType.Rapid, Point(r, zFace + 2.0), cAngleDeg = c, notes = "Отвод стружки"))
            z = next
        }

        passes.add(Pass(PassType.Rapid, Point(r + 5.0, zFace + 5.0), cAngleDeg = c, notes = "Отвод"))
        passes.add(Pass(PassType.LiveToolOff, safe, cAngleDeg = c, notes = "Стоп привода"))
        passes.add(Pass(PassType.CAxisDisconnect, safe, cAngleDeg = c, notes = "Отключить ось C"))
        return passes
    }
}

/** Радиальное сверление на цилиндрической поверхности (сверление по X). */
class RadialDrillC : CAxisStrategy<RadialDrillC.Params>() {
    override val key = "radial_drill_c"
    override val displayName = "Радиальное сверление на C"
    override val operationType = OperationType.RadialDrillingC
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("holeDiameter", "Диаметр отверстия", "мм", default = 8.0, min = 0.5, max = 50.0),
        ParamSpec("holeDepth", "Глубина отверстия", "мм", default = 10.0, min = 0.5, max = 200.0),
        ParamSpec("zPos", "Позиция Z", "мм", default = 0.0, min = -1000.0, max = 1000.0),
        ParamSpec("angleDeg", "Угол C", "°", default = 0.0, min = 0.0, max = 360.0),
        ParamSpec("peckDepth", "Шаг сверления", "мм", default = 3.0, min = 0.5, max = 30.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.08, min = 0.02, max = 0.3),
    )

    data class Params(
        var cuttingSpeed: Double = 120.0,
        var holeDiameter: Double = 8.0,
        var holeDepth: Double = 10.0,
        var zPos: Double = 0.0,
        var angleDeg: Double = 0.0,
        var peckDepth: Double = 3.0,
        var feedPerRev: Double = 0.08,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            holeDiameter = overrides["holeDiameter"] ?: d.holeDiameter,
            holeDepth = overrides["holeDepth"] ?: d.holeDepth,
            zPos = overrides["zPos"] ?: d.zPos,
            angleDeg = overrides["angleDeg"] ?: d.angleDeg,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
        )
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val stockR = ctx.workpiece.outerDiameter / 2.0
        val safeR = stockR + 5.0
        val approachR = stockR + 2.0
        val c = params.angleDeg
        val z = params.zPos
        val live = SpindleParams(liveRpm(params.cuttingSpeed, params.holeDiameter), SpindleMode.RPM)
        val passes = mutableListOf<Pass>()

        passes.add(Pass(PassType.Rapid, Point(safeR, z), cAngleDeg = c, notes = "Подвод"))
        passes.add(Pass(PassType.SpindleOrient, Point(safeR, z), cAngleDeg = c, notes = "Ориентация C=$c"))
        passes.add(Pass(PassType.CAxisConnect, Point(safeR, z), cAngleDeg = c, notes = "Подключить ось C"))
        passes.add(Pass(PassType.LiveToolOn, Point(safeR, z), spindle = live, cAngleDeg = c, notes = "Приводной инструмент"))
        passes.add(Pass(PassType.Rapid, Point(approachR, z), cAngleDeg = c, notes = "Подход к поверхности"))

        val target = stockR - params.holeDepth
        var r = approachR
        var peck = 0
        while (r > target + 1e-9) {
            val next = (r - params.peckDepth).coerceAtLeast(target)
            passes.add(Pass(
                type = PassType.Plunge,
                point = Point(next, z),
                feed = params.feedPerRev,
                cAngleDeg = c,
                notes = "Сверление ${++peck}: Ø${"%.1f".format(next * 2.0)}",
            ))
            passes.add(Pass(PassType.Rapid, Point(approachR, z), cAngleDeg = c, notes = "Отвод стружки"))
            r = next
        }

        passes.add(Pass(PassType.Rapid, Point(safeR, z), cAngleDeg = c, notes = "Отвод"))
        passes.add(Pass(PassType.LiveToolOff, Point(safeR, z), cAngleDeg = c, notes = "Стоп привода"))
        passes.add(Pass(PassType.CAxisDisconnect, Point(safeR, z), cAngleDeg = c, notes = "Отключить ось C"))
        return passes
    }
}

/**
 * Торцевое фрезерование дугового паза на торце: резец на радиусе [radius]
 * проходит по дуге от [startAngle] до [endAngle]. X постоянен — это
 * обеспечивает корректную полярную интерполяцию Y↔C.
 */
class FaceMillC : CAxisStrategy<FaceMillC.Params>() {
    override val key = "face_mill_c"
    override val displayName = "Торцевое фрезерование на C"
    override val operationType = OperationType.FaceMillingC
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 150.0, min = 20.0, max = 400.0),
        ParamSpec("toolDiameter", "Диаметр фрезы", "мм", default = 8.0, min = 1.0, max = 50.0),
        ParamSpec("radius", "Радиус траектории", "мм", default = 20.0, min = 0.0, max = 300.0),
        ParamSpec("startAngle", "Начальный угол", "°", default = 0.0, min = 0.0, max = 360.0),
        ParamSpec("endAngle", "Конечный угол", "°", default = 90.0, min = 0.0, max = 360.0),
        ParamSpec("depth", "Глубина", "мм", default = 2.0, min = 0.1, max = 20.0),
        ParamSpec("feedMmPerMin", "Минутная подача", "мм/мин", default = 120.0, min = 1.0, max = 3000.0),
    )

    data class Params(
        var cuttingSpeed: Double = 150.0,
        var toolDiameter: Double = 8.0,
        var radius: Double = 20.0,
        var startAngle: Double = 0.0,
        var endAngle: Double = 90.0,
        var depth: Double = 2.0,
        var feedMmPerMin: Double = 120.0,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            toolDiameter = overrides["toolDiameter"] ?: d.toolDiameter,
            radius = overrides["radius"] ?: d.radius,
            startAngle = overrides["startAngle"] ?: d.startAngle,
            endAngle = overrides["endAngle"] ?: d.endAngle,
            depth = overrides["depth"] ?: d.depth,
            feedMmPerMin = overrides["feedMmPerMin"] ?: d.feedMmPerMin,
        )
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val r = params.radius
        val zFace = ctx.workpiece.length
        val safe = Point(r, zFace + 5.0)
        val live = SpindleParams(liveRpm(params.cuttingSpeed, params.toolDiameter), SpindleMode.RPM)
        val passes = mutableListOf<Pass>()

        passes.add(Pass(PassType.SpindleOrient, safe, cAngleDeg = params.startAngle, notes = "Ориентация C"))
        passes.add(Pass(PassType.CAxisConnect, safe, cAngleDeg = params.startAngle, notes = "Подключить ось C"))
        passes.add(Pass(PassType.LiveToolOn, safe, spindle = live, cAngleDeg = params.startAngle, notes = "Приводной инструмент"))
        passes.add(Pass(PassType.Rapid, Point(r, zFace + 2.0), cAngleDeg = params.startAngle, notes = "Подход"))
        passes.add(Pass(
            type = PassType.Plunge,
            point = Point(r, zFace - params.depth),
            feed = params.feedMmPerMin,
            feedMode = FeedMode.MmPerMin,
            cAngleDeg = params.startAngle,
            notes = "Врезание",
        ))

        val span = params.endAngle - params.startAngle
        val steps = kotlin.math.max(1, (kotlin.math.abs(span) / 5.0).toInt())
        var a = params.startAngle
        for (i in 1..steps) {
            a = params.startAngle + span * i / steps
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(r, zFace - params.depth),
                feed = params.feedMmPerMin,
                feedMode = FeedMode.MmPerMin,
                cAngleDeg = a,
                notes = "Фрезерование C=${"%.1f".format(a)}",
            ))
        }

        passes.add(Pass(PassType.Rapid, Point(r, zFace + 5.0), cAngleDeg = params.endAngle, notes = "Отвод"))
        passes.add(Pass(PassType.LiveToolOff, safe, cAngleDeg = params.endAngle, notes = "Стоп привода"))
        passes.add(Pass(PassType.CAxisDisconnect, safe, cAngleDeg = params.endAngle, notes = "Отключить ось C"))
        return passes
    }
}

/** Фрезерование лыски (паза) вдоль Z на заданном угле C. */
class SlotFlatC : CAxisStrategy<SlotFlatC.Params>() {
    override val key = "slot_flat_c"
    override val displayName = "Паз/лыска на C"
    override val operationType = OperationType.SlotMillingC
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 150.0, min = 20.0, max = 400.0),
        ParamSpec("toolDiameter", "Диаметр фрезы", "мм", default = 10.0, min = 1.0, max = 50.0),
        ParamSpec("depth", "Глубина лыски", "мм", default = 2.0, min = 0.1, max = 50.0),
        ParamSpec("zStart", "Начало Z", "мм", default = 0.0, min = -1000.0, max = 1000.0),
        ParamSpec("zEnd", "Конец Z", "мм", default = 40.0, min = -1000.0, max = 1000.0),
        ParamSpec("angleDeg", "Угол C", "°", default = 0.0, min = 0.0, max = 360.0),
        ParamSpec("feedMmPerMin", "Минутная подача", "мм/мин", default = 150.0, min = 1.0, max = 3000.0),
    )

    data class Params(
        var cuttingSpeed: Double = 150.0,
        var toolDiameter: Double = 10.0,
        var depth: Double = 2.0,
        var zStart: Double = 0.0,
        var zEnd: Double = 40.0,
        var angleDeg: Double = 0.0,
        var feedMmPerMin: Double = 150.0,
    ) : StrategyParameters()

    override fun defaultParams(): Params = Params()

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            toolDiameter = overrides["toolDiameter"] ?: d.toolDiameter,
            depth = overrides["depth"] ?: d.depth,
            zStart = overrides["zStart"] ?: d.zStart,
            zEnd = overrides["zEnd"] ?: d.zEnd,
            angleDeg = overrides["angleDeg"] ?: d.angleDeg,
            feedMmPerMin = overrides["feedMmPerMin"] ?: d.feedMmPerMin,
        )
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val stockR = ctx.workpiece.outerDiameter / 2.0
        val safeR = stockR + 5.0
        // Центр фрезы: поверхность минус глубина плюс радиус инструмента.
        val cutR = (stockR - params.depth + params.toolDiameter / 2.0).coerceAtLeast(0.0)
        val c = params.angleDeg
        val live = SpindleParams(liveRpm(params.cuttingSpeed, params.toolDiameter), SpindleMode.RPM)
        val passes = mutableListOf<Pass>()

        passes.add(Pass(PassType.Rapid, Point(safeR, params.zStart), cAngleDeg = c, notes = "Подвод"))
        passes.add(Pass(PassType.SpindleOrient, Point(safeR, params.zStart), cAngleDeg = c, notes = "Ориентация C=$c"))
        passes.add(Pass(PassType.CAxisConnect, Point(safeR, params.zStart), cAngleDeg = c, notes = "Подключить ось C"))
        passes.add(Pass(PassType.LiveToolOn, Point(safeR, params.zStart), spindle = live, cAngleDeg = c, notes = "Приводной инструмент"))
        passes.add(Pass(PassType.Rapid, Point(cutR, params.zStart), cAngleDeg = c, notes = "Зарезание"))
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(cutR, params.zEnd),
            feed = params.feedMmPerMin,
            feedMode = FeedMode.MmPerMin,
            cAngleDeg = c,
            notes = "Фрезерование лыски",
        ))
        passes.add(Pass(PassType.Rapid, Point(safeR, params.zEnd), cAngleDeg = c, notes = "Отвод"))
        passes.add(Pass(PassType.LiveToolOff, Point(safeR, params.zEnd), cAngleDeg = c, notes = "Стоп привода"))
        passes.add(Pass(PassType.CAxisDisconnect, Point(safeR, params.zEnd), cAngleDeg = c, notes = "Отключить ось C"))
        return passes
    }
}
