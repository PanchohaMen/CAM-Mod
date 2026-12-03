package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ApplicabilityResult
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
import kotlin.math.ceil

/**
 * Торцевая канавка (цикл G74).
 *
 * Канавка прорезается на торце: несколько врезаний по X (ширина задаётся
 * шириной пластины W), пеки по Z до глубины. Число дорожек считается из
 * ширины канавки и ширины пластины (перекрытие 30%):
 *
 *   step = 0.7 · W;  n = ceil((width − W) / step) + 1
 *
 * P (шаг по X) и Q (пек по Z) выводятся в микронах постпроцессором.
 */
class FaceGrooveScheme : PathScheme<FaceGrooveScheme.Params> {
    override val id = "face_groove"
    override val displayName = "Торцевая канавка (G74)"
    override val applicableTo = setOf(OperationType.Grooving)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 90.0, min = 20.0, max = 250.0),
        ParamSpec("startDiameter", "Начальный Ø канавки", "мм", default = 40.0, min = 5.0, max = 500.0),
        ParamSpec("grooveWidth", "Ширина канавки", "мм", default = 6.0, min = 0.5, max = 60.0),
        ParamSpec("grooveDepth", "Глубина по Z", "мм", default = 3.0, min = 0.2, max = 30.0),
        ParamSpec("plateWidthW", "Ширина пластины W (0 = из сборки)", "мм", default = 0.0, min = 0.0, max = 20.0),
        ParamSpec("peckDepth", "Шаг врезания по Z", "мм", default = 1.0, min = 0.2, max = 10.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.08, min = 0.02, max = 0.3),
        ParamSpec("retract", "Отвод R", "мм", default = 0.5, min = 0.1, max = 5.0),
        ParamSpec("safeApproach", "Безопасный зазор", "мм", default = 2.0, min = 0.5, max = 20.0),
    )

    data class Params(
        var cuttingSpeed: Double = 90.0,
        var startDiameter: Double = 40.0,
        var grooveWidth: Double = 6.0,
        var grooveDepth: Double = 3.0,
        var plateWidthW: Double = 0.0,
        var peckDepth: Double = 1.0,
        var feedPerRev: Double = 0.08,
        var retract: Double = 0.5,
        var safeApproach: Double = 2.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    private fun widthFor(ctx: CamContext, p: Params): Double =
        p.plateWidthW.takeIf { it > 0.0 } ?: ctx.toolAssembly?.insert?.grooveWidthW ?: 0.0

    override fun isApplicable(ctx: CamContext, overrides: Map<String, Double>): ApplicabilityResult {
        val p = paramsFromMap(overrides)
        val w = widthFor(ctx, p)
        val cdx = ctx.toolAssembly?.insert?.grooveCdx ?: 0.0
        return when {
            w <= 0.0 -> ApplicabilityResult.NotApplicable("Не задана ширина пластины W (укажите в параметре)")
            p.grooveWidth <= 0.0 -> ApplicabilityResult.NotApplicable("Ширина канавки должна быть > 0")
            p.grooveDepth <= 0.0 -> ApplicabilityResult.NotApplicable("Глубина канавки должна быть > 0")
            cdx > 0.0 && p.grooveDepth > cdx -> ApplicabilityResult.NotApplicable("Глубина превышает CDX пластины ($cdx мм)")
            p.grooveWidth < w -> ApplicabilityResult.NotApplicable("Ширина канавки меньше ширины пластины W")
            else -> ApplicabilityResult.Applicable
        }
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val p = params
        val w = widthFor(ctx, p)
        if (w <= 0.0 || p.grooveWidth <= 0.0 || p.grooveDepth <= 0.0) return emptyList()

        val diameter = ctx.workpiece.outerDiameter
        val spindle = SpindleParams(
            speed = if (diameter > 0) p.cuttingSpeed * 1000.0 / (Math.PI * diameter) else p.cuttingSpeed,
            mode = SpindleMode.RPM,
            maxRpm = ctx.camProfile.capabilities.maxRPM,
        )

        val passes = mutableListOf<Pass>()
        passes += Pass(PassType.SpindleOn, Point(0.0, 0.0), spindle = spindle)
        passes += Pass(PassType.CoolantOn, Point(0.0, 0.0))

        val step = (0.7 * w).coerceAtLeast(0.1)
        val n = if (p.grooveWidth <= w) 1 else ceil((p.grooveWidth - w) / step).toInt() + 1
        val rStart = p.startDiameter / 2.0
        val rLast = rStart + (p.grooveWidth - w) / 2.0

        for (i in 0 until n) {
            val r = (rStart + i * step / 2.0).coerceAtMost(rLast)
            passes += Pass(PassType.Rapid, Point(r, p.safeApproach), spindle = spindle, notes = "Подход к канавке по X")
            passes += Pass(
                PassType.Plunge, Point(r, -p.grooveDepth), feed = p.feedPerRev,
                spindle = spindle, notes = "Врезание торцевой канавки (G74) X${r * 2}",
            )
            passes += Pass(PassType.Rapid, Point(r, p.safeApproach), spindle = spindle, notes = "Отвод по Z")
        }

        passes += Pass(PassType.SpindleOff, Point(0.0, 0.0))
        passes += Pass(PassType.CoolantOff, Point(0.0, 0.0))
        return passes
    }

    override fun preferredCycles(): List<String> = listOf("G74")
    override fun preferredCycleHint(): String = "G74_FACE"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            startDiameter = overrides["startDiameter"] ?: d.startDiameter,
            grooveWidth = overrides["grooveWidth"] ?: d.grooveWidth,
            grooveDepth = overrides["grooveDepth"] ?: d.grooveDepth,
            plateWidthW = overrides["plateWidthW"] ?: d.plateWidthW,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            retract = overrides["retract"] ?: d.retract,
            safeApproach = overrides["safeApproach"] ?: d.safeApproach,
        )
    }

    override fun defaultMachiningParams(): MachiningParams = build(defaultParams())

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams =
        build(paramsFromMap(overrides))

    private fun build(p: Params): MachiningParams = com.example.techcalc.cam.core.MachiningParams.G71Params(
        roughingDepth = p.peckDepth,
        retract = p.retract,
        finishAllowance = 0.0,
        feedPerRev = p.feedPerRev,
        cuttingSpeed = p.cuttingSpeed,
    )
}
