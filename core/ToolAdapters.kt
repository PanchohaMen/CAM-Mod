package com.example.techcalc.cam.core

import com.example.techcalc.InsertPlate
import com.example.techcalc.ToolCategory
import com.example.techcalc.ToolHolder
import com.example.techcalc.cam.ui.fallbackToolAssembly
import com.example.techcalc.InsertShape as RootInsertShape

/**
 * Мост root-моделей инструмента (ToolHolder / InsertPlate) в CAM-модель
 * (ToolAssembly / HolderSpec / InsertSpec).
 *
 * Нужен, чтобы CAM мог запускаться на реальных данных мастера, а не только
 * на тестовых сборках.
 */

/** Категория державки → тип CAM-державки. */
fun ToolCategory.toHolderType(): HolderType = when (this) {
    ToolCategory.TURNING_EXTERNAL,
    ToolCategory.PROFILE,
    ToolCategory.COPYING -> HolderType.ExternalTurning

    ToolCategory.BORING -> HolderType.Boring
    ToolCategory.GROOVING_EXTERNAL,
    ToolCategory.GROOVING_FACE -> HolderType.Grooving

    ToolCategory.CUTOFF -> HolderType.Parting
    ToolCategory.THREADING -> HolderType.Threading
}

/** Угол в плане по букве ISO 5608 (fallback, если leadAngleDeg не задан). */
fun leadAngleToKappa(code: Char): Double = when (code) {
    'A', 'C', 'F', 'G', 'N', 'Y' -> 90.0
    'B', 'K' -> 75.0
    'D', 'S' -> 45.0
    'E', 'T' -> 60.0
    'L' -> 95.0
    'P' -> 62.5
    'U' -> 93.0
    'V' -> 30.0
    else -> 90.0
}

/** Форма пластины root → CAM. */
fun RootInsertShape?.toCamInsertShape(): InsertShape = when (this?.code) {
    'C' -> InsertShape.C
    'D' -> InsertShape.D
    'R' -> InsertShape.R
    'S' -> InsertShape.S
    'T' -> InsertShape.T
    'V' -> InsertShape.V
    'W' -> InsertShape.W
    else -> InsertShape.C
}

/** Державка root → CAM. */
fun ToolHolder.toHolderSpec(): HolderSpec = HolderSpec(
    type = category.toHolderType(),
    description = isoCode,
    crossSection = CrossSection(
        width = parsed.shankWidth.takeIf { it > 0.0 } ?: 25.0,
        height = parsed.shankHeight.takeIf { it > 0.0 } ?: 25.0,
    ),
    gaugeLength = maxOverhang.takeIf { it > 0.0 }
        ?: parsed.shankHeight.takeIf { it > 0.0 }
        ?: 25.0,
    gaugeX = 0.0,
    seatAngle = parsed.leadAngleDeg.takeIf { it > 0.0 }
        ?: leadAngleToKappa(parsed.leadAngle),
    maxDia = maxBoreDiameter.takeIf { it > 0.0 },
    minBore = minBoreDiameter.takeIf { it > 0.0 },
)

/** Пластина root → CAM. */
fun InsertPlate.toInsertSpec(): InsertSpec = InsertSpec(
    isoCode = isoCode,
    shape = parsed.shape.toCamInsertShape(),
    size = parsed.edgeLength.takeIf { it > 0.0 } ?: 12.7,
    cornerRadius = parsed.noseRadius.takeIf { it > 0.0 } ?: 0.8,
    chipbreaker = null,
    grade = grade.takeIf { it.isNotBlank() },
    grooveWidthW = plateWidth.takeIf { it > 0.0 }
        ?: if (isGroovingInsert) (parsed.edgeLength * 0.8).takeIf { it > 0.0 } else null,
    grooveR1 = grooveR1.takeIf { it > 0.0 },
    grooveR2 = grooveR2.takeIf { it > 0.0 },
    grooveCdx = grooveCdx.takeIf { it > 0.0 },
    feedMax = feedMax.takeIf { it > 0.0 } ?: 0.0,
    apMin = apMin.takeIf { it > 0.0 } ?: 0.0,
    apMax = apMax.takeIf { it > 0.0 } ?: 0.0,
    feedMin = feedMin.takeIf { it > 0.0 } ?: 0.0,
    vcMin = speedMin.takeIf { it > 0.0 } ?: 0.0,
    vcMax = speedMax.takeIf { it > 0.0 } ?: 0.0,
)

