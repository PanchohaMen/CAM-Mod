package com.example.techcalc.cam.core

/** Порядок осей для подъезда/отвода. Торцевание — Z_THEN_X; продольное — X_THEN_Z. */
enum class AxisOrder { Z_THEN_X, X_THEN_Z }

/**
 * Построитель нейтральных проходов подъезда и отвода (одноосевые движения).
 *
 * Вынесен в отдельный переиспользуемый объект: схемы разных операций
 * выбирают порядок осей ([AxisOrder]) в зависимости от геометрии.
 *
 *   • Торцевание: Z_THEN_X — сначала отойти по Z к воздуху (стартовый X
 *     может быть у центра в теле материала), затем X над заготовкой.
 *   • Продольное: X_THEN_Z — сначала выйти по X за наибольший диаметр
 *     (в необработанной зоне у патрона заготовка толще), затем по Z.
 *
 * Инвариант: операция заканчивается вне габарита заготовки по X и выше торца по Z.
 */
object ApproachRetract {

    /**
     * Подъезд. [start] — реальная стартовая позиция (из [com.example.techcalc.cam.CamContext.startPoint]);
     * null — считаем, что уже в безопасной точке (подъезд — no-op).
     */
    fun approach(start: Point?, safeX: Double, safeZ: Double, order: AxisOrder): List<Pass> {
        val sx = start?.x ?: safeX
        val sz = start?.z ?: safeZ
        return when (order) {
            AxisOrder.Z_THEN_X -> listOf(
                Pass(PassType.Rapid, Point(sx, safeZ), axis = AxisMask.Z_ONLY),
                Pass(PassType.Rapid, Point(safeX, safeZ), axis = AxisMask.X_ONLY),
            )
            AxisOrder.X_THEN_Z -> listOf(
                Pass(PassType.Rapid, Point(safeX, sz), axis = AxisMask.X_ONLY),
                Pass(PassType.Rapid, Point(safeX, safeZ), axis = AxisMask.Z_ONLY),
            )
        }
    }

    /** Отвод. [awayRadius] — целевой радиус по X (вне габарита), [safeZ] — плоскость отвода. */
    fun retract(
        fromX: Double,
        fromZ: Double,
        awayRadius: Double,
        safeZ: Double,
        order: AxisOrder,
    ): List<Pass> = when (order) {
        AxisOrder.Z_THEN_X -> listOf(
            Pass(PassType.Rapid, Point(fromX, safeZ), axis = AxisMask.Z_ONLY),
            Pass(PassType.Rapid, Point(awayRadius, safeZ), axis = AxisMask.X_ONLY),
        )
        AxisOrder.X_THEN_Z -> listOf(
            Pass(PassType.Rapid, Point(awayRadius, fromZ), axis = AxisMask.X_ONLY),
            Pass(PassType.Rapid, Point(awayRadius, safeZ), axis = AxisMask.Z_ONLY),
        )
    }
}
