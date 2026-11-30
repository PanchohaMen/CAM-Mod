package com.example.techcalc.cam.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Математическая модель геометрии токарного резца.
 *
 * Разделяет два понятия:
 * 1. Теоретическая вершина (T) — точка пересечения режущих кромок.
 *    Именно она программируется в G-коде.
 * 2. Реальный радиус при вершине (rε) — скругжение, учитываемое G41/G42.
 *
 * Нумерация кромок по стандарту Fanuc (квадратная пластина C/D/S):
 *   Кромка 1 — правая наружная / main external (основная, T-code 3)
 *   Кромка 2 — внутренняя / parting (T-code 4)
 *   Кромка 3 — левая торцевая (T-code 0)
 *   Кромка 4 — за осью вращения / back tool (T-code 8)
 *
 * При переключении Front ↔ Back ось Z зеркально отражается,
 * так как для back tool резец подходит с противоположной стороны.
 */
object ToolGeometryHelper {

    /**
     * Результат расчёта смещения режущей кромки от центра пластины.
     * @param tipOffsetX смещение теоретической вершины по X (радиус), мм
     * @param tipOffsetZ смещение теоретической вершины по Z, мм
     * @param noseRadius радиус при вершине rε, мм
     * @param activeEdge номер активной кромки (0 = осевой, 1..4 = Fanuc)
     * @param isBack true для заднего инструмента (back tool)
     */
    data class TipOffset(
        val tipOffsetX: Double,
        val tipOffsetZ: Double,
        val noseRadius: Double,
        val activeEdge: Int,
        val isBack: Boolean,
    )

    /**
     * Рассчитать смещение теоретической вершины от центра пластины.
     *
     * Для многокроечной пластины с n кромками:
     *   R = s / (2 · sin(π/n))  — описанная окружность
     *   θi = θ₀ + 2π·i/n        — угол i-й вершины
     *   TX = R · cos(θi)        — смещение по X (радиус)
     *   TZ = R · sin(θi)        — смещение по Z
     *
     * @param shape форма пластины
     * @param size размер стороны (мм), например 12.7 для CNMG
     * @param noseRadius rε — радиус при вершине (мм), например 0.8
     * @param activeEdge номер кромки (1..4 для квадратной, 0 = осевой)
     * @param isBack true для back tool (зеркальное отражение по Z)
     * @return TipOffset со смещениями от центра пластины до теоретической вершины
     */
    fun calculateTipOffset(
        shape: InsertShape,
        size: Double,
        noseRadius: Double,
        activeEdge: Int,
        isBack: Boolean,
    ): TipOffset {
        val usable = shape.usableEdgeCount()
        val n = if (activeEdge == 0 || shape is InsertShape.R) 1 else usable

        // Для круглой пластины — центр вершины совпадает с центром пластины
        if (n <= 1) {
            return TipOffset(0.0, 0.0, noseRadius, activeEdge, isBack)
        }

        // Индекс кромки (0-based) — новая формула Fanuc: edge=1→3, edge=2→0, edge=3→1, edge=4→2
        val cornerIndex = (activeEdge - 2 + n) % n

        // Описанная окружность: R = s / (2 · sin(π/n))
        val R = size / (2.0 * sin(Math.PI / n))

        // Начальный угол ориентации пластины (вид сверху, со стороны револьвера)
        // Квадрат (C/D/S): θ₀ = 0° (edge=1 → cornerIndex=3 → θ = 0°)
        // Треугольник (T): θ₀ = 0° (edge=1 → cornerIndex=2 → θ = 240°)
        // Шестиугольник (W): θ₀ = 30° (плоская сторона снизу)
        val theta0 = when (shape) {
            is InsertShape.W -> Math.PI / 6.0  // 30°
            else -> 0.0                        // 0°
        }

        // Угол конкретной вершины
        val theta = theta0 + 2.0 * Math.PI * cornerIndex / n

        // Смещение вершины от центра пластины
        var tx = R * cos(theta)
        var tz = R * sin(theta)

        // Для back tool — зеркальное отражение по Z
        if (isBack) {
            tz = -tz
        }

        return TipOffset(tx, tz, noseRadius, activeEdge, isBack)
    }

