package com.example.techcalc.cam.sim

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassOptimizer
import com.example.techcalc.cam.core.TechniqueRegistry
import com.example.techcalc.cam.techniques.RoughRetractTechnique

/**
 * Лёгкий трансформер УЖЕ СГЕНЕРИРОВАННЫХ проходов — только для визуализации.
 *
 * Намеренно НЕ вызывает NCGenerator/CycleExpander: G-код не меняется.
 * Используется панелью CAM, чтобы симуляция реагировала на изменение
 * «высоты отскока» и «сокращения перемещений» без повторной генерации УП.
 */
object SimulationPassTransformer {

    /** id техники отскока в [TechniqueRegistry] (RoughRetractTechnique). */
    const val RETRACT_TECHNIQUE_ID = "retract_angled"

    /**
     * @param base            исходные проходы (уже после генерации)
     * @param ctx             контекст (нужен только сигнатурой Technique.apply)
     * @param applyRetract    переприменять ли технику отскока
     * @param retractHeight   явная высота отскока, мм; null — дефолт техники
     * @param retractAngleDeg явный угол, °; null — дефолт техники
     * @param optimizeMoves   применить ли сокращение перемещений (PassOptimizer)
     */
    fun transform(
        base: List<Pass>,
        ctx: CamContext?,
        applyRetract: Boolean,
        retractHeight: Double?,
        retractAngleDeg: Double?,
        optimizeMoves: Boolean,
    ): List<Pass> {
        if (base.isEmpty()) return base
        var work = base

        if (applyRetract && ctx != null) {
            val spec = TechniqueRegistry.default()
                .getById(RETRACT_TECHNIQUE_ID)?.parameterSpec.orEmpty()
            val hSpec = spec.firstOrNull { it.key == "height" }
            val aSpec = spec.firstOrNull { it.key == "angleDeg" }

            val h = (retractHeight ?: hSpec?.default ?: 1.0)
                .coerceIn(hSpec?.min ?: 0.05, hSpec?.max ?: 10.0)
            val a = (retractAngleDeg ?: aSpec?.default ?: 45.0)
                .coerceIn(aSpec?.min ?: 0.0, aSpec?.max ?: 90.0)

            work = RoughRetractTechnique().apply(
                work,
                ctx,
                RoughRetractTechnique.Params(height = h, angleDeg = a),
            )
        }

        if (optimizeMoves) {
            work = PassOptimizer.optimize(work)
        }
        return work
    }
}
