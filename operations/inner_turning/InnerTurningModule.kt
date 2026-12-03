package com.example.techcalc.cam.operations.inner_turning

import com.example.techcalc.cam.core.*

/**
 * Модуль растачивания.
 * Inside-out, anti-bell-mouth, feed-forward компенсация отжима.
 */
class InnerTurningModule {

    /**
     * Сгенерировать проходы для растачивания (inside-out от дна наружу).
     */
    fun generateInsideOutPasses(
        boreDiameter: Double,
        boreLength: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Подвод к отверстию
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = boreDiameter / 2.0 + 2.0, z = -5.0),
            notes = "Подвод к отверстию",
        ))

        // Inside-out: от дна наружу
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = boreDiameter / 2.0, z = boreLength),
            feed = feedPerRev,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Inside-out растачивание от дна наружу",
        ))

        // Отвод
        passes.add(Pass(
            type = PassType.Retract,
            point = Point(x = boreDiameter / 2.0 + 2.0, z = boreLength + 2.0),
            feed = null,
            notes = "Отвод после растачивания",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы с anti-bell-mouth компенсацией.
     * Припуск вдоль оси растёт к открытому концу — компенсация растущего прогиба.
     */
    fun generateAntiBellMouthPasses(
        boreDiameter: Double,
        boreLength: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
        deflectionProfile: Map<Double, Double>, // z → прогиб в мкм
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Разбиваем на сегменты
        val numSegments = 8
        val segmentLength = boreLength / numSegments

        // Черновой проход
        for (i in 0 until numSegments) {
            val zStart = i * segmentLength
            val zEnd = (i + 1) * segmentLength
            val midZ = (zStart + zEnd) / 2.0

            // Прогиб в середине сегмента
            val deflection = deflectionProfile[midZ] ?: 0.0

            // Припуск растёт к открытому концу
            val extraStock = deflection / 1000.0 // мкм → мм

            passes.add(Pass(
                type = PassType.Linear,
                point = Point(
                    x = (boreDiameter / 2.0 + extraStock),
                    z = zEnd,
                ),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Anti-bell-mouth черный сегмент $i, прогиб ${"%.1f".format(deflection)}мкм",
            ))
        }

        // Чистовой проход с feed-forward компенсацией
        for (i in 0 until numSegments) {
            val zStart = i * segmentLength
            val zEnd = (i + 1) * segmentLength
            val midZ = (zStart + zEnd) / 2.0

            // Feed-forward: уменьшаем диаметр на прогнозируемый прогиб
            val deflection = deflectionProfile[midZ] ?: 0.0
            val correction = deflection / 1000.0 // мкм → мм

            passes.add(Pass(
                type = PassType.Linear,
                point = Point(
                    x = boreDiameter / 2.0 - correction, // компенсируем прогиб
                    z = zEnd,
                ),
                feed = feedPerRev * 0.5,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Anti-bell-mouth чистовой $i, компенсация ${"%.3f".format(correction)}мм",
            ))
        }

        return passes
    }

    /**
     * Сгенерировать проходы с модифицированным flank infeed.
     * Врезание с наклоном кромки 3-5° — спиральная стружка идёт к выходу.
     */
    fun generateModifiedFlankInfeedPasses(
        boreDiameter: Double,
        boreDepth: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Врезание с наклоном 3-5°
        val flankAngle = 3.0 // градусы

        passes.add(Pass(
            type = PassType.EntryRamp,
            point = Point(
                x = boreDiameter / 2.0,
                z = boreDepth,
            ),
            feed = feedPerRev * 0.5,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Modified flank infeed, угол ${"%.1f".format(flankAngle)}°",
        ))

        // Продольное растачивание
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(
                x = boreDiameter / 2.0,
                z = 0.0,
            ),
            feed = feedPerRev,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Растачивание после flank infeed",
        ))

        return passes
    }
}
