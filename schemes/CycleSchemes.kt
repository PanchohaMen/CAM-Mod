package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ApplicabilityResult
import com.example.techcalc.cam.core.ApproachRetract
import com.example.techcalc.cam.core.AxisOrder
import com.example.techcalc.cam.core.CycleSpec
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamKind
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.PathScheme
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.Point
import com.example.techcalc.cam.core.SchemeParams
import com.example.techcalc.cam.core.SpindleMode
import com.example.techcalc.cam.core.SpindleParams
import com.example.techcalc.cam.core.ContourSegment
import com.example.techcalc.cam.core.ArcGeometry
import kotlin.math.PI

/**
 * Схемы для явных циклов Fanuc, выбираемых пользователем.
 */

/** G73 — копирование контура (поковка/отливка). */
class ContourCopyScheme : PathScheme<ContourCopyScheme.Params> {
    override val id = "contour_copy"
    override val displayName = "Копия контура (G73)"
    override val applicableTo = setOf(OperationType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 200.0, min = 20.0, max = 500.0),
        ParamSpec("depthOfCut", "Суммарный припуск U", "мм", default = 3.0, min = 0.2, max = 20.0),
        ParamSpec("cuts", "Число проходов R", "", default = 5.0, min = 1.0, max = 40.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.2, min = 0.02, max = 0.8),
    )

    data class Params(
        var cuttingSpeed: Double = 200.0,
        var depthOfCut: Double = 3.0,
        var cuts: Int = 5,
        var finishAllowance: Double = 3.0,
        var feedPerRev: Double = 0.2,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val contour = ctx.contour
        if (contour != null && contour.segments.isNotEmpty()) {
            // G73 повторяет КОНТУР: отдаём его как профиль (isProfile).
            val passes = mutableListOf<Pass>()
            val rpm = if (ctx.cutting.rpm > 0) ctx.cutting.rpm else
                (if (ctx.workpiece.outerDiameter > 0)
                    params.cuttingSpeed * 1000.0 / (Math.PI * ctx.workpiece.outerDiameter) else 1000.0)
            val spindle = SpindleParams(rpm, SpindleMode.RPM)
            val zStart = ctx.workpiece.length + 2.0
            val xStart = contour.maxRadius + 2.0
            passes.add(Pass(PassType.Rapid, Point(xStart, zStart), spindle = spindle, notes = "Подвод к контуру"))
            passes.add(Pass(PassType.SpindleOn, Point(xStart, zStart), spindle = spindle, notes = "Шпиндель"))
            passes.add(Pass(PassType.CoolantOn, Point(xStart, zStart), notes = "СОЖ"))
            contour.segments.forEach { seg ->
                when (seg) {
                    is ContourSegment.Line -> passes.add(
                        Pass(
                            type = PassType.Linear,
                            point = Point(seg.end.x, seg.end.z),
                            feed = params.feedPerRev,
                            spindle = spindle,
                            isProfile = true,
                            notes = "Контур (G73)",
                        )
                    )

                    is ContourSegment.Arc -> passes.add(
                        Pass(
                            type = PassType.Arc,
                            point = Point(seg.end.x, seg.end.z),
                            feed = params.feedPerRev,
                            spindle = spindle,
                            arc = ArcGeometry(seg.center.x, seg.center.z, seg.radius, seg.clockwise, seg.start.x, seg.start.z),
                            isProfile = true,
                            notes = "Дуга контура (G73)",
                        )
                    )
                }
            }
            passes.add(Pass(PassType.SpindleOff, Point(xStart, zStart), notes = "Стоп"))
            passes.add(Pass(PassType.CoolantOff, Point(xStart, zStart), notes = "СОЖ off"))
            return passes
        }
        // Без контура — черновая лестница.
        return LongLayersScheme().generate(ctx, LongLayersScheme.Params())
    }

    override fun preferredCycles(): List<String> = listOf("G73", "G70")
    override fun preferredCycleHint(): String = "G73"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            cuts = (overrides["cuts"] ?: d.cuts.toDouble()).toInt(),
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            // В G73 параметр R — число повторов контура, а не отвод.
            retract = p.cuts.toDouble(),
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams {
        val p = paramsFromMap(overrides)
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            // В G73 параметр R — число повторов контура, а не отвод.
            retract = p.cuts.toDouble(),
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}

