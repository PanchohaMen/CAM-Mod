package com.example.techcalc.cam.sim

import com.example.techcalc.cam.nc.NcBlock
import com.example.techcalc.cam.nc.NcParser
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Backplot: восстановление траектории инструмента из текста УП (ISO-6983).
 *
 * Работает поверх [NcParser], поэтому показывает ИМЕННО то, что записано в
 * программе (в отличие от симуляции по Pass). X переводится из диаметра в
 * радиус, если стойка программируется по диаметру.
 *
 * Ограничения: дуги G02/G03 пока аппроксимируются отрезком до конечной точки
 * (полный разбор I/K — следующий шаг).
 */
object NcBackplot {

    fun toMoves(
        blocks: List<NcBlock>,
        diameterProgramming: Boolean = true,
        initial: SimPoint = SimPoint(0.0, 0.0),
    ): List<SimMove> {
        val moves = mutableListOf<SimMove>()
        var cur = initial
        var modalX = initial.x
        var modalZ = initial.z
        var modalF: Double? = null
        var modalC: Double? = null
        var cEverSet = false
        var absolute = true

        fun scaleX(v: Double): Double = if (diameterProgramming) v / 2.0 else v

        for (b in blocks) {
            val g = b.gCodes()
            if (g.contains(90)) absolute = true
            if (g.contains(91)) absolute = false

            val xWord = b.value('X')
            val zWord = b.value('Z')
            b.value('F')?.let { modalF = it }
            b.value('C')?.let { modalC = it; cEverSet = true }

            val isRapid = g.contains(0)
            val isLinear = g.contains(1)
            val isArc = g.contains(2) || g.contains(3)
            if (!isRapid && !isLinear && !isArc) continue

            val dX = xWord?.let { scaleX(it) } ?: 0.0
            val dZ = zWord ?: 0.0
            val endX = if (absolute) (xWord?.let { scaleX(it) } ?: modalX) else modalX + dX
            val endZ = if (absolute) (zWord ?: modalZ) else modalZ + dZ

            val np = SimPoint(endX, endZ)

            // Дуга G02/G03 с I/K: восстанавливаем центр и строим полилинию.
            if (isArc) {
                val i = b.value('I') ?: 0.0
                val k = b.value('K') ?: 0.0
                if (abs(i) + abs(k) > 1e-9) {
                    val cx = cur.x + i
                    val cz = cur.z + k
                    val radius = hypot(cur.x - cx, cur.z - cz)
                    var a0 = atan2(cur.z - cz, cur.x - cx)
                    var a1 = atan2(endZ - cz, endX - cx)
                    if (g.contains(2)) {
                        while (a1 > a0) a1 -= 2.0 * PI
                    } else {
                        while (a1 < a0) a1 += 2.0 * PI
                    }
                    val steps = 24
                    val pts = (0..steps).map { s ->
                        val a = a0 + (a1 - a0) * s / steps
                        SimPoint(cx + radius * cos(a), cz + radius * sin(a))
                    }
                    moves.add(SimMove(SimMoveKind.CUT, pts, modalF, cAngleDeg = if (cEverSet) modalC else null))
                    cur = np
                    modalX = endX
                    modalZ = endZ
                    continue
                }
            }

            val kind = if (isRapid) SimMoveKind.RAPID else SimMoveKind.CUT
            moves.add(SimMove(kind, listOf(cur, np), if (isRapid) null else modalF, cAngleDeg = if (cEverSet) modalC else null))
            cur = np
            modalX = endX
            modalZ = endZ
        }
        return moves
    }

    fun toMoves(text: String, diameterProgramming: Boolean = true): List<SimMove> =
        toMoves(NcParser.parse(text), diameterProgramming)
}
