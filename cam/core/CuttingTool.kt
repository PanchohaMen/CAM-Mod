package com.example.techcalc.cam.core

/**
 * Осевой/вращающийся инструмент (свёрла, фрезы, метчики, развёртки).
 *
 * Сущности хранят геометрию и путь к фото. Используются:
 *   • в репозитории инструмента;
 *   • для сборки ToolAssembly (HolderSpec + InsertSpec) при генерации УП.
 */
sealed class CuttingTool {
    abstract val id: String
    abstract val name: String
    abstract val photoPath: String

    /** Сплошное сверло (HSS/твердосплав). */
    data class SolidDrill(
        override val id: String,
        override val name: String,
        val diameter: Double,
        val pointAngleDeg: Double = 118.0,
        val fluteLength: Double,
        val overallLength: Double,
        val coating: String = "",
        override val photoPath: String = "",
    ) : CuttingTool()

    /** Сверло со сменными пластинами. */
    data class IndexableDrill(
        override val id: String,
        override val name: String,
        val diameter: Double,
        val insertWidth: Double,
        val maxDepth: Double,
        override val photoPath: String = "",
    ) : CuttingTool()

    /** Концевая фреза. */
    data class EndMill(
        override val id: String,
        override val name: String,
        val diameter: Double,
        val cornerRadius: Double = 0.0,
        val fluteLength: Double,
        val overallLength: Double,
        val flutes: Int = 3,
        val helixDeg: Double = 30.0,
        override val photoPath: String = "",
    ) : CuttingTool()

    /** Метчик. */
    data class Tap(
        override val id: String,
        override val name: String,
        val nominalDiameter: Double,
        val pitch: Double,
        val kind: TapKind = TapKind.Machine,
        override val photoPath: String = "",
    ) : CuttingTool()

    /** Развёртка. */
    data class Reamer(
        override val id: String,
        override val name: String,
        val diameter: Double,
        val fluteLength: Double,
        val overallLength: Double,
        override val photoPath: String = "",
    ) : CuttingTool()
}

enum class TapKind { Machine, Hand }

/**
 * Мост CuttingTool → ToolAssembly для постпроцессора и стратегий.
 * Для осевого инструмента пластина — прокси-геометрия рабочей части.
 */
fun CuttingTool.toToolAssembly(turretPosition: Int = 1): ToolAssembly {
    val holderType: HolderType
    val holderLen: Double
    val insert: InsertSpec

    when (this) {
        is CuttingTool.SolidDrill -> {
            holderType = HolderType.Drilling
            holderLen = overallLength
            insert = InsertSpec(
                isoCode = name,
                shape = InsertShape.R,
                size = diameter,
                cornerRadius = diameter / 2.0,
            )
        }

        is CuttingTool.IndexableDrill -> {
            holderType = HolderType.Drilling
            holderLen = maxDepth + 20.0
            insert = InsertSpec(
                isoCode = name,
                shape = InsertShape.S,
                size = insertWidth,
                cornerRadius = 0.2,
            )
        }

        is CuttingTool.EndMill -> {
            holderType = HolderType.Milling
            holderLen = overallLength
            insert = InsertSpec(
                isoCode = name,
                shape = InsertShape.R,
                size = diameter,
                cornerRadius = cornerRadius,
            )
        }

        is CuttingTool.Tap -> {
            holderType = HolderType.Tapping
            holderLen = nominalDiameter * 8.0
            insert = InsertSpec(
                isoCode = name,
                shape = InsertShape.T,
                size = nominalDiameter,
                cornerRadius = 0.1,
                threadAngle = 60.0,
                threadPitch = pitch,
            )
        }

        is CuttingTool.Reamer -> {
            holderType = HolderType.Reaming
            holderLen = overallLength
            insert = InsertSpec(
                isoCode = name,
                shape = InsertShape.R,
                size = diameter,
                cornerRadius = 0.05,
            )
        }
    }

    return ToolAssembly(
        id = id,
        turretPosition = turretPosition,
        holder = HolderSpec(
            type = holderType,
            description = name,
            crossSection = CrossSection(width = 25.0, height = 25.0),
            gaugeLength = holderLen,
            gaugeX = 0.0,
            seatAngle = 90.0,
        ),
        insert = insert,
    )
}