/** G90 — продольный цикл точения (с конусностью R). */
class LongitudinalCycleScheme : PathScheme<LongitudinalCycleScheme.Params> {
    override val id = "longitudinal_cycle"
    override val displayName = "Продольный цикл (G90)"
    override val applicableTo = setOf(OperationType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 250.0, min = 20.0, max = 600.0),
        ParamSpec("depthOfCut", "Глубина за проход", "мм", default = 2.0, min = 0.1, max = 6.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.25, min = 0.02, max = 1.0),
        ParamSpec("taperR", "Конусность R", "мм", default = 0.0, min = -50.0, max = 50.0),
    )

    data class Params(
        var cuttingSpeed: Double = 250.0,
        var depthOfCut: Double = 2.0,
        var feedPerRev: Double = 0.25,
        var taperR: Double = 0.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        LongLayersScheme().generate(
            ctx,
            LongLayersScheme.Params(
                cuttingSpeed = params.cuttingSpeed,
                depthOfCut = params.depthOfCut,
                feedPerRev = params.feedPerRev,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G90")
    override fun preferredCycleHint(): String = "G90"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            taperR = overrides["taperR"] ?: d.taperR,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            retract = 0.5,
            finishAllowance = 0.0,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
            taperR = p.taperR.takeIf { kotlin.math.abs(it) > 1e-9 },
        )
    }

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams {
        val p = paramsFromMap(overrides)
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            retract = 0.5,
            finishAllowance = 0.0,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
            taperR = p.taperR.takeIf { kotlin.math.abs(it) > 1e-9 },
        )
    }
}

