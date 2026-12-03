package com.example.techcalc.cam.sim

import com.example.techcalc.cam.core.AxisMask
import com.example.techcalc.cam.core.CycleSpec
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType
import com.example.techcalc.cam.core.RetractFeedMode
import com.example.techcalc.cam.core.RetractSpec
import com.example.techcalc.cam.nc.CycleExpander
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Точка траектории/заготовки: x — РАДИУС, z — осевая координата. */
data class SimPoint(val x: Double, val z: Double)

/** Тип перемещения для отрисовки. */
enum class SimMoveKind {
    CUT,      // рабочая подача
    PLUNGE,   // врезание
    RAPID,    // холостой ход
    RETRACT,  // отскок/отвод
    THREAD,   // резьбовой ход
    DWELL,    // выдержка (маркер)
    MODULATED,// модулированный ход (LFV/SSV)
}

/** Одно перемещение инструмента (полилиния для равномерной отрисовки). */
data class SimMove(
    val kind: SimMoveKind,
    val points: List<SimPoint>,
    val feed: Double? = null,
    /** Амплитуда модуляции (мм) — рисуется зубцом (LFV). */
    val modulationAmplitude: Double? = null,
    /** Угол оси C в конце хода (токарно-фрезерные операции). */
    val cAngleDeg: Double? = null,
)

/**
 * Результат симуляции: траектория по типам и остаточный профиль заготовки.
 * @param stockProfile остаточный радиус по Z (сэмплы от 0 до length)
 */
data class SimulationResult(
    val moves: List<SimMove>,
    val stockProfile: List<SimPoint>,
    val stockRadius: Double,
    val length: Double,
    val removedVolumeCm3: Double,
)

/**
 * Симулятор CAM-проходов: строит траекторию и снимает материал.
 *
 * Приближения:
 *   • съём считается по осевому профилю (радиус как функция Z);
 *   • не учитывается радиус пластины rε (для визуализации до��таточно);
 *   • дуги разбиваются на полилинию.
 */
object ToolpathSimulator {

    fun simulate(
        passes: List<Pass>,
        stockRadius: Double,
        length: Double,
        sampleStep: Double = 0.5,
    ): SimulationResult {
        val moves = buildMoves(passes)
        if (length <= 0.0) {
            return SimulationResult(moves, emptyList(), stockRadius, length, 0.0)
        }
        val n = max(2, (length / sampleStep).toInt() + 1)
        val stock = com.example.techcalc.cam.geom.StockProfile(length, stockRadius, n)

        for (m in moves) {
            if (m.kind == SimMoveKind.CUT || m.kind == SimMoveKind.PLUNGE ||
                m.kind == SimMoveKind.THREAD || m.kind == SimMoveKind.MODULATED
            ) {
                for (i in 0 until m.points.size - 1) {
                    val a = m.points[i]
                    val b = m.points[i + 1]
                    stock.removeSegment(a.x, a.z, b.x, b.z)
                }
            }
        }

        val profile = stock.profilePoints().map { SimPoint(it.x, it.z) }
        return SimulationResult(
            moves = moves,
            stockProfile = profile,
            stockRadius = stockRadius,
            length = length,
            removedVolumeCm3 = stock.removedVolumeCm3(),
        )
    }