    /**
     * Рассчитать вектор смещения центра инструмента от теоретической вершины
     * при включённой коррекции G41/G42.
     *
     * При G42 (правая коррекция, наружная обточка):
     *   Вектор смещения перпендикулярен контуру, направлен ВПРАВО
     *   от направления движения резца.
     *
     * При G41 (левая коррекция, расточка):
     *   Вектор смещения перпендикулярен контуру, направлен ВЛЕВО.
     *
     * @param rε радиус при вершине
     * @param normalX нормаль к контуру по X (радиус)
     * @param normalZ нормаль к контуру по Z
     * @param isG42 true для G42, false для G41
     * @return пара (offsetX, offsetZ) — смещение центра инструмента
     */
    fun calculateCompensationOffset(
        rEpsilon: Double,
        normalX: Double,
        normalZ: Double,
        isG42: Boolean,
    ): Pair<Double, Double> {
        val sign = if (isG42) 1.0 else -1.0
        return Pair(sign * rEpsilon * normalX, sign * rEpsilon * normalZ)
    }

    /**
     * Определить Fanuc T-code по номеру кромки и позиции инструмента.
     *
     * Для квадратной пластины (C/D/S):
     *   Кромка 1 (правая наружная)  → T-code 3 (правый наружный) ★
     *   Кромка 2 (внутренняя)       → T-code 4 (левый внутренний)
     *   Кромка 3 (левая торцевая)   → T-code 0 (левый торцевой)
     *   Кромка 4 (за осью)          → T-code 8 (задний правый)
     *
     * Для back tool — инвертированная нумерация кромок,
     * но T-code остаются теми же (физический инструмент не меняется).
     *
     * @param edgeNumber номер кромки (1..4)
     * @param isBack true для back tool
     * @return T-code 0-9 по стандарту Fanuc
     */
    fun fanucTCodeFromEdge(edgeNumber: Int, isBack: Boolean): Int {
        // T-code привязаны к физическому положению кромки на пластине:
        // 1 (правая наружная) → T3, 2 (внутренняя) → T4,
        // 3 (левая торцевая) → T0, 4 (за осью) → T8
        return when (edgeNumber) {
            1 -> if (isBack) 4 else 3
            2 -> if (isBack) 3 else 4
            3 -> 0
            4 -> 8
            else -> 3
        }
    }

    /**
     * Рассчитать реальный контур касания металла.
     * Теоретическая вершина T движется по запрограммированному контуру.
     * Режущая кромка (окружность rε) касается металла в точке,
     * смещённой на rε по нормали к контуру.
     *
     * @param tipX координата теоретической вершины X (радиус)
     * @param tipZ координата теоретической вершины Z
     * @param rε радиус при вершине
     * @param contourNormalX нормаль к контуру по X
     * @param contourNormalZ нормаль к контуру по Z
     * @return пара (contactX, contactZ) — реальная точка касания
     */
    fun calculateMetalContactPoint(
        tipX: Double,
        tipZ: Double,
        rEpsilon: Double,
        contourNormalX: Double,
        contourNormalZ: Double,
    ): Pair<Double, Double> {
        return Pair(tipX + rEpsilon * contourNormalX, tipZ + rEpsilon * contourNormalZ)
    }

    /**
     * Проверить, является ли T-code задним инструментом (back tool).
     * Fanuc T-code 8,9 — задний токарный резец.
     */
    fun isBackToolTCode(tCode: Int): Boolean = tCode in 8..9

    /**
     * Получить список кромок, доступных для выбранной позиции.
     * Для axial (осевой) — всегда кромка 0.
     * Для front/back — кромки 1..n.
     */
    fun availableEdges(shape: InsertShape, toolPosition: ToolPosition): List<Int> {
        return when (toolPosition) {
            ToolPosition.Axial -> listOf(0)
            ToolPosition.Front, ToolPosition.Back -> {
                val n = shape.usableEdgeCount()
                (1..n).toList()
            }
        }
    }

    /**
     * Преобразовать координаты для back tool: зеркальное отражение по Z.
     * При симуляции back tool резец подходит с противоположной стороны,
     * поэтому все Z-координаты инвертируются относительно начала заготовки.
     */
    fun mirrorZForBackTool(z: Double, stockLength: Double): Double {
        return stockLength - z
    }
}
