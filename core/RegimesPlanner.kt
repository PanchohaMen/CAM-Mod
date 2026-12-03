package com.example.techcalc.cam.core

import com.example.techcalc.cam.CamContext
import com.example.techcalc.FixedParams
import com.example.techcalc.OptimizerBase
import com.example.techcalc.OptimizerCalc
import com.example.techcalc.OptimizerRanges
import kotlin.math.sqrt

/**
 * Режимы резания в терминах технолога.
 *
 * Внутри `OptimizerCalc` исторически используются короткие имена:
 *   t ≡ ap — глубина резания, мм;
 *   s ≡ fn — подача на оборот, мм/об;
 *   v ≡ Vc — скорость резания, м/мин;
 *   n     — обороты шпинделя, об/мин.
 *
 * Здесь — только явные имена, чтобы не путать подачу `fn` со скоростью
 * шпинделя `S` в G-коде и глубину `ap` с «t».
 */
data class CuttingRegimes(
    /** Глубина резания ap, мм. */
    val ap: Double,
    /** Подача на оборот fn, мм/об. */
    val fn: Double,
    /** Скорость резания Vc, м/мин. */
    val vc: Double,
    /** Обороты шпинделя n, об/мин. */
    val rpm: Double,
    /** Найден ли режим, удовлетворяющий всем ограничениям. */
    val valid: Boolean,
    val warnings: List<String>,
    /** Обороты по SLD (устойчивая зона); null — карта устойчивости недоступна. */
    val stableRpm: Double? = null,
    /** Краткая справка по устойчивости (b_lim, оптимальные обороты). */
    val stabilityNote: String? = null,
    /** Консервативный b_lim (min по всем RPM); null — устойчивость не оценена. */
    val bLim: Double? = null,
    /** Vc при stableRpm (для оценки trade-off). */
    val vcStable: Double? = null,
)

/**
 * Подбор режимов резания оптимизатором для текущего контекста CAM.
 * Результат маппится в [MachiningParams] функцией [withRegimes].
 */
object RegimesPlanner {

