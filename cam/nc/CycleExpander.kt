package com.example.techcalc.cam.nc

/**
 * Разложение нативных циклов Fanuc на элементарные движения.
 *
 * Одна функция — два потребителя: [NCGenerator.emitExpanded] (реальный G-код)
 * и [com.example.techcalc.cam.sim.ToolpathSimulator] (визуализация). Это
 * гарантирует, что симуляция показывает то же, что исполнит стойка.
 */
object CycleExpander {

    /** Одно элементарное движение цикла (координаты — РАДИУС по X). */
    data class Move(val x: Double, val z: Double, val rapid: Boolean, val feed: Double? = null)

    /**
     * G94 (face turning), от текущей позиции (startX, startZ) к (targetX, targetZ):
     *   1. rapid по Z на глубину,
     *   2. рабочая подача по X до цели,
     *   3. рабочая подача по Z обратно к плоскости старта,
     *   4. rapid по X в стартовый X.
     */
    fun expandFaceG94(
        startX: Double,
        startZ: Double,
        targetX: Double,
        targetZ: Double,
        feed: Double,
    ): List<Move> = listOf(
        Move(startX, targetZ, rapid = true),
        Move(targetX, targetZ, rapid = false, feed),
        Move(targetX, startZ, rapid = false, feed),
        Move(startX, startZ, rapid = true),
    )
}
