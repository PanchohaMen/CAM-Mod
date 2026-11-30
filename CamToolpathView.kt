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
 * @param frame если задан — рисуется траектория только до этого кадра
 *   включительно (покадровая симуляция) плюс маркер резца.
 * @param edgeOffsetX/edgeOffsetZ смещение вершины для активной кромки (мм).
 * @param noseRadius радиус при вершине rε (мм) — рисуется окружность касания.
 * @param toolPosition позиция инструмента (Front/Back) — определяет
 *   ориентацию маркера и зеркальное отражение.
 * @param isG42 true если включена коррекция G42.
 */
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

    Canvas(modifier = modifier) {
        val pad = 12f
        val w = size.width - 2 * pad
        val h = size.height - 2 * pad
        if (w <= 0f || h <= 0f || sim.length <= 0.0 || sim.stockRadius <= 0.0) return@Canvas

        val moves = if (frame != null) ToolpathSimulator.movesUpToFrame(sim.moves, frame) else sim.moves
        val toolPos = if (frame != null) ToolpathSimulator.toolPositionAtFrame(sim.moves, frame) else null

        drawCamToolpath(
            sim = sim,
            toScreen = { z, xr ->
                Offset(
                    pad + (z / sim.length).toFloat() * w,
                    pad + h - (xr / sim.stockRadius).toFloat() * h,
                )
            },
            moves = moves,
            toolPosition = toolPos,
            toolEdgeOffsetX = edgeOffsetX,
            toolEdgeOffsetZ = edgeOffsetZ,
            noseRadius = noseRadius,
            toolOrientation = toolPosition,
            isG42 = isG42,
        )
    }
}