    /** Классифицировать проходы в перемещения. */
    fun buildMoves(passes: List<Pass>): List<SimMove> {
        val moves = mutableListOf<SimMove>()
        var cur = SimPoint(0.0, 0.0)

        for (p in passes) {
            val end = SimPoint(p.point.x, p.point.z)
            when (p.type) {
                is PassType.Rapid -> {
                    // Учесть маску осей (одноосевые подъезд/отвод).
                    val endX = if (p.axis != AxisMask.Z_ONLY) p.point.x else cur.x
                    val endZ = if (p.axis != AxisMask.X_ONLY) p.point.z else cur.z
                    val end = SimPoint(endX, endZ)
                    moves.add(SimMove(SimMoveKind.RAPID, listOf(cur, end), cAngleDeg = p.cAngleDeg))
                    cur = end
                }

                is PassType.Linear,
                is PassType.EntryRamp,
                is PassType.ExitRamp -> {
                    if (p.cycleSpec is CycleSpec.FaceG94) {
                        // Разложение G94 прямоугольником — как исполнит стойка.
                        val feed = p.feed ?: 0.0
                        val ex = CycleExpander.expandFaceG94(cur.x, cur.z, p.point.x, p.point.z, feed)
                        var prev = cur
                        for (mv in ex) {
                            val np = SimPoint(mv.x, mv.z)
                            moves.add(
                                SimMove(
                                    if (mv.rapid) SimMoveKind.RAPID else SimMoveKind.CUT,
                                    listOf(prev, np),
                                    if (mv.rapid) null else mv.feed,
                                )
                            )
                            prev = np
                        }
                        cur = prev
                        continue
                    }
                    val end = SimPoint(
                        if (p.axis != AxisMask.Z_ONLY) p.point.x else cur.x,
                        if (p.axis != AxisMask.X_ONLY) p.point.z else cur.z,
                    )
                    val mod = p.feedModulation
                    if (mod != null) {
                        // LFV модулирует ПОДАЧУ вдоль хода (в УП — чередование F,
                        // см. ModulationEmitter). Рисуем вдоль пути, без поперечного
                        // смещения: иначе картинка не соответствует станку.
                        moves.add(
                            SimMove(
                                kind = SimMoveKind.MODULATED,
                                points = listOf(cur, end),
                                feed = p.feed,
                                modulationAmplitude = mod.amplitude,
                                cAngleDeg = p.cAngleDeg,
                            )
                        )
                    } else if (p.spindleModulation != null) {
                        moves.add(SimMove(SimMoveKind.MODULATED, listOf(cur, end), p.feed, cAngleDeg = p.cAngleDeg))
                    } else {
                        moves.add(SimMove(SimMoveKind.CUT, listOf(cur, end), p.feed, cAngleDeg = p.cAngleDeg))
                    }
                    p.retract?.let { moves.add(retractMove(end, it, p.feed)) }
                    cur = end
                }

                is PassType.Plunge -> {
                    when (val spec = p.cycleSpec) {
                        is CycleSpec.CannedCycleG8x -> {
                            val ex = CycleExpander.expandCannedG8x(
                                x = p.point.x,
                                rPlane = spec.rPlane,
                                zEnd = spec.zEnd,
                                peckDepth = spec.peckDepth,
                                fullRetract = true,
                            )
                            cur = appendExpansion(moves, cur, ex)
                        }

                        is CycleSpec.PeckDrillingG74 -> {
                            val ex = CycleExpander.expandCannedG8x(
                                x = p.point.x,
                                rPlane = spec.rPlane,
                                zEnd = spec.zEnd,
                                peckDepth = spec.peckDepth,
                                fullRetract = true,
                            )
                            cur = appendExpansion(moves, cur, ex)
                        }

                        is CycleSpec.GroovingG75 -> {
                            val start = if (spec.startRadius > 0.0) spec.startRadius else cur.x
                            val ex = CycleExpander.expandGroovingG75(
                                z = p.point.z,
                                startRadius = start,
                                bottomRadius = p.point.x,
                                peckDepth = spec.peckDepth,
                                retract = spec.retract,
                            )
                            cur = appendExpansion(moves, cur, ex)
                        }

                        else -> {
                            moves.add(SimMove(SimMoveKind.PLUNGE, listOf(cur, end), p.feed, cAngleDeg = p.cAngleDeg))
                            p.retract?.let { moves.add(retractMove(end, it, p.feed)) }
                            cur = end
                        }
                    }
                }

                is PassType.Retract -> {
                    moves.add(SimMove(SimMoveKind.RETRACT, listOf(cur, end), p.feed, cAngleDeg = p.cAngleDeg))
                    cur = end
                }

                is PassType.Arc -> {
                    val poly = arcPolyline(cur, end, p)
                    moves.add(SimMove(SimMoveKind.CUT, poly, p.feed, cAngleDeg = p.cAngleDeg))
                    cur = end
                }

                is PassType.ThreadSync -> {
                    moves.add(SimMove(SimMoveKind.THREAD, listOf(cur, end), p.feed, cAngleDeg = p.cAngleDeg))
                    cur = end
                }

                is PassType.Dwell -> {
                    moves.add(SimMove(SimMoveKind.DWELL, listOf(cur, cur)))
                }

                is PassType.SafeRetract -> {
                    moves.add(SimMove(SimMoveKind.RETRACT, listOf(cur, SimPoint(cur.x, cur.z + 2.0)), cAngleDeg = p.cAngleDeg))
                }

                else -> Unit
            }
        }
        return moves
    }

