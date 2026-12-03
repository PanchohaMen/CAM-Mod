package com.example.techcalc.cam.operations.outer_turning

import com.example.techcalc.Material
import com.example.techcalc.cam.core.*
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Модуль наружного точения.
 * Генерирует Pass-объекты для черновых и чистовых проходов.
 * Интегрируется с ForceCalc для расчёта компенсаций.
 */
class OuterTurningModule {

    /**
     * Сгенерировать проходы для черновой обработки (G71-подобная стратегия).
     */
    fun generateRoughingPasses(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        material: Material,
        maxDepth: Double,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()
        val startDia = workpiece.stockDiameter
        val endDia = workpiece.maxDia
        val length = workpiece.length

        // Трапецеидальное врезание
        passes.add(Pass(
            type = PassType.EntryRamp,
            point = Point(x = startDia / 2.0, z = length),
            feed = feedPerRev * 0.25,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "Врезание 25% подачи на 1-2мм",
        ))

        // Черновые проходы: от конца к патрону
        var currentZ = length
        var currentDia = startDia
        val stepZ = 3.0 // шаг по Z на каждый проход

        while (currentZ > 0.5) {
            val zTarget = maxOf(0.5, currentZ - stepZ)
            val diaTarget = endDia + 0.3 // припуск на чистовую

            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = diaTarget / 2.0, z = zTarget),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Черновой проход Z=$zTarget",
            ))

            currentZ = zTarget
        }

        // Трапецеидальный выход
        passes.add(Pass(
            type = PassType.ExitRamp,
            point = Point(x = endDia / 2.0 + 1.0, z = 0.0),
            feed = feedPerRev * 0.3,
            notes = "Выход 30% подачи за 1-2мм",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы для чистовой обработки с компенсацией отжима.
     * Ключевая фишка: конусная компенсация прогиба детали.
     */
    fun generateFinishingPasses(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        material: Material,
        feedPerRev: Double,
        cuttingSpeed: Double,
        forceReport: ForceReport? = null,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()
        val length = workpiece.length
        val maxDia = workpiece.maxDia

        // Рассчитываем компенсационный профиль
        val compProfile = calculateDeflectionCompensation(
            length = length,
            maxDia = maxDia,
            forceReport = forceReport,
            lOverD = workpiece.lOverD,
        )

        // Разбиваем на сегменты (8-12 для точности)
        val numSegments = when {
            workpiece.lOverD > 5.0 -> 12
            workpiece.lOverD > 3.0 -> 8
            else -> 4
        }

        val segmentLength = length / numSegments

        // Чистовой проход сегментами с компенсацией
        for (i in 0 until numSegments) {
            val zStart = length - i * segmentLength
            val zEnd = zStart - segmentLength
            val compensation = compProfile.getCompensation(zStart)

            passes.add(Pass(
                type = PassType.Linear,
                point = Point(
                    x = (maxDia / 2.0 - compensation), // компенсируем отжим
                    z = zEnd,
                ),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                taper = if (i < numSegments - 1) {
                    // Конусность сегмента для G90
                    Taper(
                        radiusDelta = compProfile.getCompensation(zEnd) - compensation,
                        direction = TaperDirection.External,
                    )
                } else null,
                notes = "Чистовой сегмент $i, компенсация ${"%.3f".format(compensation)}мм",
            ))
        }

        return passes
    }

    /**
     * Сгенерировать проходы для PrimeTurning.
     * κr = 25-30°, от патрона к торцу.
     */
    fun generatePrimeTurningPasses(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        material: Material,
        feedPerRev: Double,
        cuttingSpeed: Double,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()
        val length = workpiece.length
        val maxDia = workpiece.maxDia

        // Chip thinning: подача × (1/sin κr)
        val kappaR = tool.holder.seatAngle
        val compensatedFeed = feedPerRev / sin(Math.toRadians(kappaR))

        // От патрона к торцу
        passes.add(Pass(
            type = PassType.EntryRamp,
            point = Point(x = maxDia / 2.0, z = length),
            feed = compensatedFeed * 0.25,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "PrimeTurning врезание 25% подачи",
        ))

        // Основная линия
        passes.add(Pass(
            type = PassType.Linear,
            point = Point(x = maxDia / 2.0, z = 0.0),
            feed = compensatedFeed,
            spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
            notes = "PrimeTurning основная линия κr=$kappaR°",
        ))

        return passes
    }

    /**
     * Сгенерировать проходы для обработки уступов (лестница).
     */
    fun generateStepLadderPasses(
        workpiece: WorkpieceGeometry,
        tool: ToolAssembly,
        material: Material,
        feedPerRev: Double,
        cuttingSpeed: Double,
        steps: List<Step>,
    ): List<Pass> {
        val passes = mutableListOf<Pass>()

        // Обработка каждого уступа
        for (step in steps) {
            // Продольный проход с укорачиванием на fn
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = step.diameter / 2.0, z = step.length - feedPerRev),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Уступ Ø${step.diameter.toInt()}мм, укорочение на fn",
            ))

            // Вертикальный проход
            passes.add(Pass(
                type = PassType.Linear,
                point = Point(x = step.diameter / 2.0, z = step.prevLength ?: 0.0),
                feed = feedPerRev,
                spindle = SpindleParams(speed = cuttingSpeed, mode = SpindleMode.CSS),
                notes = "Вертикальный проход уступа",
            ))
        }

        return passes
    }

    /**
     * Рассчитать компенсационный профиль отжима.
     * δ(z) = Fr·z²(3L-z)/(6EI) — прогиб консоли.
     */
    private fun calculateDeflectionCompensation(
        length: Double,
        maxDia: Double,
        forceReport: ForceReport?,
        lOverD: Double,
    ): CompensationProfile {
        // Если есть ForceReport — используем реальную силу
        val radialForce = forceReport?.radialForce ?: 250.0 // дефолт

        // Жёсткость материала (Сталь ~210 ГПа)
        val E = 210000.0 // МПа
        // Момент инерции (упрощённо для вала)
        val I = Math.PI * Math.pow(maxDia / 4.0, 4.0) / 64.0

        return CompensationProfile { z ->
            // δ(z) = Fr·z²(3L-z)/(6EI)
            val zM = z / 1000.0 // мм → м
            val lM = length / 1000.0
            val deltaM = radialForce * zM * zM * (3.0 * lM - zM) / (6.0 * E * I)
            deltaM * 1000.0 // м → мм
        }
    }

    /**
     * Профиль компенсации отжима.
     */
    class CompensationProfile(
        private val compute: (z: Double) -> Double,
    ) {
        fun getCompensation(z: Double): Double = compute(z)
    }
}

/**
 * Отчёт от ForceCalc для CAM.
 */
data class ForceReport(
    val cuttingForce: Double,    // Fc, Н
    val radialForce: Double,     // Fr, Н
    val feedForce: Double,       // Ff, Н
    val powerKW: Double,         // кВт
    val torqueNm: Double,        // Н·м
)

/**
 * Уступ для обработки.
 */
data class Step(
    val diameter: Double,
    val length: Double,
    val prevLength: Double? = null,
)

// Kotlin math helpers
private fun sin(deg: Double): Double = Math.sin(Math.toRadians(deg))
