package com.example.techcalc.cam.core

/** Результат проверки пропускной способности кадров. */
data class ThroughputResult(
    val ok: Boolean,
    val blocksPerSecond: Double,
    val segmentTimeMs: Double,
    val reason: String?,
)

/**
 * Технические проверки техник (T7).
 *
 * Модуляции (LFV/SSV) генерируют много коротких кадров. Если стойка не
 * успевает — техника запрещается, а не «тормозит на станке».
 */
object TechniqueChecks {

    fun throughput(
        rpm: Double,
        segmentsPerRev: Int,
        maxBlocksPerSecond: Int,
        minBlockTimeMs: Double,
    ): ThroughputResult {
        if (rpm <= 0.0 || segmentsPerRev <= 0) {
            return ThroughputResult(false, 0.0, 0.0, "нулевые обороты или сегменты")
        }
        val segmentTimeMs = 60_000.0 / (rpm * segmentsPerRev)
        val blocksPerSec = 1000.0 / segmentTimeMs
        if (blocksPerSec > maxBlocksPerSecond) {
            return ThroughputResult(
                false,
                blocksPerSec,
                segmentTimeMs,
                "пропускная способность: ${blocksPerSec.toInt()} кадров/с > $maxBlocksPerSecond",
            )
        }
        if (segmentTimeMs < 3.0 * minBlockTimeMs) {
            return ThroughputResult(
                false,
                blocksPerSec,
                segmentTimeMs,
                "время кадра ${segmentTimeMs} мс < 3×$minBlockTimeMs мс",
            )
        }
        return ThroughputResult(true, blocksPerSec, segmentTimeMs, null)
    }

    /** SSV требует G97: при CSS обороты уже плывут по диаметру. */
    fun ssvConflictsWithCss(passes: List<Pass>): Boolean =
        passes.any { it.spindle?.mode == SpindleMode.CSS }

    /**
     * Q3: полировочный проход ниже h_min — это выглаживание, а не резание.
     * Модель Кининга не работает, сила растёт. Требуется явный флаг.
     */
    fun polishingRequiresIntent(ap: Double, hMin: Double, burnishingIntent: Boolean): String? =
        if (ap < hMin && !burnishingIntent) {
            "ap=$ap мм ниже h_min=$hMin — выглаживание; требуется флаг burnishingIntent"
        } else null
}
