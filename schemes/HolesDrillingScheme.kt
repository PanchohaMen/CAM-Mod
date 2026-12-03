package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.ApplicabilityResult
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

/**
 * Сверление по отверстиям CAD (циклы G81…G89).
 *
 * На каждое отверстие генерируется ОДИН проход [PassType.Plunge] — сам цикл
 * на стойке выполняет дробление (пек) и возврат. Координаты: X — радиус
 * (x/2), Z — координата дна отверстия.
 */
class HolesDrillingScheme : PathScheme<HolesDrillingScheme.Params> {
    override val id = "holes_drilling"
    override val displayName = "Сверление по отверстиям CAD (G81–G89)"
    override val applicableTo = setOf(OperationType.Drilling)
    override val parameterSpec = listOf(
        ParamSpec("cycleCode", "Цикл: 1=G81 … 9=G89", "", default = 3.0, min = 1.0, max = 9.0),
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.4),
        ParamSpec("peckDepth", "Шаг пека (Q)", "мм", default = 5.0, min = 0.2, max = 30.0),
        ParamSpec("rPlane", "Плоскость R (безопасная)", "мм", default = 2.0, min = 0.5, max = 20.0),
        ParamSpec("throughOverrun", "Перебег сквозного", "мм", default = 2.0, min = 0.0, max = 20.0),
        ParamSpec("dwellSec", "Выдержка G82/G89", "с", default = 0.2, min = 0.0, max = 5.0),
    )

    data class Params(
        var cycleCode: Int = 3,
        var cuttingSpeed: Double = 120.0,
        var feedPerRev: Double = 0.15,
        var peckDepth: Double = 5.0,
        var rPlane: Double = 2.0,
        var throughOverrun: Double = 2.0,
        var dwellSec: Double = 0.2,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun isApplicable(ctx: CamContext, overrides: Map<String, Double>): ApplicabilityResult = when {
        ctx.holes.none { it.diameter > 0.0 } ->
            ApplicabilityResult.NotApplicable("В CAD нет отверстий для сверления")
        else -> ApplicabilityResult.Applicable
    }

    override fun generate(ctx: CamContext, params: Params): List<Pass> {
        val holes = ctx.holes.filter { it.diameter > 0.0 }
        if (holes.isEmpty()) return emptyList()

        val diameter = ctx.workpiece.outerDiameter
        val spindle = SpindleParams(
            speed = if (diameter > 0) params.cuttingSpeed * 1000.0 / (Math.PI * diameter)
            else params.cuttingSpeed,
            mode = SpindleMode.RPM,
            maxRpm = ctx.camProfile.capabilities.maxRPM,
        )

        val passes = mutableListOf<Pass>()
        passes += Pass(PassType.SpindleOn, Point(0.0, 0.0), spindle = spindle)
        passes += Pass(PassType.CoolantOn, Point(0.0, 0.0))

        for (h in holes) {
            val r = h.x / 2.0
            val zFace = h.z
            val zEnd = if (h.isThrough) {
                val throughDepth = if (h.depth > 0.0) h.depth else ctx.workpiece.length
                zFace - throughDepth - params.throughOverrun
            } else {
                zFace - h.depth
            }
            passes += Pass(
                PassType.Rapid, Point(r, zFace + params.rPlane), spindle = spindle,
                notes = "Подход к отверстию D${h.diameter}",
            )
            passes += Pass(
                PassType.Plunge, Point(r, zEnd), feed = params.feedPerRev, spindle = spindle,
                notes = "Отверстие D${h.diameter} X${h.x} Z${h.z}",
            )
        }

        passes += Pass(PassType.SpindleOff, Point(0.0, 0.0))
        passes += Pass(PassType.CoolantOff, Point(0.0, 0.0))
        return passes
    }

    override fun preferredCycles(): List<String> =
        listOf("G81", "G82", "G83", "G84", "G85", "G86", "G87", "G88", "G89")
    override fun preferredCycleHint(): String = "G83"
    override fun preferredCycleHint(overrides: Map<String, Double>): String =
        "G${80 + paramsFromMap(overrides).cycleCode.coerceIn(1, 9)}"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cycleCode = (overrides["cycleCode"] ?: d.cycleCode.toDouble()).toInt(),
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            rPlane = overrides["rPlane"] ?: d.rPlane,
            throughOverrun = overrides["throughOverrun"] ?: d.throughOverrun,
            dwellSec = overrides["dwellSec"] ?: d.dwellSec,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return build(p)
    }

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams =
        build(paramsFromMap(overrides))

    private fun build(p: Params): MachiningParams = com.example.techcalc.cam.core.MachiningParams.G8xParams(
        cycleCode = "G8${p.cycleCode}",
        roughingDepth = p.peckDepth,
        rPlane = p.rPlane,
        zEnd = 0.0,
        dwellSec = if (p.dwellSec > 0.0) p.dwellSec else null,
        feedPerRev = p.feedPerRev,
        cuttingSpeed = p.cuttingSpeed,
    )
}
