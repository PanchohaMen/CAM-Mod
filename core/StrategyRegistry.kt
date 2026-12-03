package com.example.techcalc.cam.core

import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.strategies.DrillPeck
import com.example.techcalc.cam.strategies.MultipleGrooving
import com.example.techcalc.cam.strategies.OuterFinish
import com.example.techcalc.cam.strategies.OuterRoughLongitudinal
import com.example.techcalc.cam.strategies.ThreadG76
import com.example.techcalc.cam.strategies.AxialDrillC
import com.example.techcalc.cam.strategies.RadialDrillC
import com.example.techcalc.cam.strategies.FaceMillC
import com.example.techcalc.cam.strategies.SlotFlatC
import com.example.techcalc.cam.strategies.PartingOff
import com.example.techcalc.cam.strategies.InnerBoring

/**
 * Реестр стратегий — единая точка регистрации и поиска.
 *
 * Хранит стратегии как `CamStrategy<*>` и работает с ними через
 * мосты интерфейса (`isApplicableDefault`, `generateDefault`),
 * что снимает проблему star-projection при разных типах параметров.
 *
 * Поддерживает:
 *   • Регистрацию стратегий
 *   • Фильтрацию по типу операции
 *   • Авто-выбор по дереву решений (N.8.3)
 *   • Получение применимых стратегий с объяснением
 */
class StrategyRegistry {
    private val _strategies = mutableMapOf<String, CamStrategy<*>>()

    /** Все зарегистрированные стратегии */
    val all: List<CamStrategy<*>> get() = _strategies.values.toList()

    /** Зарегистрировать стратегию */
    fun register(strategy: CamStrategy<*>) {
        _strategies[strategy.key] = strategy
    }

    /** Получить стратегию по ключу */
    fun getById(key: String): CamStrategy<*>? = _strategies[key]

    /** Все стратегии для типа операции */
    fun getByOperationType(type: OperationType): List<CamStrategy<*>> =
        _strategies.values.filter { it.operationType == type }

    /**
     * Авто-выбор стратегии по дереву решений (N.8.3).
     *
     * Фильтрует по применимости (с параметрами по умолчанию) и
     * возможностям станка, затем ранжирует по оценочному баллу.
     * Никаких fallback на «первую попавшуюся» — при отсутствии
     * кандидатов возвращается NoStrategyFound с причиной.
     */
    fun autoSelect(ctx: CamContext, modifiers: ModifierConfig = ModifierConfig.none()): AutoSelectResult {
        val candidates = all.filter { it.isApplicableDefault(ctx) is ApplicabilityResult.Applicable }

        if (candidates.isEmpty()) {
            return AutoSelectResult.NoStrategyFound("Не найдено ни одной применимой стратегии")
        }

        // Фильтрация по модификаторам
        val filtered = candidates.filter { !modifiers.isForbiddenFor(it.operationType) }
        val finalCandidates = if (filtered.isNotEmpty()) filtered else candidates

        val scored = finalCandidates.map { strategy ->
            val score = scoreStrategy(strategy, ctx)
            val outputMode = modifiers.resolveOutputMode(
                strategy.supportedOutputModes.firstOrNull() ?: OutputMode.Cycles
            )
            Triple(strategy, score, outputMode)
        }.sortedByDescending { it.second }

        val best = scored.first()
        return AutoSelectResult.Found(
            strategy = best.first,
            outputMode = best.third,
            score = best.second,
            alternatives = scored.drop(1).take(3).map { (s, sc, om) ->
                AlternativeStrategy(s.displayName, sc, om)
            }
        )
    }

    /**
     * Получить все применимые стратегии с объяснением.
     */
    fun getApplicable(ctx: CamContext): List<ApplicableStrategy> {
        return all.mapNotNull { strategy ->
            when (val result = strategy.isApplicableDefault(ctx)) {
                is ApplicabilityResult.Applicable -> ApplicableStrategy(strategy, result)
                is ApplicabilityResult.ApplicableWithWarning -> ApplicableStrategy(strategy, result)
                is ApplicabilityResult.NotApplicable -> null
            }
        }.sortedByDescending { scoreStrategy(it.strategy, ctx) }
    }

    /**
     * Оценка стратегии: режим вывода, спец-требования и тип державки.
     * Тип державки берётся из ToolAssembly контекста.
     */
    private fun scoreStrategy(strategy: CamStrategy<*>, ctx: CamContext): Double {
        var score = 0.0
        if (OutputMode.Cycles in strategy.supportedOutputModes) score += 5.0
        if (strategy.requiredCapabilities.isEmpty()) score += 1.0
        val toolType = ctx.toolAssembly?.holder?.type
        if (toolType != null && strategy.requiredToolKinds.isNotEmpty()) {
            score += if (toolType in strategy.requiredToolKinds) 5.0 else -20.0
        }
        return score
    }

    companion object {
        /** Реестр со всеми встроенными стратегиями. */
        fun default(): StrategyRegistry = StrategyRegistry().apply {
            register(OuterRoughLongitudinal())
            register(OuterFinish())
            register(ThreadG76())
            register(DrillPeck())
            register(MultipleGrooving())
            // Токарно-фрезерные (ось C + приводной инструмент).
            register(AxialDrillC())
            register(RadialDrillC())
            register(FaceMillC())
            register(SlotFlatC())
            // Базовые операции точения.
            register(PartingOff())
            register(InnerBoring())
        }
    }
}

/** Результат авто-выбора */
sealed class AutoSelectResult {
    /** Стратегия найдена */
    data class Found(
        val strategy: CamStrategy<*>,
        val outputMode: OutputMode,
        val score: Double,
        val alternatives: List<AlternativeStrategy> = emptyList()
    ) : AutoSelectResult()

    /** Стратегия не найдена */
    data class NoStrategyFound(val reason: String) : AutoSelectResult()
}

/** Альтернативная стратегия */
data class AlternativeStrategy(
    val displayName: String,
    val score: Double,
    val outputMode: OutputMode
)

/** Применимая стратегия с результатом проверки */
data class ApplicableStrategy(
    val strategy: CamStrategy<*>,
    val result: ApplicabilityResult
)
