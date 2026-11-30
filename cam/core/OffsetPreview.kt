package com.example.techcalc.cam.core

import com.example.techcalc.contour_editor.*
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * ЭКВИДИСТАНТА КОНТУРА ДЛЯ КОМПЕНСАЦИИ G41/G42.
 *
 * Перенесено в модуль CAM: коррекция инструмента относится к формированию
 * траектории/кода для станка. Редактор использует её только для превью.
 */

/** Смещённый сегмент для отрисовки/траектории. X в диаметрах, C — линейная ось. */
data class OffsetSegment(
    val startX: Double, val startC: Double,
    val endX: Double, val endC: Double,
    val bulge: Double,
    val layerId: Long
)

/**
 * Вычисляет эквидистанту контура на радиус фрезы.
 *
 * Правила коррекции:
 *   G41 — инструмент слева от направления движения.
 *   G42 — инструмент справа.
 *
 * Для линий смещение по нормали на toolR.
 * Для дуг угол раствора (sweep) неизменен, радиус меняется:
 *   G41 + CCW (G3) -> r - toolR
 *   G41 + CW  (G2) -> r + toolR
 *   G42 + CCW (G3) -> r + toolR
 *   G42 + CW  (G2) -> r - toolR
 *
 * Если после смещения радиус дуги стал меньше 0 — сегмент пропускается.
 */
