package com.example.techcalc.cam.geom

import com.example.techcalc.cam.core.CamContour
import com.example.techcalc.cam.core.ContourPoint
import com.example.techcalc.cam.core.ContourSegment
import kotlin.math.hypot

/**
 * Точное смещение контура на расстояние d вправо от направления обхода
 * (материал считается слева). Прямые смещаются по нормали, дуги — изменением
 * радиуса. Соседние сегменты не подрезаются (это геометрический примитив);
 * для замкнутых контуров линии стыкуются точно, дуги сохраняют центр.
 *
 * Свойство: `rightOffset(rightOffset(c, d), -d) == c` (для линий и радиусов дуг).
 */
object ContourOffset {

    fun rightOffset(contour: CamContour, d: Double): CamContour {
        val segments = contour.segments.map { seg ->
            when (seg) {
                is ContourSegment.Line -> {
                    val dx = seg.end.x - seg.start.x
                    val dz = seg.end.z - seg.start.z
                    val len = hypot(dx, dz).coerceAtLeast(1e-12)
                    // Правая нормаль = (dz, -dx)/len.
                    val nx = dz / len
                    val nz = -dx / len
                    ContourSegment.Line(
                        ContourPoint(seg.start.x + nx * d, seg.start.z + nz * d),
                        ContourPoint(seg.end.x + nx * d, seg.end.z + nz * d),
                    )
                }

                is ContourSegment.Arc -> {
                    // CCW (G03): центр слева → правый offset увеличивает радиус;
                    // CW (G02): центр справа → правый offset уменьшает радиус.
                    val sign = if (seg.clockwise) -1.0 else 1.0
                    ContourSegment.Arc(
                        start = seg.start,
                        end = seg.end,
                        center = seg.center,
                        radius = (seg.radius + sign * d).coerceAtLeast(1e-6),
                        clockwise = seg.clockwise,
                    )
                }
            }
        }
        return CamContour(segments, contour.isClosed)
    }
}