    /**
     * Максимальный радиус X по всем точкам траектории (мм).
     * Нужен для авто-viewport, чтобы отскок выше радиуса заготовки
     * не обрезался по верхней границе холста.
     */
    fun maxRadius(moves: List<SimMove>): Double =
        moves.maxOfOrNull { m -> m.points.maxOfOrNull { it.x } ?: 0.0 } ?: 0.0

    /** Максимальный Z по всем точкам траектории (мм) — для авто-viewport. */
    fun maxZ(moves: List<SimMove>): Double =
        moves.maxOfOrNull { m -> m.points.maxOfOrNull { it.z } ?: 0.0 } ?: 0.0

    /** Длина одного перемещения (мм). */
    fun moveLength(m: SimMove): Double {
        var sum = 0.0
        for (i in 0 until m.points.size - 1) {
            sum += hypot(
                m.points[i + 1].x - m.points[i].x,
                m.points[i + 1].z - m.points[i].z,
            )
        }
        return sum
    }

    /** Накопленная длина к концу каждого перемещения. */
    fun cumulativeLengths(moves: List<SimMove>): DoubleArray {
        val out = DoubleArray(moves.size + 1)
        for (i in moves.indices) out[i + 1] = out[i] + moveLength(moves[i])
        return out
    }

    /** Индекс кадра (перемещения) по прогрессу 0..1. */
    fun frameAtProgress(moves: List<SimMove>, progress: Float): Int {
        if (moves.isEmpty()) return 0
        val cum = cumulativeLengths(moves)
        val total = cum.last()
        if (total <= 0.0) return 0
        val target = total * progress.coerceIn(0f, 1f).toDouble()
        var f = 0
        while (f < moves.size && cum[f + 1] <= target) f++
        return f.coerceAtMost(moves.lastIndex)
    }

    /** Прогресс 0..1 на конец кадра [frame]. */
    fun progressAtFrame(moves: List<SimMove>, frame: Int): Float {
        if (moves.isEmpty()) return 0f
        val cum = cumulativeLengths(moves)
        val total = cum.last()
        if (total <= 0.0) return 0f
        val f = frame.coerceIn(0, moves.lastIndex)
        return (cum[f + 1] / total).toFloat().coerceIn(0f, 1f)
    }

    /** Траектория, пройденная до конца кадра [frame] включительно. */
    fun movesUpToFrame(moves: List<SimMove>, frame: Int): List<SimMove> {
        if (moves.isEmpty()) return emptyList()
        val f = frame.coerceIn(0, moves.lastIndex)
        return moves.subList(0, f + 1)
    }

    /** Положение резца к концу кадра [frame]. */
    fun toolPositionAtFrame(moves: List<SimMove>, frame: Int): SimPoint? {
        if (moves.isEmpty()) return null
        val f = frame.coerceIn(0, moves.lastIndex)
        return moves[f].points.lastOrNull()
    }

    /** Общая длина траектории (мм). */
    fun totalLength(moves: List<SimMove>): Double {
        var sum = 0.0
        for (m in moves) {
            for (i in 0 until m.points.size - 1) {
                sum += hypot(
                    m.points[i + 1].x - m.points[i].x,
                    m.points[i + 1].z - m.points[i].z,
                )
            }
        }
        return sum
    }