/** G94 — торцевой цикл точения с припуском по торцу и безопасным подъездом. */
class FaceCycleScheme : PathScheme<FaceCycleScheme.Params> {
    override val id = "face_cycle"
    override val displayName = "Торцевой цикл (G94)"
    override val applicableTo = setOf(OperationType.Facing)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 200.0, min = 20.0, max = 500.0),
        ParamSpec("depthOfCut", "Глубина за проход", "мм", default = 1.0, min = 0.1, max = 5.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.6),
        ParamSpec("taperR", "Конусность R (осевая)", "мм", default = 0.0, min = -50.0, max = 50.0),
        ParamSpec("safeApproachX", "Безопасный подъезд X (отступ от Ø)", "мм", default = 2.0, min = 0.1, max = 50.0),
        ParamSpec("safeApproachZ", "Безопасный подъезд Z (воздушный зазор)", "мм", default = 2.0, min = 0.1, max = 50.0),
        ParamSpec("springPassZ", "Финишный припуск Z", "мм", default = 0.15, min = 0.01, max = 1.0),
        ParamSpec("toolRadius", "Радиус пластины rε", "мм", default = 0.8, min = 0.2, max = 3.0),
        ParamSpec("cssMode", "CSS (G96) по умолчанию", "", default = 1.0, kind = ParamKind.Boolean),
        ParamSpec("allowNegativeX", "Убирать пенёк (ход X < 0)", "", default = 0.0, kind = ParamKind.Boolean),
        ParamSpec("finishFeedFactor", "Множитель подачи чистового", "", default = 0.7, min = 0.3, max = 0.9),
    )

    data class Params(
        var cuttingSpeed: Double = 200.0,
        var depthOfCut: Double = 1.0,
        var feedPerRev: Double = 0.15,
        var taperR: Double = 0.0,
        var safeApproachX: Double = 2.0,
        var safeApproachZ: Double = 2.0,
        var springPassZ: Double = 0.15,
        var toolRadius: Double = 0.8,
        var cssMode: Boolean = true,
        var allowNegativeX: Boolean = false,
        var finishFeedFactor: Double = 0.7,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun isApplicable(ctx: CamContext, overrides: Map<String, Double>): ApplicabilityResult {
        val params = paramsFromMap(overrides)
        return when {
            ctx.workpiece.outerDiameter <= 0.0 ->
                ApplicabilityResult.NotApplicable("Диаметр заготовки должен быть > 0")
            ctx.faceAllowance <= 0.0 ->
                ApplicabilityResult.NotApplicable("Припуск на торец не задан")
            params.allowNegativeX && !ctx.camProfile.capabilities.supportsNegativeX ->
                ApplicabilityResult.NotApplicable("Станок не поддерживает ход X < 0")
            else -> ApplicabilityResult.Applicable
        }
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val wp = ctx.workpiece
        val faceAllowance = ctx.faceAllowance
        // Отказ до генерации — пустой список; UI покажет причину через isApplicable.
        if (wp.outerDiameter <= 0.0 || faceAllowance <= 0.0) return emptyList()

        val rMax = wp.outerDiameter / 2.0
        val rMin = if (wp.innerDiameter > 0.0) {
            ((wp.innerDiameter / 2.0) - 1.0).coerceAtLeast(0.0)
        } else if (params.allowNegativeX && ctx.camProfile.capabilities.supportsNegativeX) {
            -params.toolRadius
        } else {
            0.0
        }
        val zFinal = 0.0
        // Ограничиваем эффективный пружинный припуск долей припуска —
        // иначе при малом припуске чистовой съём тяжелее чернового.
        val zSpringEff = zFinal + minOf(params.springPassZ, faceAllowance * 0.3)

        val spindle = SpindleParams(
            speed = if (params.cssMode) params.cuttingSpeed
                    else params.cuttingSpeed * 1000.0 / (PI * wp.outerDiameter),
            mode = if (params.cssMode) SpindleMode.CSS else SpindleMode.RPM,
            maxRpm = ctx.camProfile.capabilities.maxRPM,
        )
        val safeX = rMax + params.safeApproachX
        val safeZ = faceAllowance + params.safeApproachZ

        val passes = mutableListOf<Pass>()
        passes += ApproachRetract.approach(ctx.startPoint, safeX, safeZ, AxisOrder.Z_THEN_X)
        passes += Pass(PassType.SpindleOn, Point(safeX, safeZ), spindle = spindle)
        passes += Pass(PassType.CoolantOn, Point(safeX, safeZ))

        val feedMax = ctx.toolAssembly?.insert?.feedMax ?: 0.0
        val roughFeed = if (feedMax > 0.0) params.feedPerRev.coerceAtMost(feedMax) else params.feedPerRev
        val finishFeed = (roughFeed * params.finishFeedFactor).coerceAtMost(roughFeed)

        // Черновые проходы: faceAllowance → zSpringEff (шаг depthOfCut).
        var currentZ = faceAllowance
        while (currentZ - params.depthOfCut > zSpringEff + 1e-6) {
            currentZ -= params.depthOfCut
            passes += Pass(
                PassType.Linear, Point(rMin, currentZ), feed = roughFeed,
                isProfile = false, cycleSpec = CycleSpec.FaceG94,
            )
        }
        if (currentZ > zSpringEff + 1e-6) {
            passes += Pass(
                PassType.Linear, Point(rMin, zSpringEff), feed = roughFeed,
                isProfile = false, cycleSpec = CycleSpec.FaceG94,
            )
        }
        // Финальный проход строго в Z0.
        passes += Pass(
            PassType.Linear, Point(rMin, zFinal), feed = finishFeed,
            isProfile = false, cycleSpec = CycleSpec.FaceG94,
        )

        passes += ApproachRetract.retract(rMin, zFinal, safeX, safeZ, AxisOrder.Z_THEN_X)
        passes += Pass(PassType.SpindleOff, Point(safeX, safeZ))
        passes += Pass(PassType.CoolantOff, Point(safeX, safeZ))
        return passes
    }

    override fun preferredCycles(): List<String> = listOf("G94")
    override fun preferredCycleHint(): String = "G94"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            taperR = overrides["taperR"] ?: d.taperR,
            safeApproachX = overrides["safeApproachX"] ?: d.safeApproachX,
            safeApproachZ = overrides["safeApproachZ"] ?: d.safeApproachZ,
            springPassZ = overrides["springPassZ"] ?: d.springPassZ,
            toolRadius = overrides["toolRadius"] ?: d.toolRadius,
            cssMode = (overrides["cssMode"] ?: if (d.cssMode) 1.0 else 0.0) > 0.5,
            allowNegativeX = (overrides["allowNegativeX"] ?: if (d.allowNegativeX) 1.0 else 0.0) > 0.5,
            finishFeedFactor = overrides["finishFeedFactor"] ?: d.finishFeedFactor,
        )
    }

    override fun defaultMachiningParams(): MachiningParams = buildMachining(Params(), null)

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams =
        buildMachining(paramsFromMap(overrides), null)

    override fun machiningParamsFor(ctx: CamContext, overrides: Map<String, Double>): MachiningParams? = when {
        ctx.workpiece.outerDiameter <= 0.0 -> null
        else -> buildMachining(paramsFromMap(overrides), ctx)
    }

    private fun buildMachining(p: Params, ctx: CamContext?): MachiningParams {
        val supportsNeg = ctx?.camProfile?.capabilities?.supportsNegativeX ?: false
        val diameter = ctx?.workpiece?.outerDiameter ?: 0.0
        return com.example.techcalc.cam.core.MachiningParams.GeneralParams(
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
            cssMode = p.cssMode,
            spindleRpm = if (diameter > 0.0) p.cuttingSpeed * 1000.0 / (PI * diameter) else null,
            finishFeedFactor = p.finishFeedFactor,
        )
    }
}

