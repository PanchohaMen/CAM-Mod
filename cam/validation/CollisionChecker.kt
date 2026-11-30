package com.example.techcalc.cam.validation

import com.example.techcalc.Severity
import com.example.techcalc.cam.CamContext
import com.example.techcalc.cam.core.AxisMask
import com.example.techcalc.cam.core.Pass
import com.example.techcalc.cam.core.PassType

/**
 * Предупреждение о возможной аварии/зарезе.
 */
data class CollisionWarning(
    val severity: Severity,
    val message: String,
)

/**
 * Проверка столкновений и зарезов по геометрии инструмента и заготовки.
 *
 * Не заменяет полноценную симуляцию, но ловит грубые и самые опасные
 * случаи:
 *   • быстрый ход (G00) внутри материала;
 *   • радиус дуги меньше радиуса пластины (подрез/зарез);
 *   • недостаточный вылет державки для глубины резания;
 *   • державка не рассчитана на диаметр заготовки.
 */
object CollisionChecker {

    fun check(passes: List<Pass>, ctx: CamContext): List<CollisionWarning> {
        val warnings = mutableListOf<CollisionWarning>()
        val stockR = ctx.workpiece.outerDiameter / 2.0
        val length = ctx.workpiece.length
        val insert = ctx.toolAssembly?.insert
        val holder = ctx.toolAssembly?.holder

        // 1. Быстрое перемещение внутрь материала.
        for (p in passes) {
            if (p.type !is PassType.Rapid) continue
            // Одноосевые ходы (подъезд/отвод) не двигают X и Z одновременно:
            // замаскированная координата — не позиция врезания.
            if (p.axis != AxisMask.BOTH) continue
            val insideX = p.point.x < stockR - 1e-6
            val insideZ = p.point.z > 1e-6 && p.point.z < length - 1e-6
            if (insideX && insideZ) {
                warnings.add(
                    CollisionWarning(
                        Severity.DANGER,
                        "G00 в материал: X=${p.point.x} Z=${p.point.z} внутри заготовки Ø${ctx.workpiece.outerDiameter}. " +
                                "Переведите ход в G01 или смените стратегию."
                    )
                )
            }
        }

        // 2. Радиус пластины больше радиуса обрабатываемой дуги — зарез.
        if (insert != null)
            for (p in passes) {
                val arc = p.arc ?: continue
                if (arc.radius < insert.cornerRadius - 1e-9) {
                    warnings.add(
                        CollisionWarning(
                            Severity.DANGER,
                            "Дуга R=${arc.radius} меньше радиуса пластины rε=${insert.cornerRadius}: " +
                                    "пластина не впишется в радиус — зарез."
                        )
                    )
                }
            }

        // 3. Вылет державки и максимальный диаметр.
        if (holder != null) {
            val maxRadialDepth = passes
                .filter { it.type is PassType.Linear || it.type is PassType.Plunge }
                .maxOfOrNull { stockR - it.point.x }
                ?: 0.0

            if (holder.gaugeLength < maxRadialDepth + 2.0) {
                warnings.add(
                    CollisionWarning(
                        Severity.WARNING,
                        "Вылет державки ${holder.gaugeLength} мм может не хватить: " +
                                "глубина резания ${maxRadialDepth} мм + запас 2 мм. " +
                                "Проверьте крепление инструмента."
                    )
                )
            }

            val maxDia = holder.maxDia
            if (maxDia != null && maxDia < ctx.workpiece.outerDiameter) {
                warnings.add(
                    CollisionWarning(
                        Severity.DANGER,
                        "Державка рассчитана на Ø$maxDia, а заготовка Ø${ctx.workpiece.outerDiameter}."
                    )
                )
            }
        }

        return warnings
    }
}
