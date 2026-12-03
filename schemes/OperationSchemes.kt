package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.PathScheme
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SchemeParams
import com.example.techcalc.cam.core.ThreadCycleParams
import com.example.techcalc.cam.core.ThreadInfeedScheme
import com.example.techcalc.cam.strategies.DrillPeck
import com.example.techcalc.cam.strategies.MultipleGrooving
import com.example.techcalc.cam.strategies.ThreadG76

/**
 * Схемы для осевого сверления, канавок и резьбы — обёртки над
 * существующими стратегиями, чтобы schema-driven панель покрывала
 * все операции каталога.
 */

/** Схема «осевое отверстие» (сверление пеками). */
class AxialHoleScheme : PathScheme<AxialHoleScheme.Params> {
    override val id = "axial_hole"
    override val displayName = "Осевое отверстие (G83)"
    override val applicableTo = setOf(OperationType.Drilling)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 120.0, min = 20.0, max = 300.0),
        ParamSpec("holeDiameter", "Диаметр отверстия", "мм", default = 10.0, min = 0.5, max = 50.0),
        ParamSpec("peckDepth", "Шаг сверления", "мм", default = 5.0, min = 0.5, max = 30.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.15, min = 0.02, max = 0.4),
    )

    data class Params(
        var cuttingSpeed: Double = 120.0,
        var holeDiameter: Double = 10.0,
        var holeDepth: Double = 40.0,
        var peckDepth: Double = 5.0,
        var feedPerRev: Double = 0.15,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        DrillPeck().generate(
            ctx,
            DrillPeck.Params(
                cuttingSpeed = params.cuttingSpeed,
                holeDiameter = params.holeDiameter,
                holeDepth = params.holeDepth,
                peckDepth = params.peckDepth,
                feedPerRev = params.feedPerRev,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G83")
    override fun preferredCycleHint(): String = "G83"

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            holeDiameter = overrides["holeDiameter"] ?: d.holeDiameter,
            holeDepth = overrides["holeDepth"] ?: d.holeDepth,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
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

/** Схема «канавка множественным врезанием» (G75). */
class GrooveMultiPlungeScheme : PathScheme<GrooveMultiPlungeScheme.Params> {
    override val id = "groove_multi_plunge"
    override val displayName = "Канавка множественным врезанием (G75)"
    override val applicableTo = setOf(OperationType.Grooving)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 100.0, min = 20.0, max = 300.0),
        ParamSpec("grooveWidth", "Ширина канавки", "мм", default = 3.0, min = 0.5, max = 50.0),
        ParamSpec("grooveDepth", "Глубина канавки", "мм", default = 2.0, min = 0.5, max = 20.0),
        ParamSpec("peckDepth", "Шаг врезания", "мм", default = 1.0, min = 0.2, max = 10.0),
    )

    data class Params(
        var cuttingSpeed: Double = 100.0,
        var grooveWidth: Double = 3.0,
        var grooveDepth: Double = 2.0,
        var groovePosition: Double = 50.0,
        var peckDepth: Double = 1.0,
        var toolWidth: Double = 2.0,
        var feedPerRev: Double = 0.08,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        MultipleGrooving().generate(
            ctx,
            MultipleGrooving.Params(
                cuttingSpeed = params.cuttingSpeed,
                grooveWidth = params.grooveWidth,
                grooveDepth = params.grooveDepth,
                groovePosition = params.groovePosition,
                peckDepth = params.peckDepth,
                toolWidth = params.toolWidth,
                feedPerRev = params.feedPerRev,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G75")

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            grooveWidth = overrides["grooveWidth"] ?: d.grooveWidth,
            grooveDepth = overrides["grooveDepth"] ?: d.grooveDepth,
            groovePosition = overrides["groovePosition"] ?: d.groovePosition,
            peckDepth = overrides["peckDepth"] ?: d.peckDepth,
            toolWidth = overrides["toolWidth"] ?: d.toolWidth,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.peckDepth,
            retract = 0.5,
            finishAllowance = 0.0,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}

/** Схема «резьбовой профиль» (G76 / G92). */
class ThreadProfileScheme : PathScheme<ThreadProfileScheme.Params> {
    override val id = "thread_profile"
    override val displayName = "Резьбовой профиль (G76)"
    override val applicableTo = setOf(OperationType.Threading)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 80.0, min = 20.0, max = 300.0),
        ParamSpec("xFinal", "X последнего прохода", "мм (диаметр)", default = 0.0, min = 0.0, max = 500.0),
        ParamSpec("zEnd", "Z конца резьбы", "мм", default = 0.0, min = -1000.0, max = 0.0),
        ParamSpec("f", "Шаг резьбы", "мм", default = 0.0, min = 0.0, max = 8.0),
        ParamSpec("pK", "Высота профиля", "мкм", default = 0.0, min = 0.0, max = 20000.0),
        ParamSpec("qDd", "Первая глубина", "мкм", default = 0.0, min = 0.0, max = 10000.0),
    )

    data class Params(
        var cuttingSpeed: Double = 80.0,
        var xFinal: Double = 0.0,
        var zEnd: Double = 0.0,
        var f: Double = 0.0,
        var pK: Double = 0.0,
        var qDd: Double = 0.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        ThreadG76().generate(
            ctx,
            ThreadG76.Params(
                cuttingSpeed = params.cuttingSpeed,
                xFinal = params.xFinal,
                zEnd = params.zEnd,
                f = params.f,
                pK = params.pK,
                qDd = params.qDd,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G76")

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            xFinal = overrides["xFinal"] ?: d.xFinal,
            zEnd = overrides["zEnd"] ?: d.zEnd,
            f = overrides["f"] ?: d.f,
            pK = overrides["pK"] ?: d.pK,
            qDd = overrides["qDd"] ?: d.qDd,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.GeneralParams(
            feedPerRev = p.f,
            cuttingSpeed = p.cuttingSpeed,
        )
    }

    override fun threadParamsFor(overrides: Map<String, Double>): ThreadCycleParams {
        val p = paramsFromMap(overrides)
        return ThreadCycleParams(
            xFinal = p.xFinal,
            zEnd = p.zEnd,
            pMRa = "020060",
            qDdMin = 100.0,
            rD = 50.0,
            pK = p.pK,
            qDd = p.qDd,
            f = p.f,
            starts = 1,
            structured = true,
            finishRepeats = 2,
            threadAngleDeg = 60.0,
            infeedScheme = ThreadInfeedScheme.FLANK,
        )
    }
}
