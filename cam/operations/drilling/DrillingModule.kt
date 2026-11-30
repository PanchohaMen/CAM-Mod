package com.example.techcalc.cam.operations.drilling

import com.example.techcalc.cam.core.*

/**
 * Модуль сверления.
 * Peck (G83), face drilling (G74), deep drill with HPC.
 */
class DrillingModule {

    /**
     * Сгенерировать проходы для сверления с peck (G83-подобная стратегия).
     */
    fun generatePeckDrillingPasses(
        boreDiameter: Double,
        boreDepth: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Подвод к центру
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = 0.0, z = -2.0),
            notes = "Подвод к центру отверстия",
        ))

        // Центровка
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = 0.0, z = 0.0),
            feed = feedPerRev * 0.3,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
            notes = "Центровка",
        ))

        // Peck-цикл: глубина peck = 3-5 × диаметр инструмента
        val peckDepth = minOf(boreDepth / 10.0, boreDiameter * 5.0)

        var currentDepth = 0.0
        while (currentDepth < boreDepth) {
            val depthStep = minOf(peckDepth, boreDepth - currentDepth)
            currentDepth += depthStep

            // Врезание
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = 0.0, z = -currentDepth),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
                notes = "Peck глубина ${"%.1f".format(currentDepth)}мм",
            ))

            // Полный отвод для эвакуации стружки
            passes.add(Pass(
                type = PassType.Retract,
                point = Point(x = 0.0, z = -2.0),
                feed = null,
                notes = "Peck отвод для стружки",
            ))
        }

        return passes
    }

    /**
     * Сгенерировать проходы для торцевого сверления (G74-подобная стратегия).
     */
    fun generateFaceDrillingPasses(
        boreDiameter: Double,
        boreDepth: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Подвод
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = boreDiameter / 2.0 + 2.0, z = -2.0),
            notes = "Подвод к отверстию",
        ))

        // Peck по оси Z (торцевое сверление)
        var currentX = boreDiameter / 2.0
        while (currentX > 0.0) {
            val depthStep = minOf(boreDepth / 10.0, boreDiameter * 0.1)

            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = currentX, z = -boreDepth),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
                notes = "Торцевое сверление X=${"%.1f".format(currentX)}",
            ))

            // Отвод
            passes.add(Pass(
                type = PassType.Retract,
                point = Point(x = currentX, z = -2.0),
                feed = null,
            ))

            currentX -= boreDiameter * 0.1
        }

        return passes
    }

    /**
     * Сгенерировать проходы для глубокого сверления с HPC.
     */
    fun generateDeepDrillHPCPasses(
        boreDiameter: Double,
        boreDepth: Double,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Включение HPC
        passes.add(Pass(
            type = PassType.CoolantOn,
            point = Point(x = 0.0, z = 0.0),
            coolant = listOf(CoolantGroup.ThroughCoolant),
            notes = "Включение СОЖ через центр",
        ))

        // Подвод
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(x = 0.0, z = -2.0),
            notes = "Подвод к центру",
        ))

        // Сверление без peck (HPC сам вымывает стружку)
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = 0.0, z = -boreDepth),
            feed = feedPerRev,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
            coolant = listOf(CoolantGroup.ThroughCoolant),
            notes = "Глубокое сверление с HPC",
        ))

        // Выключение HPC
        passes.add(Pass(
            type = PassType.CoolantOff,
            point = Point(x = 0.0, z = -boreDepth),
            notes = "Выключение СОЖ",
        ))

        return passes
    }
}
