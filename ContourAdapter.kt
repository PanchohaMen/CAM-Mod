package com.example.techcalc.cam.core

import com.example.techcalc.contour_editor.Contour
import com.example.techcalc.contour_editor.EditorSegment
import com.example.techcalc.contour_editor.EditorVertex
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

/**
 * Мост CAD → CAM: контур редактора в нейтральный CamContour.
 *
 * Конвенция редактора: `EditorVertex.x` — ДИАМЕТР, `EditorVertex.c` — Z.
 * Конвенция CAM: `ContourPoint.x` — РАДИУС, z — Z. Здесь выполняется
 * единственная конверсия диаметр→радиус.
 *
 * Дуга из bulge повторяет математику IntersectionEngine.arcParameters
 * редактора (theta = 4·atan(bulge), r = chord / (2·sin(theta/2))).
 */
fun Contour.toCamContour(): CamContour {
    val byId = verts.associateBy { it.id }
    val segs = mutableListOf<ContourSegment>()

    for (seg in segments) {
        if (seg.isConstruction) continue
        val v1 = byId[seg.startVertexId] ?: continue
        val v2 = byId[seg.endVertexId] ?: continue

        val start = v1.toContourPoint()
        val end = v2.toContourPoint()

        if (seg.isLine) {
            segs.add(ContourSegment.Line(start, end))
        } else {
            segs.add(buildArc(seg, start, end) ?: ContourSegment.Line(start, end))
        }
    }

    return CamContour(segs, isClosed)
}

private fun EditorVertex.toContourPoint(): ContourPoint = ContourPoint(x / 2.0, c)

private fun buildArc(seg: EditorSegment, start: ContourPoint, end: ContourPoint): ContourSegment.Arc? {
    val dx = end.x - start.x
    val dz = end.z - start.z
    val chord = hypot(dx, dz)
    if (chord < 1e-9) return null

    val theta = 4.0 * atan(seg.bulge)          // полный разворот дуги, рад
    val sinHalf = abs(sin(theta / 2.0))
    if (sinHalf < 1e-9) return null
    val radius = chord / (2.0 * sinHalf)

    // Смещение центра от середины хорды вдоль левой нормали p1→p2.
    val tanHalf = tan(theta / 2.0)
    if (abs(tanHalf) < 1e-9) return null
    val hSigned = (chord / 2.0) / tanHalf
    val perpX = -dz / chord
    val perpZ = dx / chord
    val midX = (start.x + end.x) / 2.0
    val midZ = (start.z + end.z) / 2.0
    val center = ContourPoint(midX + perpX * hSigned, midZ + perpZ * hSigned)

    return ContourSegment.Arc(
        start = start,
        end = end,
        center = center,
        radius = radius,
        clockwise = seg.bulge < 0.0,
    )
}