/** Собрать CAM-инструмент из державки и пластины. */
fun buildToolAssembly(
    holder: ToolHolder,
    insert: InsertPlate,
    turretPosition: Int = 1,
    tCode: String? = null,
    geometryOffset: Int? = null,
    wearOffset: Int? = null,
    edgeNumber: Int = 1,
): ToolAssembly = ToolAssembly(
    id = "T$turretPosition",
    turretPosition = turretPosition,
    tCode = tCode,
    holder = holder.toHolderSpec(),
    insert = insert.toInsertSpec(),
    geometryOffset = geometryOffset,
    wearOffset = wearOffset,
    edgeNumber = edgeNumber.coerceIn(1, 10),
)

/** Результат разрешения инструмента для строки карты наладки. */
sealed interface ResolveResult {
    data class Found(val assembly: ToolAssembly) : ResolveResult
    data class NotFound(val reason: String, val fallback: ToolAssembly) : ResolveResult
}

/**
 * Собрать инструмент для строки карты наладки.
 *
 * Приоритет: явная пара ISO строки → активная пара мастера. Резервный инструмент
 * больше НЕ подставляется молча: если инструмент не найден, возвращается
 * [ResolveResult.NotFound] с причиной — вызывающий код обязан показать ошибку.
 */
fun resolveToolAssembly(
    holders: List<ToolHolder>,
    inserts: List<InsertPlate>,
    currentHolder: ToolHolder?,
    currentInsert: InsertPlate?,
    holderIso: String?,
    insertIso: String?,
    turretPosition: Int,
    geometryOffset: Int,
    wearOffset: Int,
    edgeNumber: Int = 1,
): ResolveResult {
    val explicitHolder = holderIso?.takeIf { it.isNotBlank() }
    val explicitInsert = insertIso?.takeIf { it.isNotBlank() }

    val holder = explicitHolder?.let { iso ->
        holders.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }
    }
    val insert = explicitInsert?.let { iso ->
        inserts.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) }
    }

    // Явно заданная, но удалённая из каталога позиция — ошибка, а не fallback.
    if (explicitHolder != null && holder == null) {
        return ResolveResult.NotFound(
            reason = "Державка $explicitHolder не найдена в каталоге",
            fallback = fallbackToolAssembly(turretPosition, geometryOffset, wearOffset),
        )
    }
    if (explicitInsert != null && insert == null) {
        return ResolveResult.NotFound(
            reason = "Пластина $explicitInsert не найдена в каталоге",
            fallback = fallbackToolAssembly(turretPosition, geometryOffset, wearOffset),
        )
    }

    val effectiveHolder = holder ?: currentHolder
    val effectiveInsert = insert ?: currentInsert
    if (effectiveHolder == null || effectiveInsert == null) {
        val missing = buildList {
            if (effectiveHolder == null) add("державка")
            if (effectiveInsert == null) add("пластина")
        }.joinToString(" и ")
        return ResolveResult.NotFound(
            reason = "Для позиции T$turretPosition не задана $missing",
            fallback = fallbackToolAssembly(turretPosition, geometryOffset, wearOffset),
        )
    }

    return ResolveResult.Found(
        buildToolAssembly(
            holder = effectiveHolder,
            insert = effectiveInsert,
            turretPosition = turretPosition,
            geometryOffset = geometryOffset,
            wearOffset = wearOffset,
            edgeNumber = edgeNumber,
        )
    )
}