    fun plan(
        ctx: CamContext,
        assembly: ToolAssembly? = ctx.toolAssembly,
        raRequired: Double = ctx.cutting.requiredRa,
    ): CuttingRegimes {
        val insert = assembly?.insert
        val holder = assembly?.holder

        val noseRadius = insert?.cornerRadius?.takeIf { it > 0.0 } ?: 0.8
        val toolAngle = holder?.seatAngle?.takeIf { it > 0.0 } ?: 93.0
        val overhang = holder?.gaugeLength?.takeIf { it > 0.0 } ?: ctx.tool.overhang
        val diameter = ctx.cutting.cutDiameter.takeIf { it > 0.0 } ?: ctx.workpiece.outerDiameter

        val apMin = (insert?.apMin?.takeIf { it > 0.0 } ?: 0.2)
        val apMax = (insert?.apMax?.takeIf { it > 0.0 } ?: 4.0).coerceAtLeast(apMin + 1e-6)
        val feedMin = (insert?.feedMin?.takeIf { it > 0.0 } ?: 0.05)
        val feedMax = (insert?.feedMax?.takeIf { it > 0.0 } ?: 0.5).coerceAtLeast(feedMin + 1e-6)
        val vcMin = (insert?.vcMin?.takeIf { it > 0.0 } ?: 60.0)
        val vcMax = (insert?.vcMax?.takeIf { it > 0.0 } ?: 300.0).coerceAtLeast(vcMin + 1e-6)

        val gripForce = runCatching {
            ctx.chuck.forceAt(ctx.chuck.minPressure) * 1000.0 * ctx.chuck.efficiency
        }.getOrDefault(0.0)
        val mu = sqrt(
            ctx.material.friction.coerceAtLeast(0.0) * ctx.jaw.friction.coerceAtLeast(0.0)
        ).takeIf { it > 1e-6 } ?: 0.15

        val stabilityMap = ctx.vibrationResult?.stabilityMap
        // b_lim берём как МИНИМУМ по всем RPM (консервативно), а не как
        // VibrationResult.bLimit (он посчитан для текущих оборотов и может быть 999).
        val bLim = conservativeBLim(stabilityMap)

        val base = OptimizerBase(
            diameter = diameter,
            overhang = overhang,
            inertia = ctx.tool.momentOfInertia,
            eModulus = ctx.tool.shankYoungModulus,
            toolAngle = toolAngle,
            apMin = apMin,
            apMax = apMax,
            feedMin = feedMin,
            feedMax = feedMax,
            vcMin = vcMin,
            vcMax = vcMax,
            kc11 = ctx.material.kc11,
            mc = ctx.material.mc,
            sigmaT = ctx.material.yieldStress,
            nMax = ctx.machine.spindleSpeedMax,
            nMin = ctx.machine.spindleSpeedMin,
            powerMax = ctx.machine.motorPowerCont,
            gripForce = gripForce,
            mu = mu,
            bLim = bLim,
            safetyFactor = ctx.safety.total,
            wpDiameter = ctx.workpiece.outerDiameter,
            wpInnerDiameter = ctx.workpiece.innerDiameter,
            wpOverhang = ctx.workpiece.overhang,
            wpYoungModulus = ctx.material.E,
        )

        val raEffective = if (raRequired > 0.0 && raRequired <= 12.5) {
            raRequired
        } else {
            AdaptiveFeed.DEFAULT_RA
        }
        val raWarnings = if (raRequired <= 0.0) {
            listOf("Ra не задан — для чистовых принят %.1f мкм".format(AdaptiveFeed.DEFAULT_RA))
        } else {
            emptyList<String>()
        }

        val ranges = OptimizerRanges(
            tMin = apMin, tMax = apMax, tSteps = 6,
            sMin = feedMin, sMax = feedMax, sSteps = 6,
            vMin = vcMin, vMax = vcMax, vSteps = 6,
        )

        val result = OptimizerCalc.optimize(base, ranges, FixedParams(), raEffective, noseRadius)
        // Taylor-коэффициенты: паспорт пластины (если есть) / ISO-группа материала.
        val taylor = TaylorCatalog.forInsertSpec(insert, ctx.material)
        // Pareto-отбор по Q / стойкости / силе; из front берём максимум Q.
        val best = selectPareto(result.allValidCandidates, taylor) ?: result.best

        val stabilityKnown = bLim > 0.0
        val stableRpm = clampStableRpm(
            stabilityMap?.bestRpm,
            ctx.machine.spindleSpeedMin,
            ctx.machine.spindleSpeedMax,
        )
        val vcStable = stableRpm?.let {
            if (diameter > 0.0) Math.PI * diameter * it / 1000.0 else null
        }
        val stableOutsideVc = vcStable != null && (vcStable < vcMin - 1e-6 || vcStable > vcMax + 1e-6)
        val effectiveStableRpm = if (stableOutsideVc) null else stableRpm

        val stabilityWarnings = buildList {
            if (!stabilityKnown) {
                add("stability not evaluated: no vibrationResult/stability map — b_lim не учтён")
            }
            if (stableOutsideVc && vcStable != null) {
                add(
                    "SLD rpm даёт Vc=%.0f вне [%.0f..%.0f] — stableRpm не применён"
                        .format(vcStable, vcMin, vcMax)
                )
            }
        }
        val stabilityNote = if (stabilityKnown) {
            "b_lim(min)=%.2f мм, n_opt=%s".format(
                bLim,
                effectiveStableRpm?.let { "%.0f".format(it) } ?: "—",
            )
        } else {
            "устойчивость не оценена"
        }

        return if (best != null) {
            CuttingRegimes(
                ap = best.t,
                fn = best.s,
                vc = best.v,
                rpm = best.n,
                valid = stabilityKnown,
                warnings = best.warnings + stabilityWarnings + raWarnings,
                stableRpm = effectiveStableRpm,
                stabilityNote = stabilityNote,
                bLim = if (stabilityKnown) bLim else null,
                vcStable = vcStable,
            )
        } else {
            // Откат — текущие режимы калькулятора (без подмены единиц).
            CuttingRegimes(
                ap = ctx.cutting.depth,
                fn = ctx.cutting.feed,
                vc = ctx.cutting.speed,
                rpm = if (ctx.cutting.rpm > 0.0) ctx.cutting.rpm
                else if (diameter > 0.0) ctx.cutting.speed * 1000.0 / (Math.PI * diameter) else 0.0,
                valid = false,
                warnings = listOf(result.errorMessage ?: "Оптимизатор не нашёл режим") +
                        stabilityWarnings + raWarnings,
                stableRpm = effectiveStableRpm,
                stabilityNote = stabilityNote,
                bLim = if (stabilityKnown) bLim else null,
                vcStable = vcStable,
            )
        }
    }

