package com.example.techcalc.cam.core

import com.example.techcalc.ToolHolder
import com.example.techcalc.InsertPlate

/**
 * Полная модель инструментальной сборки: державка + пластина.
 * Используется StrategyEngine для расчёта параметров и NCGenerator для вывода T-кода.
 */
data class ToolAssembly(
    /** Внутренний ID в каталоге CAM */
    val id: String,
    /** Позиция в револьвере (1-8 для 0i-TF Plus) */
    val turretPosition: Int,
    /** Формат T-кода: генерируется из карты наладки */
    val tCode: String? = null,

    /** Державка */
    val holder: HolderSpec,
    /** Пластина */
    val insert: InsertSpec,

    /** Направление: правое/левое */
    val direction: ToolDirection = ToolDirection.RightHand,

    /** Номер геометрического корректора */
    val geometryOffset: Int? = null,
    /** Номер корректора износа */
    val wearOffset: Int? = null,

    /** Номер активной режущей кромки пластины (1..10); в УП не выводится. */
    val edgeNumber: Int = 1,

    /** Ориентация вершины по стандарту Fanuc T-code (0-9). */
    val tipOrientation: Int = 3,

    /** Позиция инструмента относительно оси вращения. */
    val toolPosition: ToolPosition = ToolPosition.Front,

    /** Примечания для наладчика */
    val notes: String = "",
)

/** Характеристики державки */
data class HolderSpec(
    /** Тип: проходной, расточной, канавочный, резьбовой, сверлильный */
    val type: HolderType,
    /** Описание (например "DCLNL 2525M12") */
    val description: String,
    /** Поперечное сечение (ширина × высота, мм) */
    val crossSection: CrossSection,
    /** Вылет от базы до вершины (мм) */
    val gaugeLength: Double,
    /** Смещение вершины от базы по X (мм) */
    val gaugeX: Double,
    /** Угол в плане (κr, градусы) */
    val seatAngle: Double,
    /** 2D-конверт для проверки коллизий (XZ-плоскость) */
    val envelope: List<Point> = emptyList(),
    /** Максимальный диаметр обработки (для наружных) */
    val maxDia: Double? = null,
    /** Минимальный диаметр отверстия (для расточных) */
    val minBore: Double? = null,
)

/** Поперечное сечение державки */
data class CrossSection(
    val width: Double,   // мм
    val height: Double,  // мм
)

/** Характеристики пластины */
data class InsertSpec(
    /** ISO-код (например "CNMG 120408-PR") */
    val isoCode: String,
    /** Форма: C(60°), D(55°), D(80°), R(круг), S(квадрат), T(треугольник) */
    val shape: InsertShape,
    /** Размер (например 12 = 12.7мм) */
    val size: Double,
    /** Радиус вершины (мм) */
    val cornerRadius: Double,
    /** Серия стружколома */
    val chipbreaker: String? = null,
    /** Марка сплава */
    val grade: String? = null,
    /** Угол профиля для резьбовых (градусы) */
    val threadAngle: Double? = null,
    /** Шаг для резьбовых (мм) */
    val threadPitch: Double? = null,
    /** Геом��трия канавочной пластины: W, R1, R2, CDX (если применимо) */
    val grooveWidthW: Double? = null,
    val grooveR1: Double? = null,
    val grooveR2: Double? = null,
    val grooveCdx: Double? = null,
    /** Макс. подача пластины (мм/об) — InsertPlate.feedMax; 0 = не задано. */
    val feedMax: Double = 0.0,
    /** Диапазоны режимов пластины из каталога (0 = не задано). */
    val apMin: Double = 0.0,
    val apMax: Double = 0.0,
    val feedMin: Double = 0.0,
    val vcMin: Double = 0.0,
    val vcMax: Double = 0.0,
)

/** Псевдоним: геометрия кромки для CAM-пластины. */
fun InsertSpec.activeEdgeGeometry(edgeNumber: Int): EdgeGeometry = edgeGeometry(edgeNumber)

/** Тип державки */
sealed class HolderType {
    object ExternalTurning : HolderType()     // проходной наружный
    object InternalTurning : HolderType()      // расточной
    object Grooving : HolderType()             // канавочный
    object Threading : HolderType()            // резьбовой
    object Parting : HolderType()              // отрезной
    object Drilling : HolderType()             // сверлильный
    object Boring : HolderType()               // расточной (глубокий)
    object Facing : HolderType()               // торцевой
    object Knurling : HolderType()             // реечный
    object Milling : HolderType()              // фрезерный (приводной)
    object Tapping : HolderType()              // метчик
    object Reaming : HolderType()              // развёртка
}

/** Форма пластины */
sealed class InsertShape {
    object C : InsertShape()  // 60°
    object D : InsertShape()  // 55°
    object D80 : InsertShape() // 80°
    object R : InsertShape()  // круглая
    object S : InsertShape()  // квадрат
    object T : InsertShape()  // треугольник
    object V : InsertShape()  // 35°
    object W : InsertShape()  // 55°
}

/** Направление резца */
sealed class ToolDirection {
    object RightHand : ToolDirection()  // резание от патрона к центру
    object LeftHand : ToolDirection()   // резание от центра к патрону
}
