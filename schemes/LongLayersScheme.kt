package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.PathScheme
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SchemeParams
import com.example.techcalc.cam.strategies.OuterRoughLongitudinal

/**
 * Схема «продольные слои»: горизонтальные проходы X=const до контура.
 * Геометрия — переходный адаптер к существующей контурной генерации.
 */
class LongLayersScheme : PathScheme<LongLayersScheme.Params> {
    override val id = "long_layers"
    override val displayName = "Продольные слои"
    override val applicableTo = setOf(OperationType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 250.0, min = 20.0, max = 600.0),
        ParamSpec("depthOfCut", "Глубина резания", "мм", default = 2.0, min = 0.1, max = 6.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.25, min = 0.02, max = 1.0),
    )

    data class Params(
        var cuttingSpeed: Double = 250.0,
        var depthOfCut: Double = 2.0,
        var feedPerRev: Double = 0.25,
        var finishAllowance: Double = 0.3,
        var stockRemoval: Double = 0.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        OuterRoughLongitudinal().generate(
            ctx,
            OuterRoughLongitudinal.Params(
                cuttingSpeed = params.cuttingSpeed,
                depthOfCut = params.depthOfCut,
                feedPerRev = params.feedPerRev,
                finishAllowance = params.finishAllowance,
                stockRemoval = params.stockRemoval,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G71", "G70")

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            depthOfCut = overrides["depthOfCut"] ?: d.depthOfCut,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
            stockRemoval = overrides["stockRemoval"] ?: d.stockRemoval,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            retract = 0.5,
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }

    override fun machiningParamsFor(overrides: Map<String, Double>): MachiningParams {
        val p = paramsFromMap(overrides)
        return com.example.techcalc.cam.core.MachiningParams.G71Params(
            roughingDepth = p.depthOfCut,
            retract = 0.5,
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}
