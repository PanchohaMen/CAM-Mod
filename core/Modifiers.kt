package com.example.techcalc.cam.core

/**
 * Система модификаторов, влияющих на генерацию проходов.
 *
 * Модификаторы — это надстройки над стратегиями:
 *   SSV — модуляция оборотов для подавления вибраций
 *   LFV — модуляция подачи для дробления стружки
 *   TrapezoidalFeed — снижение подачи на входе/выходе
 *   ControlledExit — выход под углом 5–10°
 *   SpringPass — повтор без съёма
 *   FeedHomogenization — гомогенизация подачи вдоль прохода
 *
 * Ключевое правило (согласно спецификации N.8.7):
 *   SSV и LFV автоматически переводят операцию в SIMPLE_MOVES
 *   и ЗАПРЕЩЕНЫ на резьбе и чистовой обработке.
 */
data class ModifierConfig(
    // SSV — синусоидальная модуляция скорости
    val ssvEnabled: Boolean = false,
    val ssvAmplitudePct: Double = 0.0,      // % от базовой скорости (0.3–15%)
    val ssvFrequencyHz: Double = 0.0,       // Гц (0.3–1.5 Гц)

    // LFV — модуляция подачи
    val lfEnabled: Boolean = false,
    val lfMinRpm: Int = 0,                  // мин. обороты для LFV
    val lfMaxRpm: Int = 0,                  // макс. обороты для LFV

    // Трапецеидальная подача
    val trapezoidalFeed: Boolean = false,
    val trapezoidalFeedRatio: Double = 0.25, // коэффициент снижения (0.2–0.3)

    // Контролируемый выход
    val controlledExit: Boolean = false,
    val controlledExitDistance: Double = 1.0, // мм

    // Пружинный проход
    val springPass: Boolean = false,

    // Гомогенизация подачи
    val feedHomogenization: Boolean = false,
    val feedHomogenizationTolerance: Double = 0.1, // %
) {
    /**
     * True если включены SSV или LFV — требует SIMPLE_MOVES.
     * Эти модификаторы требуют покадрового управления, которое
     * поддерживается только в режиме расширенных перемещений.
     */
    val forcesSimpleMoves: Boolean
        get() = ssvEnabled || lfEnabled

    /**
     * Проверка: модификатор запрещён для данной операции.
     *
     * Запреты (согласно спецификации N.9):
     *   • SSV запрещён на резьбе и чистовой
     *   • LFV запрещён на чистовой
     *   • ControlledExit запрещён на резьбе
     */
    fun isForbiddenFor(opType: OperationType): Boolean {
        return when (opType) {
            OperationType.Threading -> ssvEnabled || lfEnabled || controlledExit
            OperationType.ExternalTurning -> ssvEnabled || lfEnabled // LFV запрещён на чистовом
            else -> false
        }
    }

    /**
     * Вычислить эффективный output mode.
     * Если включены SSV/LFV — принудительно Expanded.
     */
    fun resolveOutputMode(defaultMode: OutputMode): OutputMode {
        return if (forcesSimpleMoves) OutputMode.Expanded else defaultMode
    }

    /** Список включённых модификаторов */
    val activeModifiers: List<ModifierType>
        get() = buildList {
            if (ssvEnabled) add(ModifierType.SSV)
            if (lfEnabled) add(ModifierType.LFV)
            if (trapezoidalFeed) add(ModifierType.TrapezoidalFeed)
            if (controlledExit) add(ModifierType.ControlledExit)
            if (springPass) add(ModifierType.SpringPass)
            if (feedHomogenization) add(ModifierType.FeedHomogenization)
        }

    /** Есть ли хоть один активный модификатор */
    val hasAny: Boolean
        get() = activeModifiers.isNotEmpty()

    companion object {
        /** Конфигурация без модификаторов */
        fun none(): ModifierConfig = ModifierConfig()
    }
}
