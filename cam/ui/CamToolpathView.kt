package com.example.techcalc.cam.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.ToolGeometryHelper
import com.example.techcalc.cam.core.ToolPosition
import com.example.techcalc.cam.sim.ToolpathSimulator

/**
 * Отрисовка траектории CAM и съёма материала (панель CAM).
 *
 * Два слоя в одном Canvas (согласованный масштаб):
 *   • статический toolpath — вся траектория УП (при активной симуляции — бледный);
 *   • след симуляции — пройденная часть + маркер резца; рисуется ТОЛЬКО
 *     когда [frame] != null (т.е. симуляция активна).
 *
 * @param frame если задан — рисуется след до этого кадра включительно + маркер.
 *   null — только статический toolpath (симуляция не запущена / остановлена).
 * @param edgeOffsetX/edgeOffsetZ смещение вершины для активной кромки (мм).
 * @param noseRadius радиус при вершине rε (мм) — рисуется окружность касания.
 * @param toolPosition позиция инструмента (Front/Back) — определяет
 *   ориентацию маркера и зеркальное отражение.
 * @param isG42 true если включена коррекция G42.
 */
private const val STATIC_LAYER_ALPHA = 0.35f

@Composable
fun CamToolpathView(
    passes: List<Pass>,
    stockDiameter: Double,
    length: Double,
    modifier: Modifier = Modifier,
    frame: Int? = null,
    edgeOffsetX: Double = 0.0,
    edgeOffsetZ: Double = 0.0,
    noseRadius: Double = 0.0,
    toolPosition: ToolPosition = ToolPosition.Front,
    isG42: Boolean = true,
) {
    val sim = remember(passes, stockDiameter, length) {
        ToolpathSimulator.simulate(
            passes = passes,
            stockRadius = stockDiameter / 2.0,
            length = length.coerceAtLeast(1e-6),
        )
    }

    // Авто-viewport: если отскок поднимается выше радиуса заготовки,
    // расширяем область, чтобы он не обрезался по верхней границе.
    val viewportRadius = remember(sim) {
        (ToolpathSimulator.maxRadius(sim.moves).coerceAtLeast(sim.stockRadius) * 1.05)
            .coerceAtLeast(1e-6)
    }
    val viewportLength = remember(sim) {
        ToolpathSimulator.maxZ(sim.moves).coerceAtLeast(sim.length).coerceAtLeast(1e-6)
    }

    Canvas(modifier = modifier) {
        val pad = 12f
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        if (w <= 0f || h <= 0f || sim.length <= 0.0 || sim.stockRadius <= 0.0) return@Canvas

        val toScreen: (Double, Double) -> Offset = { z, xr ->
            Offset(
                pad + (z / viewportLength).toFloat() * w,
                pad + h - (xr / viewportRadius).toFloat() * h,
            )
        }

        // Слой 1 — статический toolpath: всегда, вся траектория.
        drawCamToolpath(
            sim = sim,
            toScreen = toScreen,
            moveAlpha = if (frame != null) STATIC_LAYER_ALPHA else 1f,
            moves = sim.moves,
            toolPosition = null,
            viewportRadius = viewportRadius,
            viewportLength = viewportLength,
            toolEdgeOffsetX = edgeOffsetX,
            toolEdgeOffsetZ = edgeOffsetZ,
            noseRadius = noseRadius,
            toolOrientation = toolPosition,
            isG42 = isG42,
        )

        // Слой 2 — след симуляции + маркер: только при frame != null.
        if (frame != null) {
            drawCamToolpath(
                sim = sim,
                toScreen = toScreen,
                drawStock = false,
                moveAlpha = 1f,
                moves = ToolpathSimulator.movesUpToFrame(sim.moves, frame),
                toolPosition = ToolpathSimulator.toolPositionAtFrame(sim.moves, frame),
                viewportRadius = viewportRadius,
                viewportLength = viewportLength,
                toolEdgeOffsetX = edgeOffsetX,
                toolEdgeOffsetZ = edgeOffsetZ,
                noseRadius = noseRadius,
                toolOrientation = toolPosition,
                isG42 = isG42,
            )
        }
    }
}
