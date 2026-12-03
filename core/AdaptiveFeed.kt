package com.example.techcalc.cam.core

import kotlin.math.min
import kotlin.math.sqrt

/**
 * Адаптивная подача: дожать подачу проходов до технологических лимитов.
 *
 * Правила (только для подачи в мм/об):
 *   • любая подача ≤ feedMax пластины (если задан);
 *   • чистовой (isProfile) проход ≤ подачи по требуемой Ra:
 *       Ra = fn² / (32·rε) · 1000  →  fn = sqrt(Ra·32·rε / 1000)
 *
 * Геометрию не меняет — только снижает подачу там, где она превышает лимит.
 *
 * Это статический лимитер (clamp), а не по-сегментный adaptive:
 * сила/прогиб на каждом сегменте здесь не пересчитываются (это Phase 5).
 */
object AdaptiveFeed {

    /** Коэффициент запаса по износу/вибрации: реальная Ra ≈ 1.5–2× теоретической. */
    const val DEFAULT_WEAR_FACTOR = 1.5

    /** Ra по умолчанию для чистовых, если пользователь не задал (мкм). */
    const val DEFAULT_RA = 1.6

    /** Допустимый диапазон Ra, мкм. */
    val RA_RANGE = 0.1..12.5

    /** Привести Ra к допустимому значению (0/вне диапазона → default). */
    fun effectiveRa(ra: Double): Double =
        if (ra in RA_RANGE) ra else DEFAULT_RA

    /**
     * Предельная подача из требования по шероховатости, мм/об.
     * Учитывает [wearFactor] (износ/вибрация); null — если Ra вне [0.1; 12.5] или не задана.
     */
    fun raFeedLimit(
        raRequired: Double,
        noseRadius: Double,
        wearFactor: Double = DEFAULT_WEAR_FACTOR,
    ): Double? {
        if (raRequired !in RA_RANGE) return null
        if (noseRadius <= 0.0) return null
        val wf = wearFactor.coerceAtLeast(1.0)
        return sqrt(raRequired / wf * 32.0 * noseRadius / 1000.0)
    }

    fun tune(
        passes: List<Pass>,
        noseRadius: Double,
        raRequired: Double,
        feedMax: Double,
        wearFactor: Double = DEFAULT_WEAR_FACTOR,
    ): List<Pass> {
        val raLimit = raFeedLimit(raRequired, noseRadius, wearFactor)
        return passes.map { p ->
            val feed = p.feed ?: return@map p
            if (p.feedMode !is FeedMode.RevPerMin) return@map p

            val limits = buildList {
                if (feedMax > 0.0) add(feedMax)
                if (p.isProfile && raLimit != null) add(raLimit)
            }
            if (limits.isEmpty()) return@map p

            val limit = limits.min()
            if (feed > limit + 1e-12) p.copy(feed = limit) else p
        }
    }
}