fun computeOffsetSegments(
    state: ContourEditorState,
    toolRadius: Double,
    compDir: String
): List<OffsetSegment> {
    if (toolRadius <= 0.0) return emptyList()
    val offsetSign = if (compDir == "G41") 1.0 else -1.0
    val vMap = state.vertices.associateBy { it.id }

    // Внутренний тип: смещённый сегмент в единичных координатах (X/2).
    data class SegOff(
        val startU: Double, val startV: Double,
        val endU: Double, val endV: Double,
        val bulge: Double,
        val valid: Boolean
    )

    // ── Шаг 1. Смещение каждого сегмента независимо ──
    val offsets = HashMap<Long, SegOff>()
    for (seg in state.segments) {
        val v1 = vMap[seg.startVertexId]
        val v2 = vMap[seg.endVertexId]
        if (v1 == null || v2 == null) {
            offsets[seg.id] = SegOff(0.0, 0.0, 0.0, 0.0, 0.0, false)
            continue
        }
        val p1u = v1.x / 2.0
        val p1v = v1.c
        val p2u = v2.x / 2.0
        val p2v = v2.c

        if (seg.isLine) {
            val dx = p2u - p1u
            val dy = p2v - p1v
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-6) {
                offsets[seg.id] = SegOff(0.0, 0.0, 0.0, 0.0, 0.0, false)
                continue
            }
            val nx = -dy / len * offsetSign
            val ny = dx / len * offsetSign
            offsets[seg.id] = SegOff(
                p1u + nx * toolRadius, p1v + ny * toolRadius,
                p2u + nx * toolRadius, p2v + ny * toolRadius,
                0.0, true
            )
        } else {
            val arc = IntersectionEngine.arcParameters(seg, v1, v2)
            if (arc == null) {
                offsets[seg.id] = SegOff(0.0, 0.0, 0.0, 0.0, 0.0, false)
                continue
            }
            val isCCW = arc.sweep > 0
            val newR = when {
                offsetSign > 0 && isCCW -> arc.r - toolRadius
                offsetSign > 0 && !isCCW -> arc.r + toolRadius
                offsetSign < 0 && isCCW -> arc.r + toolRadius
                else -> arc.r - toolRadius
            }
            if (newR < 0.001) {
                offsets[seg.id] = SegOff(0.0, 0.0, 0.0, 0.0, 0.0, false)
                continue
            }
            val endAngle = arc.startAngle + arc.sweep
            val nsU = arc.cx + newR * cos(arc.startAngle)
            val nsV = arc.cy + newR * sin(arc.startAngle)
            val neU = arc.cx + newR * cos(endAngle)
            val neV = arc.cy + newR * sin(endAngle)
            offsets[seg.id] = SegOff(nsU, nsV, neU, neV, tan(arc.sweep / 4.0), true)
        }
    }

    // ── Шаг 2. Карта vertexId -> сегменты (только с валидным смещением) ──
    val vertexToSegs = HashMap<Long, MutableList<EditorSegment>>()
    for (seg in state.segments) {
        if (offsets[seg.id]?.valid != true) continue
        vertexToSegs.getOrPut(seg.startVertexId) { mutableListOf() }.add(seg)
        vertexToSegs.getOrPut(seg.endVertexId) { mutableListOf() }.add(seg)
    }

    // ── Шаг 3. Угловые дуги для внешних углов ──
    val cornerArcs = mutableListOf<OffsetSegment>()

    fun tangentDir(seg: EditorSegment, atEnd: Boolean): Pair<Double, Double>? {
        val va = vMap[seg.startVertexId] ?: return null
        val vb = vMap[seg.endVertexId] ?: return null
        return if (seg.isLine) {
            Pair(vb.x / 2.0 - va.x / 2.0, vb.c - va.c)
        } else {
            val arc = IntersectionEngine.arcParameters(seg, va, vb) ?: return null
            val ang = if (atEnd) arc.startAngle + arc.sweep else arc.startAngle
            val sgn = if (arc.sweep > 0) 1.0 else -1.0
            Pair(sgn * -sin(ang), sgn * cos(ang))
        }
    }

    for ((vId, segs) in vertexToSegs) {
        if (segs.size != 2) continue
        val s1 = segs[0]
        val s2 = segs[1]
        if (s1.id == s2.id) continue

        val incoming: EditorSegment
        val outgoing: EditorSegment
        if (s1.endVertexId == vId && s2.startVertexId == vId) {
            incoming = s1; outgoing = s2
        } else if (s2.endVertexId == vId && s1.startVertexId == vId) {
            incoming = s2; outgoing = s1
        } else continue

        val oIn = offsets[incoming.id] ?: continue
        val oOut = offsets[outgoing.id] ?: continue
        if (!oIn.valid || !oOut.valid) continue

        val inTan = tangentDir(incoming, atEnd = true) ?: continue
        val outTan = tangentDir(outgoing, atEnd = false) ?: continue
        val inLen = sqrt(inTan.first.pow(2) + inTan.second.pow(2))
        val outLen = sqrt(outTan.first.pow(2) + outTan.second.pow(2))
        if (inLen < 1e-9 || outLen < 1e-9) continue

        val cross = (inTan.first / inLen) * (outTan.second / outLen) -
                (inTan.second / inLen) * (outTan.first / outLen)

        if (cross * offsetSign >= 0) continue

        val e1u = oIn.endU
        val e1v = oIn.endV
        val e2u = oOut.startU
        val e2v = oOut.startV
        val gap = sqrt((e2u - e1u).pow(2) + (e2v - e1v).pow(2))
        if (gap < 1e-4) continue

        val vv = vMap[vId] ?: continue
        val vU = vv.x / 2.0
        val vV = vv.c
        val a1 = atan2(e1v - vV, e1u - vU)
        val a2 = atan2(e2v - vV, e2u - vU)
        var sweep = a2 - a1
        while (sweep > PI) sweep -= 2 * PI
        while (sweep <= -PI) sweep += 2 * PI
        if (abs(sweep) < 1e-4) continue

        cornerArcs.add(
            OffsetSegment(
                e1u * 2.0, e1v,
                e2u * 2.0, e2v,
                tan(sweep / 4.0),
                incoming.layerId
            )
        )
    }

    // ── Шаг 4. Итог: все смещённые сегменты + угловые дуги ──
    val result = mutableListOf<OffsetSegment>()
    for (seg in state.segments) {
        val o = offsets[seg.id] ?: continue
        if (!o.valid) continue
        result.add(
            OffsetSegment(
                o.startU * 2.0, o.startV,
                o.endU * 2.0, o.endV,
                o.bulge, seg.layerId
            )
        )
    }
    result.addAll(cornerArcs)
    return result
}
