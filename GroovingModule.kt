package com.example.techcalc.cam.operations.grooving

import com.example.techcalc.cam.core.*

/**
 * Модуль канавок.
 * Multiple grooving, peck-dwell, plunge-ramping, finish profile.
 */
class GroovingModule {

    /**
     * Сгенерировать проходы для многопроходного врезания (G75-подобная стратегия).
     * Ваша идея: разбивка по Z/X с последующим подчистом.
     */
    fun generateMultipleGroovingPasses(
        grooveWidth: Double,
        grooveDepth: Double,
        grooveZStart: Double,
        grooveZEnd: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()
        val plateWidth = tool.insert.grooveWidthW ?: (tool.insert.size * 0.8) // ширина режущей части
        val cornerRadius = tool.insert.cornerRadius

        // Правило 60-80% перекрытия
        val overlap = plateWidth * 0.7
        val stepZ = grooveWidth - overlap

        // Черновые врезания
        var currentZ = grooveZStart
        var currentDepth = 0.0
        val maxDepthPerPass = grooveDepth * 0.3 // не более 30% за проход

        while (currentDepth < grooveDepth && currentZ <= grooveZEnd) {
            // Врезание на текущей глубине
            val depthStep = minOf(maxDepthPerPass, grooveDepth - currentDepth)
            currentDepth += depthStep

            passes.add(Pass(
                type = PassType.Plunge,
                point = Point(
                    x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                    z = currentZ,
                ),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Врезание глубина ${"%.2f".format(currentDepth)}мм, Z=$currentZ",
            ))

            // Peck-отвод для дробления стружки
            passes.add(Pass(
                type = PassType.Retract,
                point = Point(
                    x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                    z = currentZ + 0.1, // отвод 0.1мм
                ),
                feed = null, // G00
                notes = "Peck-отвод 0.1мм",
            ))

            // Срезание перемычки (повышенная подача)
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(
                    x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                    z = currentZ + stepZ,
                ),
                feed = feedPerRev * 1.4, // +40% на перемычке
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Срез перемычки +40% подачи",
            ))

            currentZ += stepZ
        }

        // Подчист стенок (радиальная глубина 0.5-1.0мм)
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(
                x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                z = grooveZStart,
            ),
            feed = feedPerRev * 0.5,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Подчист стенки",
        ))

        // Подчист дна
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(
                x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                z = grooveZEnd,
            ),
            feed = feedPerRev * 0.5,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Подчист дна",
        ))

        return passes
    }

    /**
     * Сгенерировать прох��ды для plunge-ramping (врезание под углом).
     */
    fun generatePlungeRampingPasses(
        grooveWidth: Double,
        grooveDepth: Double,
        grooveZStart: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Врезание под углом (ramping)
        passes.add(Pass(
            type = PassType.EntryRamp,
            point = Point(
                x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                z = grooveZStart,
            ),
            feed = feedPerRev * 0.5,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Plunge-ramping врезание под углом",
        ))

        // Продольное точение дна (отвод 0.1мм)
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(
                x = (tool.holder.maxDia?.minus(grooveDepth) ?: 50.0) / 2.0,
                z = grooveZStart + grooveWidth,
            ),
            feed = feedPerRev,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Боковое точение дна, отвод 0.1мм",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы для отрезки.
     */
    fun generatePartingPasses(
        workpieceDiameter: Double,
        workpieceLength: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Подвод
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = workpieceDiameter / 2.0 + 2.0, z = -5.0),
            notes = "Подвод к заготовке",
        ))

        // Врезание с пониженной подачей
        passes.add(Pass(
            type = PassType.EntryRamp,
            point = Point(x = workpieceDiameter / 2.0, z = 0.0),
            feed = feedPerRev * 0.3,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Врезание 30% подачи",
        ))

        // Основная линия отрезки
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = 0.0, z = 0.0),
            feed = feedPerRev,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Отрезка основная линия",
        ))

        // Снижение подачи за 2мм до центра (предотвращение удара)
        passes.add(Pass(
            type = PassType.ExitRamp,
            point = Point(x = 0.0, z = -0.5),
            feed = feedPerRev * 0.25,
            notes = "Снижение подачи за 2мм до центра",
        ))

        return passes
    }
}
