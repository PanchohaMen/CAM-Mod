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
    id = "${holder.isoCode} + ${insert.isoCode}",
    turretPosition = turretPosition,
    tCode = tCode,
    holder = holder.toHolderSpec(),
    insert = insert.toInsertSpec(),
    geometryOffset = geometryOffset,
    wearOffset = wearOffset,
    edgeNumber = edgeNumber.coerceIn(1, 10),
)

/**
 * Собрать инструмент для строки карты наладки.
 *
 * Приоритет: явная пара ISO строки → активная пара мастера → резервный инструмент.
 * Используется постпроцессором (T-код) и схемами (геометрия пластины).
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
): ToolAssembly {
    val holder = holderIso?.takeIf { it.isNotBlank() }
        ?.let { iso -> holders.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) } }
        ?: currentHolder
    val insert = insertIso?.takeIf { it.isNotBlank() }
        ?.let { iso -> inserts.firstOrNull { it.isoCode.equals(iso, ignoreCase = true) } }
        ?: currentInsert

    return if (holder != null && insert != null) {
        buildToolAssembly(
            holder = holder,
            insert = insert,
            turretPosition = turretPosition,
            geometryOffset = geometryOffset,
            wearOffset = wearOffset,
            edgeNumber = edgeNumber,
        )
    } else {
        fallbackToolAssembly(turretPosition, geometryOffset, wearOffset)
    }
}