    /**
     * Pareto-выбор из пула валидных кандидатов:
     * Q — максимизировать, стойкость — максимизировать, радиальная сила — минимизировать.
     * Из недоминируемого front берём кандидата с максимальным Q.
     */
    private fun selectPareto(
        candidates: List<com.example.techcalc.OptimizerCandidate>,
        taylor: TaylorCoefficients = TaylorCatalog.fallback(),
    ): com.example.techcalc.OptimizerCandidate? {
        if (candidates.isEmpty()) return null
        val scored = candidates.map { c ->
            ScoredCandidate(
                c,
                listOf(
                    Objective("Q", c.q, maximize = true),
                    Objective("toolLife", ToolLife.taylorMinutes(c.v, taylor), maximize = true),
                    Objective("forceRadial", c.forceRadial, maximize = false),
                ),
            )
        }
        val front = ParetoSelector.front(scored)
        return front.maxWithOrNull(
            compareBy<ScoredCandidate<com.example.techcalc.OptimizerCandidate>> { it.item.q }
                .thenBy { ToolLife.taylorMinutes(it.item.v, taylor) }
        )?.item
    }

    /**
     * Консервативный предел устойчивости: минимум b_lim по всем RPM.
     * `VibrationResult.bLimit` использовать нельзя — он посчитан для
     * текущих оборотов (и равен 999 для «устойчиво всегда»).
     */
    fun conservativeBLim(map: com.example.techcalc.StabilityLobes.StabilityMap?): Double =
        map?.globalMinWidth?.takeIf { it > 0.0 } ?: 0.0

    /** Обороты SLD применяем только в диапазоне станка. */
    fun clampStableRpm(rpm: Double?, nMin: Double, nMax: Double): Double? {
        if (rpm == null || rpm <= 0.0) return null
        val lo = if (nMin > 0.0) nMin else 0.0
        val hi = if (nMax > 0.0) nMax else Double.MAX_VALUE
        return if (rpm in lo..hi) rpm else null
    }
}

/** Операции, для которых режимы оптимизатора применимы. */
private fun applies(op: OperationType): Boolean = when (op) {
    OperationType.ExternalTurning,
    OperationType.InternalTurning,
    OperationType.Facing,
    OperationType.Grooving,
    OperationType.Parting -> true

    else -> false
}

/**
 * Перенести ap/fn/Vc в параметры цикла.
 *
 * Важно: для канавок `roughingDepth` хранит шаг пека (Q), а не глубину ap —
 * его не перезаписываем. Для резьбы и сверления режимы не подменяем.
 */
fun MachiningParams.withRegimes(regimes: CuttingRegimes, operation: OperationType): MachiningParams {
    if (!applies(operation)) return this
    return when (this) {
        is MachiningParams.G71Params -> copy(
            roughingDepth = when (operation) {
                OperationType.Grooving, OperationType.Parting -> roughingDepth
                else -> regimes.ap
            },
            feedPerRev = regimes.fn,
            cuttingSpeed = regimes.vc,
        )

        is MachiningParams.G94Params -> copy(
            feedPerRev = regimes.fn,
            cuttingSpeed = regimes.vc,
        )

        is MachiningParams.GeneralParams -> copy(
            feedPerRev = regimes.fn,
            cuttingSpeed = regimes.vc,
        )

        is MachiningParams.G8xParams -> this
    }
}

/**
 * Согласовать скорости шпинделя в проходах с выбранным Vc:
 *   • CSS — speed хранит Vc (м/мин);
 *   • RPM — speed хранит обороты n (об/мин).
 * Подачи проходов не трогаем (чистовые могут быть меньше).
 */
fun List<Pass>.withRegimes(regimes: CuttingRegimes, operation: OperationType): List<Pass> {
    if (!applies(operation)) return this
    return map { p ->
        val sp = p.spindle
        if (sp == null) p else {
            val speed = when {
                sp.mode == SpindleMode.CSS -> regimes.vc
                regimes.stableRpm != null && regimes.stableRpm > 0.0 -> regimes.stableRpm
                regimes.rpm > 0.0 -> regimes.rpm
                else -> sp.speed
            }
            p.copy(spindle = sp.copy(speed = speed))
        }
    }
}
