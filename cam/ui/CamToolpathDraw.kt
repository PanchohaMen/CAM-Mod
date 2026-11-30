package com.example.techcalc.cam.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.example.techcalc.cam.core.ToolGeometryHelper
import com.example.techcalc.cam.core.ToolPosition
import com.example.techcalc.cam.sim.SimMoveKind
import com.example.techcalc.cam.sim.SimulationResult

/**
 * Отрисовка траектории CAM в произвольном DrawScope.
 *
 * `toScreen(z, xRadius)` переводит мировые координаты (Z, радиус X)
 * в экранные. Это позволяет переиспользовать отрисовку и в панели CAM,
 * и на основном холсте CAD (EditorCanvas) через его worldToScreen.
 *
 * Цвета: подача — зелёный, врезание — красный, холостой — синий пунктир,
 * отскок — оранжевый пунктир, резьба — фиолетовый. Серая заливка — остаток.
 *
 * @param toolTipOffset смещение теоретической вершины от центра пластины (мм).
 *   Рассчитывается через ToolGeometryHelper.calculateTipOffset.
 * @param noseRadius радиус при вершине rε (мм) — рисуется окружность касания.
 * @param toolPosition позиция инструмента (Front/Back/Axial) — определяет
 *   ориентацию маркера и是否需要 зеркальное отражение.
 * @param isG42 true если включена коррекция G42 — определяет сторону
 *   смещения окружности rε относительно траектории.
 */
