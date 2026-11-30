package com.example.techcalc.cam.ui

import com.example.techcalc.cam.core.CrossSection
import com.example.techcalc.cam.core.HolderSpec
import com.example.techcalc.cam.core.HolderType
import com.example.techcalc.cam.core.InsertShape
import com.example.techcalc.cam.core.InsertSpec
import com.example.techcalc.cam.core.ToolAssembly

/**
 * Резервный инструмент для генерации УП, когда в мастере не выбран
 * державка/пластина. Позволяет получить корректный G-код (с T-кодом из
 * карты наладки) для проверки на станке.
 */
fun fallbackToolAssembly(
    turretPosition: Int = 1,
    geometryOffset: Int = 1,
    wearOffset: Int = 11,
): ToolAssembly = ToolAssembly(
    id = "FALLBACK_T$turretPosition",
    turretPosition = turretPosition,
    holder = HolderSpec(
        type = HolderType.ExternalTurning,
        description = "Проходной 25x25 (резервный)",
        crossSection = CrossSection(width = 25.0, height = 25.0),
        gaugeLength = 80.0,
        gaugeX = 0.0,
        seatAngle = 93.0,
        maxDia = 200.0,
    ),
    insert = InsertSpec(
        isoCode = "CNMG 120408 (резервная)",
        shape = InsertShape.C,
        size = 12.7,
        cornerRadius = 0.8,
    ),
    geometryOffset = geometryOffset,
    wearOffset = wearOffset,
)
