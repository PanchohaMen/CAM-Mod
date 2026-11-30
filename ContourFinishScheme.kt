package com.example.techcalc.cam.schemes

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.ParamSpec
import com.example.techcalc.cam.core.PathScheme
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.SchemeParams
import com.example.techcalc.cam.strategies.OuterFinish

/**
 * Схема «чистовая по контуру»: проход точно по профилю.
 */
class ContourFinishScheme : PathScheme<ContourFinishScheme.Params> {
    override val id = "contour_finish"
    override val displayName = "Чистовая по контуру"
    override val applicableTo = setOf(OperationType.ExternalTurning)
    override val parameterSpec = listOf(
        ParamSpec("cuttingSpeed", "Скорость резания", "м/мин", default = 220.0, min = 20.0, max = 600.0),
        ParamSpec("feedPerRev", "Подача", "мм/об", default = 0.12, min = 0.02, max = 0.5),
    )

    data class Params(
        var cuttingSpeed: Double = 220.0,
        var feedPerRev: Double = 0.12,
        var finishAllowance: Double = 0.0,
        var stockRemoval: Double = 0.0,
    ) : SchemeParams()

    override fun defaultParams(): Params = Params()

    override fun generate(ctx: CamContext, params: Params): List<Pass> =
        OuterFinish().generate(
            ctx,
            OuterFinish.Params(
                cuttingSpeed = params.cuttingSpeed,
                feedPerRev = params.feedPerRev,
                finishAllowance = params.finishAllowance,
                stockRemoval = params.stockRemoval,
            ),
        )

    override fun preferredCycles(): List<String> = listOf("G70")

    override fun paramsFromMap(overrides: Map<String, Double>): Params {
        val d = Params()
        return Params(
            cuttingSpeed = overrides["cuttingSpeed"] ?: d.cuttingSpeed,
            feedPerRev = overrides["feedPerRev"] ?: d.feedPerRev,
            finishAllowance = overrides["finishAllowance"] ?: d.finishAllowance,
            stockRemoval = overrides["stockRemoval"] ?: d.stockRemoval,
        )
    }

    override fun defaultMachiningParams(): MachiningParams {
        val p = defaultParams()
        return MachiningParams(
            roughingDepth = 1.0,
            retract = 0.3,
            finishAllowance = p.finishAllowance,
            feedPerRev = p.feedPerRev,
            cuttingSpeed = p.cuttingSpeed,
        )
    }
}