fun DrawScope.drawCamToolpath(
    sim: SimulationResult,
    toScreen: (z: Double, xRadius: Double) -> Offset,
    stockColor: Color = Color(0xFF37474F),
    moveAlpha: Float = 1f,
    drawStock: Boolean = true,
    moves: List<com.example.techcalc.cam.sim.SimMove>? = null,
    toolPosition: com.example.techcalc.cam.sim.SimPoint? = null,
    toolEdgeOffsetX: Double = 0.0,
    toolEdgeOffsetZ: Double = 0.0,
    /** Смещение теоретической вершины от центра пластины (X, Z), мм. */
    toolTipOffsetX: Double = 0.0,
    toolTipOffsetZ: Double = 0.0,
    /** Радиус при вершине rε, мм. */
    noseRadius: Double = 0.0,
    /** Позиция инструмента (Front/Back/Axial). */
    toolOrientation: ToolPosition = ToolPosition.Front,
    /** Включена ли коррекция G42 (влияет на сторону смещения rε). */
    isG42: Boolean = true,
    /** Экстент X (радиус) для масштаба маркера rε; по умолчанию — радиус заготовки. */
    viewportRadius: Double = sim.stockRadius,
    /** Экстент Z для масштаба маркера rε; по умолчанию — длина заготовки. */
    viewportLength: Double = sim.length,
) {
    if (sim.stockProfile.isEmpty()) return

    if (drawStock) {
        val origin = toScreen(sim.stockProfile.first().z, 0.0)
        val stock = Path().apply {
            moveTo(origin.x, origin.y)
            sim.stockProfile.forEach { p ->
                val o = toScreen(p.z, p.x)
                lineTo(o.x, o.y)
            }
            val last = toScreen(sim.stockProfile.last().z, 0.0)
            lineTo(last.x, last.y)
            close()
        }
        drawPath(stock, stockColor)
    }

    val drawn = moves ?: sim.moves
    for (m in drawn) {
        if (m.points.size < 2) continue
        val path = Path().apply {
            val p0 = toScreen(m.points.first().z, m.points.first().x)
            moveTo(p0.x, p0.y)
            for (i in 1 until m.points.size) {
                val o = toScreen(m.points[i].z, m.points[i].x)
                lineTo(o.x, o.y)
            }
        }
        val (color, dashed) = when (m.kind) {
            SimMoveKind.CUT -> Color(0xFF4CAF50) to false
            SimMoveKind.PLUNGE -> Color(0xFFE53935) to false
            SimMoveKind.RAPID -> Color(0xFF42A5F5) to true
            SimMoveKind.RETRACT -> Color(0xFFFFA726) to true
            SimMoveKind.THREAD -> Color(0xFFAB47BC) to false
            SimMoveKind.DWELL -> Color(0xFFFFEB3B) to true
            SimMoveKind.MODULATED -> Color(0xFF00E5FF) to true
        }
        drawPath(
            path = path,
            color = color.copy(alpha = color.alpha * moveAlpha),
            style = Stroke(
                width = if (dashed) 1.2f else 2f,
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(8f, 6f)) else null,
            ),
        )
    }

    // Расширенный маркер резца с учётом TNR и ориентации.
    if (toolPosition != null) {
        // Теоретическая вершина T — жёлтая точка
        val tipScreen = toScreen(
            toolPosition.z + toolEdgeOffsetZ + toolTipOffsetZ,
            toolPosition.x + toolEdgeOffsetX + toolTipOffsetX,
        )

        // Рисуем окружность rε вокруг теоретической вершины
        if (noseRadius > 0.0) {
            // Масштаб: сколько пикселей в 1 мм по оси X
            val pad = 12f
            val w = size.width - 2 * pad
            val h = size.height - 2 * pad
            val scaleX = w.toDouble() / viewportRadius
            val scaleY = h.toDouble() / viewportLength
            val scale = minOf(scaleX, scaleY)
            val rEpsilonScreen = (noseRadius * scale).toFloat().coerceAtLeast(3f)

            // Смещение центра окружности rε в зависимости от G41/G42
            // Для G42 (наружная обточка): центр смещён ВПРАВО от контура
            // Для G41 (расточка): центр смещён ВЛЕВО
            val compSign = if (isG42) 1.0 else -1.0
            val compOffsetX = compSign * noseRadius * toolOrientation.compXSign()
            val compOffsetZ = 0.0

            val centerScreen = toScreen(
                toolPosition.z + toolEdgeOffsetZ + toolTipOffsetZ + compOffsetZ,
                toolPosition.x + toolEdgeOffsetX + toolTipOffsetX + compOffsetX,
            )

            // Окружность rε (полупрозрачная, показывает зону резания)
            drawCircle(
                color = Color(0xFF2196F3).copy(alpha = 0.25f),
                radius = rEpsilonScreen,
                center = centerScreen,
            )
            drawCircle(
                color = Color(0xFF2196F3).copy(alpha = 0.7f),
                radius = rEpsilonScreen,
                center = centerScreen,
                style = Stroke(width = 1.5f),
            )

            // Теоретическая вершина T — яркая точка в центре окружности
            drawCircle(
                color = Color(0xFFFFD54F),
                radius = 4f,
                center = tipScreen,
            )
            drawCircle(
                color = Color(0xFF000000),
                radius = 4f,
                center = tipScreen,
                style = Stroke(width = 1f),
            )
        } else {
            // Без TNR — простая точка
            drawCircle(color = Color(0xFFFFD54F), radius = 5f, center = tipScreen)
            drawCircle(color = Color(0xFF000000), radius = 5f, center = tipScreen, style = Stroke(width = 1.5f))
        }

        // Индикатор orientation (маленькая стрелка)
        if (toolOrientation == ToolPosition.Back) {
            // Для back tool — красный кружок-метка
            drawCircle(
                color = Color(0xFFFF5252).copy(alpha = 0.6f),
                radius = 8f,
                center = tipScreen,
            )
        }
    }
}

/**
 * Получение знака для смещения компенсационного вектора.
 * Back tool: компенсация по X инвертирована.
 */
private fun ToolPosition.compXSign(): Double = when (this) {
    ToolPosition.Front -> 1.0
    ToolPosition.Back -> -1.0
    ToolPosition.Axial -> 1.0
}
