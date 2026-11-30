package com.example.techcalc.cam

import com.example.techcalc.cam.core.ApplicabilityResult
import com.example.techcalc.cam.core.MachiningParams
import com.example.techcalc.cam.core.OperationType
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.Strategy
import com.example.techcalc.cam.schemes.FaceCycleScheme

/** Нейтральная программа авто-торцевания припуска (G94). */
data class AutoFacingPlan(
    val passes: List<Pass>,
    val machining: MachiningParams,
)

/**
 * Планировщик авто-торцевания припуска по торцу.
 *
 * Если в настройках заготовки задан припуск на торец, CAM сам добавляет
 * торцевание G94 в начало программы — тем же инструментом, что и основная
 * операция. Геометрию и режимы не дублируем: вызываем существующую
 * [FaceCycleScheme], которая уже реализует безопасный подъезд, отвод,
 * ограничение хода и пружинный проход.
 *
 * Припуск расходуется один раз: торцевание выводит торец на Z0, поэтому
 * последующие операции работают от Z0 и припуск больше не учитывают.
 */
object AutoFacing {

    /** Явно выбранная схема торцевания — повторно не добавляем. */
    private const val FACE_SCHEME_ID = "face_cycle"

    /**
     * Спланировать торцевание. null — торцевание не нужно или невозможно:
     * припуск <= 0, Ø заготовки <= 0, основная операция уже торцевая,
     * либо схема торцевания неприменима к контексту станка.
     */
    fun plan(ctx: CamContext, main: Strategy): AutoFacingPlan? {
        if (ctx.faceAllowance <= 0.0) return null
        if (ctx.workpiece.outerDiameter <= 0.0) return null
        if (main.passes.isEmpty()) return null
        if (main.key == FACE_SCHEME_ID) return null
        // Основная операция уже торцевая — не дублируем подход.
        if (main.operationType is OperationType.Facing) return null

        val scheme = FaceCycleScheme()
        if (scheme.isApplicable(ctx, emptyMap()) is ApplicabilityResult.NotApplicable) return null

        val passes = scheme.generate(ctx, scheme.paramsFromMap(emptyMap()))
        if (passes.isEmpty()) return null
        val machining = scheme.machiningParamsFor(ctx, emptyMap()) ?: return null
        return AutoFacingPlan(passes, machining)
    }

    /** Вернуть копию стратегии с добавленным торцеванием (или исходную). */
    fun compose(ctx: CamContext, main: Strategy): Strategy {
        val plan = plan(ctx, main) ?: return main
        return main.copy(facePasses = plan.passes, faceMachining = plan.machining)
    }
}
