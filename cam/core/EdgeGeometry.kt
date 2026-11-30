package com.example.techcalc.cam.core

import kotlin.math.cos
import kotlin.math.sin

/**
 * Геометрия активной режущей кромки пластины.
 *
 * Пластина имеет несколько режущих кромок. Пользователь выбирает в карте
 * наладки, какой кромкой резец привязан к заготовке. Номер кромки НЕ
 * выводится в G-код (физическая перепривязка выполняется корректором на
 * стойке), но влияет на положение вершины — используется для симуляции и
 * визуальной подсказки.
 *
 * @param edgeNumber   выбранная кромка (1..usableEdges)
 * @param usableEdges  число режущих кромок у данной формы
 * @param cornerIndex  индекс кромки (0..usableEdges-1)
 * @param rotationDeg  угол поворота активной вершины от базового положения
 * @param noseOffsetX  смещение вершины по X (радиус), мм
 * @param noseOffsetZ  смещение вершины по Z, мм
 */
data class EdgeGeometry(
    val edgeNumber: Int,
    val usableEdges: Int,
    val cornerIndex: Int,
    val rotationDeg: Double,
    val noseOffsetX: Double,
    val noseOffsetZ: Double,
    val note: String,
)

/** Вершина шаблона формы (угол в плане) и число кромок. */
private fun InsertShape.apexAngleDeg(): Double = when (this) {
    is InsertShape.C -> 80.0
    is InsertShape.D -> 55.0
    is InsertShape.D80 -> 80.0
    is InsertShape.W -> 80.0
    is InsertShape.S -> 90.0
    is InsertShape.T -> 60.0
    is InsertShape.V -> 35.0
    is InsertShape.R -> 0.0
}

/** Число режущих кромок по форме пластины. */
fun InsertShape.usableEdgeCount(): Int = when (this) {
    is InsertShape.C -> 4
    is InsertShape.D -> 4
    is InsertShape.D80 -> 4
    is InsertShape.W -> 6
    is InsertShape.S -> 4
    is InsertShape.T -> 3
    is InsertShape.V -> 2
    is InsertShape.R -> 1
}

/**
 * Рассчитать положение активной кромки [edgeNumber] (1..10).
 * При выходе за число кромок номер зацикливается по модулю.
 *
 * Нумерация кромок по стандарту Fanuc (квадратная пластина C/D/S):
 *   Кромка 1 — правая наружная / main external (основная, T-code 3)
 *   Кромка 2 — внутренняя / parting (T-code 4)
 *   Кромка 3 — левая торцевая (T-code 0)
 *   Кромка 4 — за осью вращения / back tool (T-code 8)
 */
fun InsertSpec.edgeGeometry(edgeNumber: Int): EdgeGeometry {
    val usable = shape.usableEdgeCount()
    val n = edgeNumber.coerceIn(1, 10)
    // Старая формула: edge=1→cornerIndex=0, edge=2→1, edge=3→2, edge=4→3
    val cornerIndex = (n - 1 + usable) % usable
    val rotationDeg = if (usable <= 1) 0.0 else cornerIndex * (360.0 / usable)
    // Опорный радиус гнезда — половина посадочного размера пластины.
    val rSeat = (size / 2.0).coerceAtLeast(0.0)
    val rad = Math.toRadians(rotationDeg)
    val noseOffsetX = rSeat * (cos(rad) - 1.0)
    val noseOffsetZ = rSeat * sin(rad)
    val note = if (usable <= 1) {
        "Круглая кромка (поворот не влияет)"
    } else {
        "Кромка ${cornerIndex + 1} из $usable (поворот ${rotationDeg.round1()}°)"
    }
    return EdgeGeometry(
        edgeNumber = n,
        usableEdges = usable,
        cornerIndex = cornerIndex,
        rotationDeg = rotationDeg,
        noseOffsetX = noseOffsetX,
        noseOffsetZ = noseOffsetZ,
        note = note,
    )
}

private fun Double.round1(): String =
    String.format(java.util.Locale.US, "%.0f", this)

/** Геометрия кромки для root-модели пластины (без импорта адаптеров). */
fun com.example.techcalc.InsertPlate.edgeGeometryOf(edgeNumber: Int): EdgeGeometry {
    val spec = InsertSpec(
        isoCode = isoCode,
        shape = parsed.shape.toCamInsertShape(),
        size = parsed.edgeLength.takeIf { it > 0.0 } ?: 12.7,
        cornerRadius = parsed.noseRadius.takeIf { it > 0.0 } ?: 0.8,
    )
    return spec.edgeGeometry(edgeNumber)
}
