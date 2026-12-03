package com.example.techcalc.cam.operations.threading

import com.example.techcalc.cam.core.*

/**
 * Модуль резьбы.
 * G76, G92, G32-макросы, шнеки, многозаходная резьба.
 */
class ThreadingModule {

    /**
     * Сгенерировать проходы для нарезания резьбы (G76-подобная стратегия).
     * Модифицированное фланговое врезание: угол 3-5° меньше профиля.
     */
    fun generateThreadingPasses(
        threadMajorDia: Double,
        threadMinorDia: Double,
        threadPitch: Double,
        threadLength: Double,
        threadAngle: Double,
        multiStart: Int = 1,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Шаг резьбы = подача
        val pitch = if (multiStart > 1) threadPitch * multiStart else threadPitch

        // Подвод к резьбе
        passes.add(Pass(
            type = PassType.Rapid,
            point = Point(
                x = threadMajorDia / 2.0 + 2.0,
                z = threadLength + 5.0,
            ),
            notes = "Подвод к резьбе",
        ))

        // Расчёт глубины на каждый проход (по формуле G76: Δd·√n)
        val totalDepth = (threadMajorDia - threadMinorDia) / 2.0
        val numPasses = calculateNumPasses(totalDepth, threadPitch)

        // Переменное фланговое врезание (P2 в G76)
        for (n in 1..numPasses) {
            // Глубина n-го прохода
            val depth = totalDepth * (1.0 - Math.sqrt((n - 1).toDouble()) / Math.sqrt(numPasses.toDouble()))
            val currentDia = threadMajorDia - 2.0 * (totalDepth - depth)

            // Синхронизация шпиндель-подача
            passes.add(Pass(
                type = PassType.ThreadSync,
                point = Point(x = currentDia / 2.0, z = threadLength),
                feed = pitch,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
                notes = "Резьба проход $n/$numPasses, глубина ${"%.3f".format(depth)}мм, шаг=$threadPitch",
            ))

            // Возврат
            passes.add(Pass(
                type = PassType.Retract,
                point = Point(
                    x = threadMajorDia / 2.0 + 2.0,
                    z = threadLength + 2.0,
                ),
                feed = null,
                notes = "Возврат после резьбового прохода",
            ))
        }

        // Spring pass (чистовой без съёма)
        passes.add(Pass(
            type = PassType.ThreadSync,
            point = Point(x = threadMinorDia / 2.0, z = threadLength),
            feed = pitch,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
            notes = "Spring pass — выбор упругого отжима",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы для шнека (G32-подобная стратегия).
     * Винтовая поверхность: Z меняется синхронно с X.
     */
    fun generateWormPasses(
        wormMajorDia: Double,
        wormPitch: Double,
        wormLength: Double,
        wormProfile: List<Point>, // профиль лопатки в XZ
        leadAngle: Double,
        multiStart: Int = 1,
        tool: ToolAssembly,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Для шнека: угол цикла = угол зацепления (14.5° или 20°), не 60°!
        val threadAngle = leadAngle

        // Черновые проходы: лестница по X
        val numRadialPasses = 6 // минимум 6 радиальных врезаний
        val totalDepth = (wormMajorDia - (wormMajorDia - wormPitch * 2)) / 2.0

        for (n in 1..numRadialPasses) {
            val depth = totalDepth * n / numRadialPasses
            val currentDia = wormMajorDia - 2.0 * depth

            // Проход вдоль лопатки (G32-подобный)
            passes.add(Pass(
                type = PassType.ThreadSync,
                point = Point(x = currentDia / 2.0, z = wormLength),
                feed = wormPitch * multiStart,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
                notes = "Шнек черновой проход $n/$numRadialPasses, диам. ${"%.2f".format(currentDia)}",
            ))

            // Возврат
            passes.add(Pass(
                type = PassType.Retract,
                point = Point(x = wormMajorDia / 2.0 + 2.0, z = wormLength + 5.0),
                feed = null,
                notes = "Возврат шнек",
            ))
        }

        // Чистовой профильный проход
        passes.add(Pass(
            type = PassType.ThreadSync,
            point = Point(x = (wormMajorDia - wormPitch * 2) / 2.0, z = wormLength),
            feed = wormPitch * multiStart,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
            notes = "Шнек чистовой профильный проход",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы для многозаходной резьбы.
     * Каждый заход — отдельная резьба со смещением Z на осевой шаг.
     */
    fun generateMultiStartThreadingPasses(
        threadMajorDia: Double,
        threadPitch: Double,
        threadLength: Double,
        numStarts: Int,
        tool: ToolAssembly,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        for (start in 0 until numStarts) {
            // Смещение по Z на осевой шаг
            val zOffset = start * threadPitch

            passes.add(Pass(
                type = PassType.ThreadSync,
                point = Point(x = threadMajorDia / 2.0, z = threadLength + zOffset),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.RPM),
                notes = "Многозаходная резьба заход $start/$numStarts, смещение Z=$zOffset",
            ))
        }

        return passes
    }

    /**
     * Рассчитать количество проходов для резьбы.
     * Приблизительная формула: numPasses ≈ 1.2 × depth / pitch + 2
     */
    private fun calculateNumPasses(depth: Double, pitch: Double): Int {
        return maxOf(4, (1.2 * depth / pitch + 2).toInt())
    }
}