/**
 * Сверлильная/резьбовая группа G81…G89 (сверление, зенкование, развёртывание).
 * Код цикла выбирается параметром `cycleCode` (1…9 → G81…G89).
 */
class CannedDrillScheme : PathScheme<CannedDrillScheme.Params> {
    override val id = "canned_drill"
    override val displayName = "Сверлильная группа (G81…G89)"
    override val applicableTo = setOf(OperationType.Drilling)
    override val parameterSpec = listOf(
        ParamSpec(
            "cycleCode", "Цикл: 1=G81,2=G82,3=G83,4=G84,5=G85,6=G86,7=G87,8=G88,9=G89", "",
            default = 3.0, min = 1.0, max = 9.0,
        ),
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.4),
        ParamSpec("holeDiameter", "Диаметр отверстия", "мм", default = 10.0, min = 0.5, max = 50.0),
        ParamSpec("peckDepth", "Шаг пека/выдержка", "мм", default = 5.0, min = 0.2, max = 30.0),
    )

    data class Params(
        var cycleCode: Int = 3,
        var cuttingSpeed: Double = 120.0,
        var feedPerRev: Double = 0.15,
        var holeDiameter: Double = 10.0,
        var holeDepth: Double = 40.0,
        var peckDepth: Double = 5.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        AxialHoleScheme().generate(
            ctx,
            AxialHoleScheme.Params(
                cuttingSpeed = params.cuttingSpeed,
                holeDiameter = params.holeDiameter,
                holeDepth = params.holeDepth,
                peckDepth = params.peckDepth,
                feedPerRev = params.feedPerRev,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G81", "G82", "G83", "G84", "G85", "G86", "G87", "G88", "G89")
    override fun preferredCycleHint(): String = "G83"
    override fun preferredCycleHint(overrides: Map<String, Double>): String =
        "G${80 + paramsFromMap(overrides).cycleCode.coerceIn(1, 9)}"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cycleCode = (overrides["cycleCode"] ?: d.cycleCode.toDouble()).toInt(),
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            holeDiameter = overrides["holeDiameter"] ?: d.holeDiameter,
            holeDepth = overrides["holeDepth"] ?: d.holeDepth,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G8xParams(
            cycleCode = "G83",
            roughingDepth = p.peckDepth,
            rPlane = 1.0,
            zEnd = p.holeDepth,
            dwellSec = null,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams {
        val p = paramsFromMap(overrides)
        return com.example.techcalc.cam.core.MachiningParams.G8xParams(
            cycleCode = "G83",
            roughingDepth = p.peckDepth,
            rPlane = 1.0,
            zEnd = p.holeDepth,
            dwellSec = null,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}