    /** Срез траектории по прогрессу 0..1 — для покадровой анимации. */
    fun sliceMoves(moves: List<SimMove>, progress: Float): List<SimMove> {
        if (progress >= 1f) return moves
        val total = totalLength(moves)
        if (total <= 0.0) return emptyList()
        var budget = total * progress.coerceIn(0f, 1f)
        val out = mutableListOf<SimMove>()

        for (m in moves) {
            if (budget <= 0.0) break
            val pts = mutableListOf<SimPoint>()
            if (m.points.isNotEmpty()) pts.add(m.points.first())
            var cutDone = false
            for (i in 0 until m.points.size - 1) {
                val a = m.points[i]
                val b = m.points[i + 1]
                val segLen = hypot(b.x - a.x, b.z - a.z)
                if (segLen <= 1e-9) continue
                if (segLen <= budget) {
                    pts.add(b)
                    budget -= segLen
                } else {
                    val t = budget / segLen
                    pts.add(SimPoint(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t))
                    budget = 0.0
                    cutDone = true
                }
                if (cutDone) break
            }
            if (pts.size >= 2) out.add(m.copy(points = pts))
            if (cutDone) break
        }
        return out
    }

    /** Положение резца на траектории по прогрессу 0..1. */
    fun toolPosition(moves: List<SimMove>, progress: Float): SimPoint? {
        val total = totalLength(moves)
        if (total <= 0.0) return null
        var budget = total * progress.coerceIn(0f, 1f)
        for (m in moves) {
            for (i in 0 until m.points.size - 1) {
                val a = m.points[i]
                val b = m.points[i + 1]
                val segLen = hypot(b.x - a.x, b.z - a.z)
                if (segLen <= 1e-9) continue
                if (segLen <= budget) {
                    budget -= segLen
                } else {
                    val t = budget / segLen
                    return SimPoint(a.x + (b.x - a.x) * t, a.z + (b.z - a.z) * t)
                }
            }
        }
        return moves.lastOrNull()?.points?.lastOrNull()
    }

    /** Дописать разложение цикла в список перемещений; вернуть конечную точку. */
    private fun appendExpansion(
        moves: MutableList<SimMove>,
        from: SimPoint,
        ex: List<CycleExpander.Move>,
    ): SimPoint {
        var prev = from
        for (mv in ex) {
            val np = SimPoint(mv.x, mv.z)
            moves.add(
                SimMove(
                    kind = if (mv.rapid) SimMoveKind.RAPID else SimMoveKind.CUT,
                    points = listOf(prev, np),
                    feed = if (mv.rapid) null else mv.feed,
                )
            )
            prev = np
        }
        return prev
    }

    private fun retractMove(end: SimPoint, spec: RetractSpec, cutFeed: Double?): SimMove {
        val a = Math.toRadians(spec.angleDeg)
        val dr = spec.height * cos(a)
        val dz = spec.height * sin(a)
        val target = SimPoint(end.x + dr, end.z + dz)
        val f = if (spec.feedMode == RetractFeedMode.Feed) cutFeed?.times(spec.feedFactor) else null
        return SimMove(SimMoveKind.RETRACT, listOf(end, target), f)
    }

    private fun arcPolyline(start: SimPoint, end: SimPoint, p: Pass): List<SimPoint> {
        val arc = p.arc ?: return listOf(start, end)
        val cx = arc.centerX
        val cz = arc.centerZ
        val r = arc.radius
        val sx = arc.startX ?: start.x
        val sz = arc.startZ ?: start.z
        var a0 = atan2(sz - cz, sx - cx)
        var a1 = atan2(end.z - cz, end.x - cx)
        if (arc.clockwise) {
            while (a1 > a0) a1 -= 2.0 * PI
        } else {
            while (a1 < a0) a1 += 2.0 * PI
        }
        val steps = 24
        val out = mutableListOf<SimPoint>()
        for (i in 0..steps) {
            val a = a0 + (a1 - a0) * i / steps
            out.add(SimPoint(cx + r * cos(a), cz + r * sin(a)))
        }
        return out
    }
}
