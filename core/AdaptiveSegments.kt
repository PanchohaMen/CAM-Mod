package com.example.techcalc.cam.core

import kotlin.math.abs
import kotlin.math.min

/**
 * Per-segment adaptive: подача ограничивается на каждом режущем сегменте
 * по прогибу заготовки и требованию Ra (а не одним статическим clamp).
 *
 * Физика: [DeflectionProfile] даёт δ(z) относительно максимального прогиба
 * из `DeformCalc`. Подача снижается пропорционально росту δ(z), но не ниже
 * `minFeedFactor` от номинала (предохранитель от остановки резания).
 *
 * Геометрия проходов не меняется — только подача и `segmentReason`.
 * Без результатов деформации функция не вызывается (no-op).
 */
object AdaptiveSegments {

    const val MIN_FEED_FACTOR = 0.3

    /** Нагрузка сегмента после анализа. */
    data class SegmentLoad(
        val index: Int,
        val z: Double,
        val ap: Double,
        val feedNominal: Double,
        val feedLimit: Double,
        val metric: String,
        val evidence: Evidence,
    )

    fun analyze(
        passes: List<Pass>,
        feedMax: Double,
        raLimit: Double?,
        deflection: DeflectionProfile?,
        minFeedFactor: Double = MIN_FEED_FACTOR,
    ): List<SegmentLoad> {
        var prevCutRadius: Double? = null
        val out = mutableListOf<SegmentLoad>()
        passes.forEachIndexed { index, p ->
            val cutting = p.type === PassType.Linear || p.type === PassType.Plunge || p.type === PassType.Arc
            if (!cutting) return@forEachIndexed
            val feed = p.feed ?: return@forEachIndexed
            if (p.feedMode !is FeedMode.RevPerMin) return@forEachIndexed
            val ap = prevCutRadius?.let { abs(it - p.point.x) } ?: 0.0
            prevCutRadius = p.point.x

            var limit = feed
            var metric = "nominal"
            if (feedMax > 0.0 && feedMax < limit) {
                limit = feedMax
                metric = "feedMax"
            }
            if (p.isProfile && raLimit != null && raLimit > 0.0 && raLimit < limit) {
                limit = raLimit
                metric = "Ra"
            }
            if (deflection != null && deflection.maxUm > 0.0) {
                val ratio = deflection.ratioAt(abs(p.point.z))
                if (ratio > 1e-6) {
                    // Подача падает линейно с ростом прогиба: δ→0 → feed,
                    // δ→max → minFeedFactor·feed.
                    val bounded = feed * (1.0 - (1.0 - minFeedFactor) * ratio.coerceIn(0.0, 1.0))
                    if (bounded < limit) {
                        limit = bounded
                        metric = "deflection"
                    }
                }
            }
            val evidence = Evidence(
                metric = metric,
                value = limit,
                threshold = feed,
                source = "AdaptiveSegments",
                modelVersion = "1.1",
            )
            out.add(SegmentLoad(index, p.point.z, ap, feed, min(limit, feed), metric, evidence))
        }
        return out
    }

    fun tune(passes: List<Pass>, loads: List<SegmentLoad>): List<Pass> {
        val byIndex = loads.associateBy { it.index }
        return passes.mapIndexed { index, p ->
            val load = byIndex[index] ?: return@mapIndexed p
            if (load.feedLimit + 1e-12 < load.feedNominal) {
                p.copy(
                    feed = load.feedLimit,
                    segmentReason = if (p.segmentReason.isBlank()) "adaptive: ${load.metric}" else p.segmentReason,
                )
            } else p
        }
    }

    fun tune(
        passes: List<Pass>,
        feedMax: Double,
        raLimit: Double?,
        deflection: DeflectionProfile?,
    ): Pair<List<Pass>, List<SegmentLoad>> {
        val loads = analyze(passes, feedMax, raLimit, deflection)
        return tune(passes, loads) to loads
    }
}
