package com.example.techcalc.cam.core

/** Тип отверстия (упрощённо под сверлильные циклы). */
enum class HoleKind { SIMPLE, COUNTERBORE, COUNTERSINK, STEPPED, THREADED }

/**
 * Нейтральное описание отверстия для CAM-сверления.
 *
 * Координаты в системе CAM: [x] — диаметр центра отверстия, [z] — координата
 * торца (плоскость входа инструмента). Радиус считается потребителем
 * (`x / 2.0`), как и для остальных проходов.
 */
data class HoleSpec(
    val id: Long = 0L,
    val diameter: Double,
    val x: Double = 0.0,
    val z: Double = 0.0,
    val depth: Double = 0.0,
    val isThrough: Boolean = false,
    val kind: HoleKind = HoleKind.SIMPLE,
    val chamfer: Double = 0.0,
    val counterboreDiameter: Double = 0.0,
    val counterboreDepth: Double = 0.0,
    val countersinkAngle: Double = 90.0,
    val threadPitch: Double = 0.0,
    val threadDepth: Double = 0.0,
)
