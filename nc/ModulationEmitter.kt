package com.example.techcalc.cam.nc

import kotlin.math.ceil
import kotlin.math.hypot

/** Сегмент модулированного хода. */
internal data class ModSegment(
    val x: Double,
    val z: Double,
    val feed: Double?,
    val spindle: Double?,
)

/**
 * Разбиение хода для приближённых LFV (модуляция подачи) и SSV (модуляция
 * оборотов) на кадры.
 *
 * Настоящие LFV/SSV — опции стойки с синхронизацией по энкодеру.
 * Здесь строится корректный по синтаксису Fanuc аналог: чередование F/S
 * на коротких участках. Если число кадров превышает бюджет стойки —
 * модуляция не применяется (возвращается null), вызывающий выводит
 * обычный кадр и предупреждение.
 */
internal object ModulationEmitter {

    /** Максимум кадров на один модулированный ход. */
    const val SEGMENT_CAP = 200

    /**
     * LFV: чередование подачи вокруг базовой.
     * @param amplitudeMm абсолютная амплитуда подачи, мм/об
     * @param cyclesPerRev число циклов на оборот
     */
    fun lfv(
        fromX: Double, fromZ: Double, toX: Double, toZ: Double,
        baseFeed: Double, amplitudeMm: Double, cyclesPerRev: Double,
        maxBlocksPerSecond: Int, rpm: Double,
    ): List<ModSegment>? {
        if (baseFeed <= 0.0 || cyclesPerRev <= 0.0) return null
        val distance = hypot(toX - fromX, toZ - fromZ)
        if (distance <= 1e-9) return null

        val rpmSafe = if (rpm > 0.0) rpm else 1000.0
        val cyclesPerSecond = rpmSafe * cyclesPerRev / 60.0
        if (maxBlocksPerSecond > 0 && cyclesPerSecond * 2.0 > maxBlocksPerSecond) return null

        val revolutions = distance / baseFeed
        val segments = ceil(revolutions * cyclesPerRev * 2.0).toInt().coerceAtLeast(2)
        if (segments > SEGMENT_CAP) return null

        val ratio = (amplitudeMm / baseFeed).coerceIn(0.0, 0.5)
        val low = baseFeed * (1.0 - ratio)
        val high = baseFeed * (1.0 + ratio)

        return (1..segments).map { i ->
            val t = i.toDouble() / segments
            ModSegment(
                x = fromX + (toX - fromX) * t,
                z = fromZ + (toZ - fromZ) * t,
                feed = if (i % 2 == 0) high else low,
                spindle = null,
            )
        }
    }

    /**
     * SSV: чередование оборотов ±amplitudePct вокруг базовых.
     */
    fun ssv(
        fromX: Double, fromZ: Double, toX: Double, toZ: Double,
        baseFeed: Double, baseRpm: Double, amplitudePct: Double, frequencyHz: Double,
    ): List<ModSegment>? {
        if (baseFeed <= 0.0 || baseRpm <= 0.0 || frequencyHz <= 0.0) return null
        val distance = hypot(toX - fromX, toZ - fromZ)
        if (distance <= 1e-9) return null

        val revolutions = distance / baseFeed
        val revsPerCycle = baseRpm / (60.0 * frequencyHz)
        if (revsPerCycle < 2.0) return null

        val cycles = revolutions / revsPerCycle
        if (cycles < 1.0) return null
        val segments = ceil(cycles * 8.0).toInt().coerceIn(2, SEGMENT_CAP)

        val ratio = (amplitudePct / 100.0).coerceIn(0.0, 0.5)
        val low = baseRpm * (1.0 - ratio)
        val high = baseRpm * (1.0 + ratio)

        return (1..segments).map { i ->
            val t = i.toDouble() / segments
            ModSegment(
                x = fromX + (toX - fromX) * t,
                z = fromZ + (toZ - fromZ) * t,
                feed = null,
                spindle = if (i % 2 == 0) high else low,
            )
        }
    }
}
