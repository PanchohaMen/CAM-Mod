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

    /**
     * G81/G82/G83 (осевое сверление): выход в плоскость R, далее пеки до zEnd.
     * Циклы G83/G74 выводят инструмент в R-плоскость для эвакуации стружки;
     * G81/G82 — один проход (peckDepth <= 0).
     */
    fun expandCannedG8x(
        x: Double,
        rPlane: Double,
        zEnd: Double,
        peckDepth: Double,
        fullRetract: Boolean,
    ): List<Move> {
        val out = mutableListOf<Move>()
        out.add(Move(x, rPlane, rapid = true))
        val span = kotlin.math.abs(zEnd - rPlane)
        val peck = if (peckDepth > 0.0) peckDepth else span.coerceAtLeast(1e-6)
        var z = rPlane
        while (z > zEnd + 1e-9) {
            val nextZ = (z - peck).coerceAtLeast(zEnd)
            out.add(Move(x, nextZ, rapid = false))
            val retractZ = if (fullRetract) rPlane else (nextZ + kotlin.math.min(peck, 1.0))
            out.add(Move(x, retractZ, rapid = true))
            z = nextZ
        }
        return out
    }

    /**
     * G75 (радиальная канавка): пек по X от поверхности заготовки до дна
     * на позиции Z, с отводом [retract] мм на каждом пеке.
     */
    fun expandGroovingG75(
        z: Double,
        startRadius: Double,
        bottomRadius: Double,
        peckDepth: Double,
        retract: Double,
    ): List<Move> {
        val out = mutableListOf<Move>()
        out.add(Move(startRadius, z, rapid = true))
        val peck = if (peckDepth > 0.0) peckDepth else 1.0
        var r = startRadius
        while (r > bottomRadius + 1e-9) {
            val nextR = (r - peck).coerceAtLeast(bottomRadius)
            out.add(Move(nextR, z, rapid = false))
            out.add(Move(nextR + retract, z, rapid = true))
            r = nextR
        }
        return out
    }
}
